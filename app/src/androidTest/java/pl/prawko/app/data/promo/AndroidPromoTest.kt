package pl.prawko.app.data.promo

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.net.URI
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.util.Base64
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import pl.prawko.app.data.premium.BillingClock
import pl.prawko.app.data.premium.CachedReceipt
import pl.prawko.app.data.premium.PremiumDevice
import pl.prawko.app.data.premium.randomProofId

@RunWith(AndroidJUnit4::class)
class AndroidPromoTest {
    @Test
    fun keepsTheDeviceCredentialAndAuthenticatesTheCachedAnchor() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val sandbox = File(context.cacheDir, "promo-test-${randomProofId()}")
        assertTrue(sandbox.mkdir())
        val isolated = object : ContextWrapper(context) {
            override fun getNoBackupFilesDir(): File = sandbox
        }
        try {
            val storage = AndroidPromoStorage(isolated, PremiumDevice(isolated))
            assertNull(storage.identity(create = false))
            val identity = checkNotNull(storage.identity(create = true))
            val receipt = CachedReceipt("signed-envelope-test", BillingClock(280_000, 3))
            storage.save(receipt)

            val restarted = AndroidPromoStorage(isolated, PremiumDevice(isolated))
            assertEquals(identity.credential, restarted.identity(create = false)?.credential)
            assertEquals(identity.installation, restarted.identity(create = false)?.installation)
            assertEquals(receipt, restarted.read())
            val cache = File(sandbox, "promo-proof-v1")
            assertFalse(File(sandbox, "promo-credential").readBytes().decodeToString().contains(identity.credential))
            assertFalse(cache.readBytes().decodeToString().contains(receipt.envelope))
            val changed = cache.readBytes()
            changed[changed.lastIndex] = (changed.last().toInt() xor 1).toByte()
            cache.writeBytes(changed)
            assertNull(restarted.read())
            restarted.clear()
            assertFalse(cache.exists())
        } finally {
            sandbox.deleteRecursively()
        }
    }

    @Test
    fun redeemsAndRestoresThroughTheQaServer() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val url = args.getString("promoQaEndpoint")
        assumeTrue("Optional integration test requires a QA endpoint and a fresh code", !url.isNullOrBlank())
        val key = checkNotNull(args.getString("promoQaPublicKey"))
        val code = checkNotNull(args.getString("promoQaCode"))
        val originalTrust = HttpsURLConnection.getDefaultSSLSocketFactory()
        args.getString("promoQaTlsCertificate")?.let {
            // A local integration run can trust its dedicated test certificate in this process only.
            val certificate = CertificateFactory.getInstance("X.509").generateCertificate(Base64.getDecoder().decode(it).inputStream())
            val trust = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null)
                setCertificateEntry("local-qa", certificate)
            }
            val managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trust) }
            HttpsURLConnection.setDefaultSSLSocketFactory(SSLContext.getInstance("TLS").apply {
                init(null, managers.trustManagers, null)
            }.socketFactory)
        }
        try {
            val packageName = "pl.prawko.app.qa"
            val client = HttpPromo(URI.create(checkNotNull(url)), packageName)
            val verifier = PromoProofReader(key, packageName)
            val identity = PromoIdentity(randomProofId(), randomProofId())
            val nonce = randomProofId()
            val activation = checkNotNull(client.send(identity, nonce, "redeem", mapOf("value" to code, "requestId" to randomProofId()), null))
            assertEquals("ACTIVATED", activation.result)
            val proof = checkNotNull(verifier.read(checkNotNull(activation.envelope), identity.installation, identity.credential, nonce))
            assertEquals(PromoAccessKind.ACTIVE, proof.kind)
            assertNotNull(proof.until)

            val recovery = randomProofId()
            assertEquals("RECOVERY_SET", client.send(identity, randomProofId(), "recovery",
                mapOf("key" to recovery, "requestId" to randomProofId()), null)?.result)
            val newPhone = PromoIdentity(randomProofId(), randomProofId())
            val restoreNonce = randomProofId()
            val restored = checkNotNull(client.send(newPhone, restoreNonce, "restore", mapOf("key" to recovery), null))
            assertEquals("RESTORED", restored.result)
            val restoredProof = verifier.read(checkNotNull(restored.envelope), newPhone.installation, newPhone.credential, restoreNonce)
            assertEquals(proof.accountId, restoredProof?.accountId)
            assertEquals(proof.until, restoredProof?.until)
        } finally {
            HttpsURLConnection.setDefaultSSLSocketFactory(originalTrust)
        }
    }
}
