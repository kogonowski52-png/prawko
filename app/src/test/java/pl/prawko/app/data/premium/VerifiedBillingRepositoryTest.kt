package pl.prawko.app.data.premium

import com.google.gson.JsonObject
import java.security.KeyPairGenerator
import java.security.Signature
import kotlin.io.encoding.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.prawko.app.domain.premium.BillingStatus
import pl.prawko.app.domain.premium.OfflineAccessSeconds
import pl.prawko.app.domain.premium.PlayCode
import pl.prawko.app.domain.premium.PremiumPackage
import pl.prawko.app.domain.premium.PremiumProductId

@OptIn(ExperimentalCoroutinesApi::class)
class VerifiedBillingRepositoryTest {
    @Test
    fun successfulPlayCallbackRequiresASignedVerificationBeforeUnlocking() = runTest {
        val rig = Rig(backgroundScope)
        val repo = rig.repository
        repo.refresh(showOffer = true)
        runCurrent()
        assertTrue(repo.state.value.canBuy)
        assertEquals("TEST 31,00 zł", repo.state.value.formattedPrice)
        var launched = 0
        repo.buy { launched++; PlayCode.OK }
        runCurrent()
        assertEquals(1, launched)
        assertEquals(BillingStatus.PURCHASE_IN_PROGRESS, repo.state.value.status)
        assertNull(repo.state.value.entitlement)

        rig.publish(PurchaseStage.PURCHASED)
        runCurrent()
        assertEquals(1, rig.verified)
        assertNotNull(repo.state.value.entitlement)
        assertNotNull(rig.cache.envelope)
        assertFalse(rig.cache.envelope.orEmpty().contains(DemoToken))
        repo.buy { launched++; PlayCode.OK }
        assertEquals(1, launched)
    }

    @Test
    fun canceledAndPendingPaymentsNeverUnlockBeforePurchased() = runTest {
        val rig = Rig(backgroundScope)
        val repo = rig.repository
        repo.refresh(showOffer = true)
        runCurrent()
        repo.buy { PlayCode.OK }
        runCurrent()
        rig.store.events.emit(PlayReply(PlayCode.USER_CANCELED))
        runCurrent()
        assertEquals(BillingStatus.CANCELED, repo.state.value.status)
        assertTrue(repo.state.value.canBuy)
        assertNull(repo.state.value.entitlement)

        rig.publish(PurchaseStage.PENDING)
        runCurrent()
        assertEquals(BillingStatus.PENDING, repo.state.value.status)
        assertFalse(repo.state.value.canBuy)
        assertEquals(0, rig.verified)
        rig.publish(PurchaseStage.PURCHASED)
        runCurrent()
        assertNotNull(repo.state.value.entitlement)
    }

    @Test
    fun restartAndUpdateReadTheSignedLeaseOfflineUntilItsExpiry() = runTest {
        val rig = Rig(backgroundScope)
        rig.cache.envelope = proof(rig.now, ProofState.ENTITLED)
        rig.isOnline = false
        rig.repository.refresh(showOffer = true)
        runCurrent()
        assertEquals(BillingStatus.OFFLINE, rig.repository.state.value.status)
        assertNotNull(rig.repository.state.value.entitlement)
        assertEquals(0, rig.store.queries)

        val reopened = rig.newRepository()
        reopened.refresh()
        runCurrent()
        assertEquals(rig.repository.state.value.entitlement, reopened.state.value.entitlement)
        rig.now += OfflineAccessSeconds + 1
        reopened.refresh()
        runCurrent()
        assertNull(reopened.state.value.entitlement)
    }

