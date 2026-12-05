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
import pl.prawko.app.domain.premium.LifetimeProductId
import pl.prawko.app.domain.premium.OfflineAccessSeconds
import pl.prawko.app.domain.premium.PremiumEntitlement
import pl.prawko.app.domain.premium.PremiumPackage
import pl.prawko.app.domain.premium.PremiumPlan
import pl.prawko.app.domain.premium.PremiumProductId

private val Base64Url = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
private val TokenHashPattern = Regex("[a-f0-9]{64}")

internal fun randomProofId(): String = Base64Url.encode(ByteArray(32).also(SecureRandom()::nextBytes))

internal fun tokenHash(token: String): String =
    MessageDigest.getInstance("SHA-256").digest(token.toByteArray(UTF_8)).toHexString()

internal enum class ProofState { READY, ENTITLED, PENDING, EXPIRED, REVOKED }

internal data class SignedProof(
    val state: ProofState,
    val issuedAt: Long,
    val entitlement: PremiumEntitlement? = null,
    val purchaseStartedAt: Long? = null,
)

internal class SignedJson(publicKeyBase64: String) {
    private val key = KeyFactory.getInstance("RSA")
        .generatePublic(X509EncodedKeySpec(Base64.decode(publicKeyBase64))) as RSAPublicKey

    init { require(key.modulus.bitLength() >= 2048) }

    fun claims(envelope: String): JsonObject? {
        val outer = JsonParser.parseString(envelope).asJsonObject
        val payload = Base64Url.decode(outer.get("payload").asString)
        val signature = Base64Url.decode(outer.get("signature").asString)
        val valid = Signature.getInstance("SHA256withRSA").apply {
            initVerify(key)
            update(payload)
        }.verify(signature)
        return if (valid) JsonParser.parseString(String(payload, UTF_8)).asJsonObject else null
    }
}

internal class PremiumProof(publicKeyBase64: String) {
    private val reader = SignedJson(publicKeyBase64)

    fun read(
        envelope: String,
        installation: String,
        nonce: String? = null,
        tokenHash: String? = null,
        productId: String? = null,
    ): SignedProof? = try {
        parse(envelope, installation, nonce, tokenHash, productId)
    } catch (_: Exception) {
        null
    }

    private fun parse(envelope: String, installation: String, nonce: String?, tokenHash: String?, productId: String?): SignedProof? {
        val claims = reader.claims(envelope) ?: return null
        val product = claims.get("productId").asString
        if (
            claims.get("v").asInt != 2 || claims.get("packageName").asString != PremiumPackage ||
            product !in setOf(PremiumProductId, LifetimeProductId) || productId != null && productId != product ||
            claims.get("installation").asString != installation || nonce != null && claims.get("nonce").asString != nonce
        ) return null
        val state = ProofState.valueOf(claims.get("status").asString)
        val issued = claims.get("issuedAt").asLong
        val expires = claims.get("expiresAt").asLong
        if (issued <= 0 || expires <= issued || expires - issued > OfflineAccessSeconds) return null
        val digest = claims.get("tokenHash")?.asString.orEmpty()
        if (tokenHash != null && digest != tokenHash) return null
        if (state != ProofState.ENTITLED) return SignedProof(state, issued)
        if (!TokenHashPattern.matches(digest)) return null
        val base = claims.get("basePlanId")?.asString
        val paidUntil = claims.get("paidUntil")?.asLong
        val extendAfter = claims.get("extendAfter")?.asLong
        val plan = PremiumPlan.entries.find { it.id == base }
        if (product == PremiumProductId && (plan == null || paidUntil == null || paidUntil < expires)) return null
        if (product == LifetimeProductId && (base != null || paidUntil != null || extendAfter != null)) return null
        return SignedProof(
            state, issued, PremiumEntitlement(digest, issued, expires, plan, paidUntil, extendAfter),
            claims.get("purchaseStartedAt")?.asLong?.takeIf { product == PremiumProductId && it in 1..issued },
        )
    }
}

internal fun proofRequest(installation: String, nonce: String, product: String, token: String?): String =
    JsonObject().apply {
        addProperty("v", 2)
        addProperty("installation", installation)
        addProperty("nonce", nonce)
        addProperty("productId", product)
        token?.let { addProperty("purchaseToken", it) }
    }.toString()
