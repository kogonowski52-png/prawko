package pl.prawko.app.data.promo

import android.app.Activity
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import java.security.KeyPairGenerator
import java.security.Signature
import kotlin.io.encoding.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import pl.prawko.app.data.premium.BillingClock
import pl.prawko.app.data.premium.CachedReceipt
import pl.prawko.app.data.premium.PremiumServices
import pl.prawko.app.data.premium.tokenHash
import pl.prawko.app.domain.premium.BillingRepository
import pl.prawko.app.domain.premium.PremiumEntitlement
import pl.prawko.app.domain.premium.PremiumPlan
import pl.prawko.app.domain.premium.PremiumState
import pl.prawko.app.domain.premium.PlayCode
import pl.prawko.app.domain.promo.PromoResult
import pl.prawko.app.domain.promo.PromoLifetimeSource

@OptIn(ExperimentalCoroutinesApi::class)
class PromoRepositoryTest {
    @Test
    fun successfulActivationUsesVerifiedExpiryAndUnavailableApiDoesNotConsumeRetryId() = runTest {
        val rig = Rig(backgroundScope)
        val promo = rig.repository
        rig.server = { null }
        promo.redeem(" testcode ")
        runCurrent()
        assertFalse(promo.hasAccess())
        assertEquals(PromoResult.UNAVAILABLE, promo.state.value.result)

        rig.server = { nonce -> PromoReply("ACTIVATED", proof(nonce, until = Epoch + 3600)) }
        promo.redeem("TESTCODE")
        runCurrent()
        assertEquals(rig.requests.first().fields, rig.requests.last().fields)
        assertEquals("TESTCODE", rig.requests.last().fields["value"])
        assertEquals(PromoResult.ACTIVATED, promo.state.value.result)
        assertTrue(promo.hasAccess())
        assertEquals(Epoch + 3600, promo.state.value.term?.until)
        assertNotNull(rig.storage.receipt)

        rig.elapsed += 3_600_000L
        assertFalse(promo.hasAccess())
    }

    @Test
    fun invalidReasonsAreVisibleAndUnsignedResponseCannotGrantPremium() = runTest {
        val rig = Rig(backgroundScope)
        val promo = rig.repository
        val cases = listOf("INVALID_CODE", "ALREADY_USED", "ALREADY_ACTIVATED", "LIMIT_REACHED", "EXPIRED_CODE", "DISABLED_CODE")
        for (result in cases) {
            rig.server = { nonce -> PromoReply(result, proof(nonce, access = "FREE")) }
            promo.redeem("TESTCODE")
            runCurrent()
            assertFalse(promo.hasAccess())
            assertEquals(PromoResult.valueOf(result), promo.state.value.result)
        }
        rig.server = { PromoReply("ACTIVATED") }
        promo.redeem("TESTCODE")
        runCurrent()
        assertEquals(PromoResult.UNAVAILABLE, promo.state.value.result)
        assertFalse(promo.hasAccess())
    }

    @Test
    fun cachedLifetimeAccessSurvivesProcessRestartUntilMonotonicLeaseOrReboot() = runTest {
        val rig = Rig(backgroundScope)
        rig.server = { nonce -> PromoReply("ACTIVATED", proof(nonce, lifetime = "ADMIN")) }
        rig.repository.redeem("TESTLIFETIME")
        runCurrent()
        assertTrue(rig.repository.hasAccess())
        rig.online = false
        rig.elapsed += 24 * 3_600_000L
        val restarted = rig.newRepository()
        restarted.refresh()
        runCurrent()
        assertEquals(Epoch + 24 * 3600L, restarted.state.value.verifiedNow)
        assertEquals(PromoLifetimeSource.ADMIN, restarted.state.value.term?.lifetimeSource)
        assertTrue(restarted.hasAccess())

        // An arbitrary wall-clock change cannot extend this deadline. Only elapsed time is provided.
        rig.elapsed += 48 * 3_600_000L
        assertFalse(restarted.hasAccess())
        rig.boot++
        rig.elapsed = 5000
        val rebooted = rig.newRepository()
        rebooted.refresh()
        runCurrent()
        assertFalse(rebooted.hasAccess())
        assertTrue(rebooted.state.value.needsRefresh)
    }

