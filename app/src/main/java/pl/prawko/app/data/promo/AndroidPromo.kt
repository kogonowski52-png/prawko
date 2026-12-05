package pl.prawko.app.data.promo

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.io.IOException
import java.net.URI
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.prawko.app.BuildConfig
import pl.prawko.app.data.premium.BillingClock
import pl.prawko.app.data.premium.CachedReceipt
import pl.prawko.app.data.premium.MaxProofBytes
import pl.prawko.app.data.premium.PremiumDevice
import pl.prawko.app.data.premium.ProofIdFormat
import pl.prawko.app.data.premium.randomProofId
import pl.prawko.app.data.premium.readBounded
import pl.prawko.app.data.premium.readLimited
import pl.prawko.app.data.premium.writeAtomically

internal fun createPromoRepository(context: Context, device: PremiumDevice, scope: CoroutineScope): PromoRepository? {
    val endpoint = BuildConfig.PROMO_URL.takeIf(String::isNotBlank)?.let(URI::create) ?: return null
    val reader = PromoProofReader(BuildConfig.PROMO_PUBLIC_KEY, context.packageName)
    return PromoRepository(reader, HttpPromo(endpoint, context.packageName), AndroidPromoStorage(context, device), scope, device::online, device::clock)
}

internal class HttpPromo(private val endpoint: URI, private val packageName: String) : PromoTransport {
    override suspend fun send(
        identity: PromoIdentity,
        nonce: String,
        action: String,
        fields: Map<String, String>,
        playProof: String?,
    ): PromoReply? = withContext(Dispatchers.IO) {
        val connection = endpoint.toURL().openConnection() as HttpsURLConnection
        try {
            val payload = JsonObject().apply {
                addProperty("v", 1)
                addProperty("packageName", packageName)
                addProperty("action", action)
                addProperty("nonce", nonce)
                addProperty("installation", identity.installation)
                fields.forEach { (name, value) -> addProperty(name, value) }
                playProof?.let { add("playProof", JsonParser.parseString(it)) }
            }.toString().encodeToByteArray()
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 12_000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer ${identity.credential}")
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setFixedLengthStreamingMode(payload.size)
            connection.outputStream.use { it.write(payload) }

            val response = when (connection.responseCode) {
                200 -> connection.inputStream
                401, 429 -> connection.errorStream
                else -> null
            } ?: return@withContext null
            val body = response.use { JsonParser.parseString(it.readLimited(MaxProofBytes).decodeToString()).asJsonObject }
            PromoReply(body.get("result").asString, body.get("proof")?.toString())
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        } finally {
            connection.disconnect()
        }
    }
}

internal class AndroidPromoStorage(context: Context, private val device: PremiumDevice) : PromoLocalStorage {
    private val credentialFile = AtomicFile(File(context.noBackupFilesDir, "promo-credential"))
    private val proofFile = AtomicFile(File(context.noBackupFilesDir, "promo-proof-v1"))
    private var identity: PromoIdentity? = null

    override suspend fun identity(create: Boolean): PromoIdentity? = withContext(Dispatchers.IO) {
        identity?.let { return@withContext it }
        val stored = credentialFile.readBounded(512)
        val credential = if (stored != null) {
            try {
                decrypt(stored, CredentialData).takeIf(ProofIdFormat::matches) ?: throw IOException("Promo credential is invalid")
            } catch (error: GeneralSecurityException) {
                throw IOException("Promo credential is unavailable", error)
            } catch (error: RuntimeException) {
                throw IOException("Promo credential is unavailable", error)
            }
        } else if (create) {
            randomProofId().also {
                try {
                    credentialFile.writeAtomically(encrypt(it, CredentialData))
                } catch (error: GeneralSecurityException) {
                    throw IOException("Cannot protect promo credential", error)
                } catch (error: RuntimeException) {
                    throw IOException("Cannot protect promo credential", error)
                }
            }
        } else return@withContext null
        PromoIdentity(credential, device.installationId).also { identity = it }
    }

    override suspend fun read(): CachedReceipt? = withContext(Dispatchers.IO) {
        val raw = proofFile.readBounded(MaxProofBytes * 2) ?: return@withContext null
        runCatching {
            val json = JsonParser.parseString(decrypt(raw, ReceiptData)).asJsonObject
            CachedReceipt(json.get("proof").asString, BillingClock(json.get("elapsed").asLong, json.get("boot")?.asInt))
        }.getOrNull()
    }

    override suspend fun save(receipt: CachedReceipt) = withContext(Dispatchers.IO) {
        val document = JsonObject().apply {
            addProperty("proof", receipt.envelope)
            addProperty("elapsed", receipt.anchor.elapsedMillis)
            receipt.anchor.bootCount?.let { addProperty("boot", it) }
        }
        val sealed = try {
            encrypt(document.toString(), ReceiptData)
        } catch (error: GeneralSecurityException) {
            throw IOException("Cannot protect promo receipt", error)
        } catch (error: RuntimeException) {
            throw IOException("Cannot protect promo receipt", error)
        }
        proofFile.writeAtomically(sealed)
    }

    override suspend fun clear() = withContext(Dispatchers.IO) { proofFile.delete() }

    private fun secretKey(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(CredentialKey, null) as? SecretKey
        if (existing != null) return existing
        if (!create) throw GeneralSecurityException("Promo encryption key missing")
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(CredentialKey, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
        }.generateKey()
    }

    private fun encrypt(value: String, purpose: String): ByteArray = Cipher.getInstance("AES/GCM/NoPadding").run {
        init(Cipher.ENCRYPT_MODE, secretKey(create = true))
        check(iv.size == IvBytes)
        updateAAD(purpose.encodeToByteArray())
        iv + doFinal(value.encodeToByteArray())
    }

    private fun decrypt(value: ByteArray, purpose: String): String = Cipher.getInstance("AES/GCM/NoPadding").run {
        if (value.size <= IvBytes) throw GeneralSecurityException("Promo credential is incomplete")
        init(Cipher.DECRYPT_MODE, secretKey(create = false), GCMParameterSpec(128, value, 0, IvBytes))
        updateAAD(purpose.encodeToByteArray())
        doFinal(value, IvBytes, value.size - IvBytes).decodeToString()
    }

    private companion object {
        const val CredentialKey = "zdajko-promo-device"
        const val CredentialData = "credential-v1"
        const val ReceiptData = "receipt-v1"
        const val IvBytes = 12
    }
}
