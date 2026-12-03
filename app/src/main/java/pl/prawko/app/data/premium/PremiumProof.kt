package pl.prawko.app.data.premium

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.nio.charset.StandardCharsets.UTF_8
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import kotlin.io.encoding.Base64
import pl.prawko.app.domain.premium.AllowedClockSkew
import pl.prawko.app.domain.premium.OfflineAccessSeconds
import pl.prawko.app.domain.premium.PremiumEntitlement
import pl.prawko.app.domain.premium.PremiumPackage
import pl.prawko.app.domain.premium.PremiumProductId

private val Base64Url = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

internal fun randomProofId(): String = Base64Url.encode(ByteArray(32).also(SecureRandom()::nextBytes))

internal fun tokenHash(token: String): String =
    MessageDigest.getInstance("SHA-256").digest(token.toByteArray(UTF_8)).toHexString()

internal enum class ProofState { READY, ENTITLED, PENDING, REVOKED }

internal data class SignedProof(val state: ProofState, val entitlement: PremiumEntitlement?)

internal class PremiumProof(publicKeyBase64: String) {
    private val key = KeyFactory.getInstance("RSA")
        .generatePublic(X509EncodedKeySpec(Base64.decode(publicKeyBase64))) as RSAPublicKey

    init { require(key.modulus.bitLength() >= 2048) }

    fun read(
        envelope: String,
        installation: String,
        now: Long,
        nonce: String? = null,
        tokenHash: String? = null,
    ): SignedProof? = try {
        parse(envelope, installation, now, nonce, tokenHash)
    } catch (_: Exception) {
        null
    }

    private fun parse(envelope: String, installation: String, now: Long, nonce: String?, tokenHash: String?): SignedProof? {
        val outer = JsonParser.parseString(envelope).asJsonObject
        val payload = Base64Url.decode(outer.get("payload").asString)
        val signature = Base64Url.decode(outer.get("signature").asString)
        val valid = Signature.getInstance("SHA256withRSA").apply {
            initVerify(key)
            update(payload)
        }.verify(signature)
        if (!valid) return null
        val claims = JsonParser.parseString(String(payload, UTF_8)).asJsonObject
        if (
            claims.get("v").asInt != 1 || claims.get("packageName").asString != PremiumPackage ||
            claims.get("productId").asString != PremiumProductId ||
            claims.get("installation").asString != installation ||
            nonce != null && claims.get("nonce").asString != nonce
        ) return null
        val state = ProofState.valueOf(claims.get("status").asString)
        val issued = claims.get("issuedAt").asLong
        val expires = claims.get("expiresAt").asLong
        if (issued !in 1..now + AllowedClockSkew || expires <= now || expires - issued !in 1..OfflineAccessSeconds) return null
        if (nonce != null && issued < now - AllowedClockSkew) return null
        val digest = claims.get("tokenHash")?.asString.orEmpty()
        if (tokenHash != null && digest != tokenHash) return null
        if (state == ProofState.ENTITLED && !digest.matches(Regex("[a-f0-9]{64}"))) return null
        return SignedProof(state, if (state == ProofState.ENTITLED) PremiumEntitlement(digest, issued, expires) else null)
    }
}

internal fun proofRequest(installation: String, nonce: String, token: String?): String =
    JsonObject().apply {
        addProperty("installation", installation)
        addProperty("nonce", nonce)
        token?.let { addProperty("purchaseToken", it) }
    }.toString()