    @Test
    fun signingChecksScopeDeviceCredentialNonceAndExpiry() {
        val reader = PromoProofReader(Key, Package)
        val envelope = proof("expected", until = Epoch + 3600)
        assertNotNull(reader.read(envelope, Installation, Credential, "expected"))
        assertNull(reader.read(envelope, Installation, Credential, "unexpected"))
        assertNull(reader.read(envelope, Installation, "another credential"))
        assertNull(reader.read(envelope, "copied installation", Credential))
        assertNull(reader.read(envelope.replace("signature", "missing"), Installation, Credential))
        assertNull(reader.read(proof("expected", until = Epoch + 3600, leaseOverride = Epoch + 3601), Installation, Credential))
        assertNull(reader.read(proof("expected", lifetime = "ADMIN", leaseOverride = Epoch + PromoOfflineLimit + 1), Installation, Credential))
        assertNull(reader.read(proof("expected", packageName = "pl.prawko.app.qa", lifetime = "CODE"), Installation, Credential))
        assertNull(reader.read(proof("expected", scopeName = "other", lifetime = "CODE"), Installation, Credential))
    }

    @Test
    fun promoAndPlaySurviveIndependentFailureAndRevocation() = runTest {
        val rig = Rig(backgroundScope)
        val billing = FakeBilling()
        val promo = rig.repository
        val services = PremiumServices(billing, { _: Activity, _, _ -> PlayCode.ERROR }, promo = promo)
        billing.state.value = PremiumState(entitlement = PremiumEntitlement("paid", Epoch, Epoch + 3600))
        rig.online = false
        promo.redeem("TESTCODE")
        runCurrent()
        assertEquals(PromoResult.OFFLINE, promo.state.value.result)
        assertTrue(services.hasAccess())

        rig.online = true
        rig.server = { nonce -> PromoReply("ACTIVATED", proof(nonce, until = Epoch + 3600)) }
        promo.redeem("TESTCODE")
        runCurrent()
        assertTrue(services.hasAccess())
        billing.state.value = PremiumState()
        assertTrue(services.hasAccess())

        rig.server = { null }
        promo.refresh()
        runCurrent()
        assertTrue(services.hasAccess())
        rig.server = { nonce -> PromoReply("OK", proof(nonce, access = "FREE")) }
        promo.refresh()
        runCurrent()
        assertFalse(services.hasAccess())
        billing.state.value = PremiumState(entitlement = PremiumEntitlement("paid", Epoch, Epoch + 3600))
        assertTrue(services.hasAccess())
    }

    @Test
    fun recoveryKeyAppearsOnlyAfterSignedAcknowledgementAndRestoresAChangedAccount() = runTest {
        val rig = Rig(backgroundScope)
        val promo = rig.repository
        rig.server = { null }
        promo.setRecoveryKey()
        runCurrent()
        assertNull(promo.state.value.recoveryKey)
        rig.server = { nonce -> PromoReply("RECOVERY_SET", proof(nonce, access = "FREE", recoverySet = true)) }
        promo.setRecoveryKey()
        runCurrent()
        assertEquals(rig.requests.first().fields, rig.requests.last().fields)
        val key = requireNotNull(promo.state.value.recoveryKey)
        assertEquals(43, key.length)
        promo.hideRecoveryKey()
        assertNull(promo.state.value.recoveryKey)
        assertFalse(rig.storage.receipt!!.envelope.contains(key))

        rig.server = { nonce -> PromoReply("RESTORED", proof(nonce, account = "z".repeat(22), until = Epoch + 86400)) }
        promo.restore(key)
        runCurrent()
        assertEquals(PromoResult.RESTORED, promo.state.value.result)
        assertEquals("z".repeat(22), promo.state.value.accountId)
        assertTrue(promo.hasAccess())
    }