    @Test
    fun restoreAfterReinstallationAndAlreadyOwnedSynchronizeFromPlay() = runTest {
        val rig = Rig(backgroundScope)
        rig.repository.refresh(showOffer = true)
        runCurrent()
        assertTrue(rig.repository.state.value.canBuy)
        rig.repository.buy {
            rig.store.owned = listOf(StorePurchase(DemoToken, PurchaseStage.PURCHASED))
            PlayCode.ALREADY_OWNED
        }
        runCurrent()
        assertEquals(BillingStatus.RESTORED, rig.repository.state.value.status)
        assertNotNull(rig.repository.state.value.entitlement)

        rig.cache.clear()
        val reinstalled = rig.newRepository()
        reinstalled.refresh(restore = true)
        runCurrent()
        assertEquals(BillingStatus.RESTORED, reinstalled.state.value.status)
        assertNotNull(reinstalled.state.value.entitlement)
    }

    @Test
    fun temporaryVerifierAndPlayFailuresPreserveAccessWhileDefinitiveRevocationRemovesIt() = runTest {
        val rig = Rig(backgroundScope)
        rig.cache.envelope = proof(rig.now, ProofState.ENTITLED)
        rig.store.owned = listOf(StorePurchase(DemoToken, PurchaseStage.PURCHASED))
        rig.verifierState = null
        val repo = rig.repository
        repo.refresh()
        runCurrent()
        assertNotNull(repo.state.value.entitlement)
        assertEquals(BillingStatus.VERIFIER_UNAVAILABLE, repo.state.value.status)
        rig.store.response = PlayCode.DISCONNECTED
        repo.refresh()
        runCurrent()
        assertNotNull(repo.state.value.entitlement)
        assertEquals(BillingStatus.DISCONNECTED, repo.state.value.status)

        rig.store.response = PlayCode.OK
        rig.verifierState = ProofState.REVOKED
        repo.refresh()
        runCurrent()
        assertNull(repo.state.value.entitlement)
        assertEquals(BillingStatus.REVOKED, repo.state.value.status)
        assertNull(rig.cache.envelope)
    }

    @Test
    fun aSuccessfulEmptyPlayQueryClearsPreviouslyOwnedPremium() = runTest {
        val rig = Rig(backgroundScope)
        rig.cache.envelope = proof(rig.now, ProofState.ENTITLED)
        rig.repository.refresh()
        runCurrent()
        assertNull(rig.repository.state.value.entitlement)
        assertEquals(BillingStatus.REVOKED, rig.repository.state.value.status)
        assertNull(rig.cache.envelope)
    }

    @Test
    fun missingProductAndDisabledVerificationPreventTheCheckout() = runTest {
        val rig = Rig(backgroundScope)
        val repo = rig.repository
        rig.store.priceReply = PlayReply(PlayCode.NO_PRODUCT)
        repo.refresh(showOffer = true)
        runCurrent()
        assertEquals(BillingStatus.NO_PRODUCT, repo.state.value.status)
        assertFalse(repo.state.value.canBuy)

        rig.store.priceReply = PlayReply(PlayCode.OK, "TEST 31,00 zł")
        rig.ready = false
        repo.refresh(showOffer = true)
        runCurrent()
        assertEquals(BillingStatus.VERIFIER_UNAVAILABLE, repo.state.value.status)
        repo.buy { error("No real checkout in tests") }
        val disabled = rig.newRepository(configured = false)
        disabled.refresh(showOffer = true)
        runCurrent()
        assertEquals(BillingStatus.DISABLED, disabled.state.value.status)
        assertFalse(disabled.state.value.canBuy)
    }

    @Test
    fun checkoutRechecksPriceAndVerifierWithoutLaunchingWhenTheyChange() = runTest {
        val rig = Rig(backgroundScope)
        val repo = rig.repository
        repo.refresh(showOffer = true)
        runCurrent()
        rig.store.priceReply = PlayReply(PlayCode.OK, "TEST 32,00 zł")
        repo.buy { error("The new price has not been accepted") }
        runCurrent()
        assertEquals("TEST 32,00 zł", repo.state.value.formattedPrice)
        rig.ready = false
        repo.buy { error("Verifier is unavailable") }
        runCurrent()
        assertFalse(repo.state.value.canBuy)
    }

