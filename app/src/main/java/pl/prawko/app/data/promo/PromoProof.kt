package pl.prawko.app.data.promo

import pl.prawko.app.data.premium.BillingClock
import pl.prawko.app.data.premium.SignedJson
import pl.prawko.app.data.premium.tokenHash
import pl.prawko.app.domain.promo.PromoLifetimeSource
import pl.prawko.app.domain.promo.PromoTerm

internal const val PromoOfflineLimit = 72 * 3_600L
private const val MaxEpochSeconds = 253_402_300_799L
private val AccountFormat = Regex("[A-Za-z0-9_-]{22}")

internal enum class PromoAccessKind { FREE, ACTIVE, EXPIRED }

internal data class PromoProof(
    val accountId: String,
    val kind: PromoAccessKind,
    val until: Long?,
    val issued: Long,
    val leaseExpiry: Long,
    val recoverySet: Boolean,
    val timedUntil: Long? = until,
    val lifetimeSource: PromoLifetimeSource? = null,
)

internal data class AnchoredPromo(val proof: PromoProof, val anchor: BillingClock) {
    fun serverTime(clock: BillingClock): Long? =
        if (clock.bootCount == anchor.bootCount && clock.elapsedMillis >= anchor.elapsedMillis) {
            proof.issued + (clock.elapsedMillis - anchor.elapsedMillis) / 1_000L
        } else null

    fun term(clock: BillingClock): PromoTerm? {
        val now = serverTime(clock) ?: return null
        return if (proof.kind == PromoAccessKind.ACTIVE && now < proof.leaseExpiry &&
            (proof.until == null || now < proof.until)
        ) PromoTerm(proof.until, proof.timedUntil?.takeIf { it > now }, proof.lifetimeSource) else null
    }
}

internal class PromoProofReader(publicKey: String, private val packageName: String) {
    private val verifier = SignedJson(publicKey)

    fun read(envelope: String, installation: String, credential: String, nonce: String? = null): PromoProof? = try {
        decode(envelope, installation, credential, nonce)
    } catch (_: Exception) {
        null
    }

    private fun decode(envelope: String, installation: String, credential: String, nonce: String?): PromoProof? {
        val claims = verifier.claims(envelope) ?: return null
        if (claims.get("v").asInt != 1 || claims.get("scope").asString != "zdajko_promo" ||
            claims.get("packageName").asString != packageName || claims.get("installation").asString != installation ||
            claims.get("credentialHash").asString != tokenHash(credential) ||
            nonce != null && claims.get("nonce").asString != nonce
        ) return null
        val account = claims.get("accountId").asString
        val access = PromoAccessKind.valueOf(claims.get("access").asString)
        val issued = claims.get("issuedAt").asLong
        val expires = claims.get("expiresAt").asLong
        val until = claims.get("until").takeUnless { it.isJsonNull }?.asLong
        val timed = claims.get("timedUntil").takeUnless { it.isJsonNull }?.asLong
        val lifetime = claims.get("lifetimeSource").takeUnless { it.isJsonNull }?.asString?.let(PromoLifetimeSource::valueOf)
        if (!AccountFormat.matches(account) || issued !in 1..MaxEpochSeconds ||
            expires <= issued || expires - issued > PromoOfflineLimit ||
            until != null && (access != PromoAccessKind.ACTIVE || until !in expires..MaxEpochSeconds || until != timed) ||
            timed != null && (access != PromoAccessKind.ACTIVE || timed !in (issued + 1)..MaxEpochSeconds) ||
            (access == PromoAccessKind.ACTIVE && until == null) != (lifetime != null)
        ) return null
        return PromoProof(account, access, until, issued, expires, claims.get("recoverySet").asBoolean, timed, lifetime)
    }
}