    @Test
    fun overlappingLifetimeAndTimedTermsExpireIndependently() {
        val signed = proof("same", lifetime = "ADMIN", timedUntil = Epoch + 60)
        val parsed = requireNotNull(PromoProofReader(Key, Package).read(signed, Installation, Credential))
        val anchor = AnchoredPromo(parsed, BillingClock(1_000L, 7))
        val live = anchor.term(BillingClock(2_000L, 7))
        assertEquals(Epoch + 60, live?.timedUntil)
        assertTrue(live?.lifetime == true)
        val later = anchor.term(BillingClock(62_000L, 7))
        assertNull(later?.timedUntil)
        assertEquals(PromoLifetimeSource.ADMIN, later?.lifetimeSource)
    }

    private class FakeBilling : BillingRepository {
        override val state = MutableStateFlow(PremiumState())
        override fun refresh(showOffer: Boolean, restore: Boolean) = Unit
        override fun buy(plan: PremiumPlan, launch: (oldPurchaseToken: String?) -> PlayCode) = Unit
    }

    private class Local : PromoLocalStorage {
        var receipt: CachedReceipt? = null
        override suspend fun identity(create: Boolean) = PromoIdentity(Credential, Installation)
        override suspend fun read() = receipt
        override suspend fun save(receipt: CachedReceipt) { this.receipt = receipt }
        override suspend fun clear() { receipt = null }
    }

    private data class Request(val action: String, val fields: Map<String, String>)

    private class Rig(private val scope: CoroutineScope) : PromoTransport {
        val storage = Local()
        var online = true
        var elapsed = 2_000L
        var boot = 10
        val requests = mutableListOf<Request>()
        var server: (String) -> PromoReply? = { null }
        val repository = newRepository()

        fun newRepository() = PromoRepository(
            PromoProofReader(Key, Package), this, storage, scope, { online }, { BillingClock(elapsed, boot) }, periodic = false,
        )

        override suspend fun send(
            identity: PromoIdentity,
            nonce: String,
            action: String,
            fields: Map<String, String>,
            playProof: String?,
        ): PromoReply? {
            assertEquals(Installation, identity.installation)
            requests += Request(action, fields)
            return server(nonce)
        }
    }

    private companion object {
        const val Epoch = 1_796_428_800L
        const val Package = "pl.prawko.app"
        val Installation = "i".repeat(43)
        val Credential = "c".repeat(43)
        val KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val Key = Base64.encode(KeyPair.public.encoded)
        val Wire = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

        fun proof(
            nonce: String,
            access: String = "ACTIVE",
            until: Long? = null,
            lifetime: String? = null,
            timedUntil: Long? = until,
            leaseOverride: Long? = null,
            packageName: String = Package,
            scopeName: String = "zdajko_promo",
            account: String = "a".repeat(22),
            recoverySet: Boolean = false,
        ): String {
            val payload = JsonObject().apply {
                addProperty("v", 1)
                addProperty("scope", scopeName)
                addProperty("packageName", packageName)
                addProperty("nonce", nonce)
                addProperty("installation", Installation)
                addProperty("credentialHash", tokenHash(Credential))
                addProperty("accountId", account)
                addProperty("issuedAt", Epoch)
                addProperty("expiresAt", leaseOverride ?: minOf(until ?: Long.MAX_VALUE, Epoch + PromoOfflineLimit))
                if (until == null) add("until", JsonNull.INSTANCE) else addProperty("until", until)
                if (timedUntil == null) add("timedUntil", JsonNull.INSTANCE) else addProperty("timedUntil", timedUntil)
                if (lifetime == null) add("lifetimeSource", JsonNull.INSTANCE) else addProperty("lifetimeSource", lifetime)
                addProperty("access", access)
                addProperty("recoverySet", recoverySet)
            }.toString().encodeToByteArray()
            val signature = Signature.getInstance("SHA256withRSA").apply { initSign(KeyPair.private); update(payload) }.sign()
            return JsonObject().apply {
                addProperty("payload", Wire.encode(payload))
                addProperty("signature", Wire.encode(signature))
            }.toString()
        }
    }
}