    @Test
    fun proofRejectsTamperingReplaysWrongDeviceWrongTokenAndExpiredClaims() {
        val now = 1_800_000_000L
        val valid = proof(now, ProofState.ENTITLED)
        assertNotNull(codec.read(valid, Installation, now, Nonce, tokenHash(DemoToken))?.entitlement)
        assertNull(codec.read(valid, "wrong", now))
        assertNull(codec.read(valid, Installation, now, "old"))
        assertNull(codec.read(valid, Installation, now, Nonce, tokenHash("TEST other token")))
        assertNull(codec.read(valid, Installation, now + OfflineAccessSeconds))
        assertNull(codec.read(proof(now, ProofState.ENTITLED, product = "another"), Installation, now))
        assertNull(codec.read(valid.replace("signature", "changed"), Installation, now))
        assertNull(codec.read(proof(now - 360, ProofState.ENTITLED), Installation, now, Nonce, tokenHash(DemoToken)))
    }

    private class Rig(private val scope: CoroutineScope) {
        val store = FakePlay()
        val cache = MemoryReceipt()
        var isOnline = true
        var now = 1_800_000_000L
        var verified = 0
        var verifierState: ProofState? = ProofState.ENTITLED
        var ready = true
        val repository = newRepository()

        fun newRepository(configured: Boolean = true) = VerifiedBillingRepository(
            store,
            object : PremiumVerifier {
                override val configured = configured
                override suspend fun decode(envelope: String, now: Long) = codec.read(envelope, Installation, now)
                override suspend fun ready() = ready
                override suspend fun verify(token: String): String? {
                    verified++
                    return verifierState?.let { proof(now, it) }
                }
            },
            cache, scope, { isOnline }, { now }, periodic = false,
        )

        suspend fun publish(stage: PurchaseStage) {
            store.owned = listOf(StorePurchase(DemoToken, stage))
            store.events.emit(PlayReply(PlayCode.OK, store.owned))
        }
    }

    private class MemoryReceipt : EntitlementCache {
        var envelope: String? = null
        override suspend fun read() = envelope
        override suspend fun write(envelope: String) { this.envelope = envelope }
        override suspend fun clear() { envelope = null }
    }

    private class FakePlay : PlayStore {
        val events = MutableSharedFlow<PlayReply<List<StorePurchase>>>()
        override val updates = events
        var owned = emptyList<StorePurchase>()
        var queries = 0
        var response = PlayCode.OK
        var priceReply = PlayReply(PlayCode.OK, "TEST 31,00 zł")

        override suspend fun purchases(): PlayReply<List<StorePurchase>> {
            queries++
            return PlayReply(response, owned)
        }

        override suspend fun price() = priceReply
    }

    private companion object {
        const val Installation = "TEST installation"
        const val Nonce = "TEST nonce"
        const val DemoToken = "TEST-token-not-issued-by-Play"
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val codec = PremiumProof(Base64.encode(pair.public.encoded))
        val encoded = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

        fun proof(now: Long, status: ProofState, product: String = PremiumProductId): String {
            val claims = JsonObject().apply {
                addProperty("v", 1)
                addProperty("packageName", PremiumPackage)
                addProperty("productId", product)
                addProperty("installation", Installation)
                addProperty("nonce", Nonce)
                addProperty("tokenHash", tokenHash(DemoToken))
                addProperty("status", status.name)
                addProperty("issuedAt", now)
                addProperty("expiresAt", now + OfflineAccessSeconds)
            }.toString().encodeToByteArray()
            val signature = Signature.getInstance("SHA256withRSA").apply {
                initSign(pair.private)
                update(claims)
            }.sign()
            return JsonObject().apply {
                addProperty("payload", encoded.encode(claims))
                addProperty("signature", encoded.encode(signature))
            }.toString()
        }
    }
}
