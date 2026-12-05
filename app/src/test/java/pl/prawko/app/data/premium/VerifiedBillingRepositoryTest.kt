package pl.prawko.app.data.premium

import com.google.gson.JsonObject
import java.security.KeyPairGenerator
import java.security.Signature
import kotlin.io.encoding.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.prawko.app.domain.premium.BillingStatus
import pl.prawko.app.domain.premium.LifetimeProductId
import pl.prawko.app.domain.premium.OfflineAccessSeconds
import pl.prawko.app.domain.premium.PlayCode
import pl.prawko.app.domain.premium.PremiumPackage
import pl.prawko.app.domain.premium.PremiumPlan
import pl.prawko.app.domain.premium.PremiumPrice
import pl.prawko.app.domain.premium.PremiumProductId
import pl.prawko.app.ui.premium.isQuarterBetterValue

@OptIn(ExperimentalCoroutinesApi::class)
class VerifiedBillingRepositoryTest {
    @Test
    fun eachPlanRequiresVerifiedPurchaseAndUsesTheExactServerExpiry() = runTest {
        for (plan in PremiumPlan.entries) {
            val rig = Rig(backgroundScope)
            rig.result = { claims(plan = plan, paidUntil = Now + 1113) }
            val repo = rig.repository
            repo.refresh(showOffer = true)
            runCurrent()
            assertTrue(repo.state.value.canBuy(plan))
            assertEquals(Prices[plan], repo.state.value.prices[plan])

            var launches = 0
            repeat(2) { repo.buy(plan) { oldToken -> assertNull(oldToken); launches++; PlayCode.OK } }
            runCurrent()
            assertEquals(1, launches)
            assertEquals(BillingStatus.PURCHASE_IN_PROGRESS, repo.state.value.status)
            assertFalse(repo.hasAccess())

            rig.report(Purchased)
            runCurrent()
            assertTrue(repo.hasAccess())
            assertEquals(plan, repo.state.value.entitlement?.plan)
            assertEquals(Now + 1113, repo.state.value.entitlement?.paidUntil)
            assertFalse(rig.cache.receipt!!.envelope.contains(DemoToken))

            rig.elapsed += 1113_000
            assertFalse(repo.hasAccess())
        }
    }

    @Test
    fun cancellationPendingAndDisconnectedPlayDoNotUnlock() = runTest {
        val rig = Rig(backgroundScope)
        val repo = rig.repository
        repo.refresh(showOffer = true)
        runCurrent()
        repo.buy(PremiumPlan.WEEK) { PlayCode.OK }
        runCurrent()
        rig.store.events.emit(PlayReply(PlayCode.USER_CANCELED))
        runCurrent()
        assertEquals(BillingStatus.CANCELED, repo.state.value.status)
        assertFalse(repo.hasAccess())

        rig.report(StorePurchase(DemoToken, PremiumProductId, PurchaseStage.PENDING))
        runCurrent()
        assertEquals(BillingStatus.PENDING, repo.state.value.status)
        assertFalse(repo.state.value.canBuy(PremiumPlan.WEEK))
        assertEquals(0, rig.verified)

        rig.store.code = PlayCode.DISCONNECTED
        rig.store.owned = emptyList()
        repo.refresh()
        runCurrent()
        assertEquals(BillingStatus.DISCONNECTED, repo.state.value.status)
        assertFalse(repo.hasAccess())
    }

    @Test
    fun offlineRestartUsesMonotonicTimeAndNewBootRequiresVerification() = runTest {
        val rig = Rig(backgroundScope)
        rig.report(Purchased)
        runCurrent()
        assertTrue(rig.repository.hasAccess())
        rig.online = false
        rig.elapsed += 670_000
        val reopened = rig.newRepository()
        reopened.refresh()
        runCurrent()
        assertTrue(reopened.hasAccess())
        assertEquals(Now + 670, reopened.state.value.verifiedNow)
        assertEquals(BillingStatus.OFFLINE, reopened.state.value.status)
        // The clock injected into Billing contains only elapsed time and boot ID.
        rig.elapsed += OfflineAccessSeconds * 1_000
        assertFalse(reopened.hasAccess())

        rig.elapsed = 5000
        rig.boot++
        val rebooted = rig.newRepository()
        rebooted.refresh()
        runCurrent()
        assertFalse(rebooted.hasAccess())
        rig.online = true
        rebooted.refresh(restore = true)
        runCurrent()
        assertTrue(rebooted.hasAccess())
    }

    @Test
    fun restoreIncludesLegacyNonConsumableAndDoesNotOpenCheckoutAgain() = runTest {
        val rig = Rig(backgroundScope)
        rig.store.owned = listOf(StorePurchase(DemoToken, LifetimeProductId, PurchaseStage.PURCHASED))
        val reinstalled = rig.newRepository()
        reinstalled.refresh(showOffer = true, restore = true)
        runCurrent()
        assertEquals(BillingStatus.RESTORED, reinstalled.state.value.status)
        assertTrue(reinstalled.state.value.entitlement!!.lifetime)
        PremiumPlan.entries.forEach { reinstalled.buy(it) { error("Lifetime ownership must block every new checkout") } }
    }

    @Test
    fun aPendingTopupKeepsTheOldTermAndGoogleControlsTheExtendedEndDate() = runTest {
        val rig = Rig(backgroundScope)
        val repo = rig.repository
        val end = Now + 100_000
        rig.result = { claims(plan = PremiumPlan.WEEK, paidUntil = end, extendAfter = Now + 100) }
        rig.report(Purchased)
        runCurrent()
        repo.refresh(showOffer = true)
        runCurrent()
        assertFalse(repo.state.value.canBuy(PremiumPlan.QUARTER))
        rig.elapsed += 101_000
        repo.refresh()
        runCurrent()
        assertTrue(repo.state.value.canBuy(PremiumPlan.QUARTER))
        repo.buy(PremiumPlan.QUARTER) { old -> assertEquals(DemoToken, old); PlayCode.OK }
        runCurrent()
        val topup = StorePurchase("synthetic-second-token", PremiumProductId, PurchaseStage.PENDING)
        rig.report(topup)
        runCurrent()
        assertTrue(repo.hasAccess())
        assertEquals(end, repo.state.value.entitlement!!.paidUntil)
        assertEquals(BillingStatus.PENDING, repo.state.value.status)

        rig.result = { claims(plan = PremiumPlan.QUARTER, paidUntil = Now + 9_970_311) }
        rig.report(StorePurchase(topup.token, topup.productId, PurchaseStage.PURCHASED))
        runCurrent()
        assertEquals(Now + 9_970_311, repo.state.value.entitlement?.paidUntil)
        assertEquals(PremiumPlan.QUARTER, repo.state.value.entitlement?.plan)
    }

    @Test
    fun authoritativeRevocationClearsReceiptEvenWhenGoogleStillReturnsTheToken() = runTest {
        val rig = Rig(backgroundScope)
        rig.report(Purchased)
        runCurrent()
        rig.result = { null }
        rig.repository.refresh()
        runCurrent()
        assertTrue(rig.repository.hasAccess())
        assertEquals(BillingStatus.VERIFIER_UNAVAILABLE, rig.repository.state.value.status)
        rig.result = { claims(state = ProofState.REVOKED) }
        rig.repository.refresh()
        runCurrent()
        assertFalse(rig.repository.hasAccess())
        assertEquals(BillingStatus.REVOKED, rig.repository.state.value.status)
        assertNull(rig.cache.receipt)
    }

    @Test
    fun missingOffersOutdatedPriceAndUnavailableVerifierPreventCheckout() = runTest {
        val rig = Rig(backgroundScope)
        rig.store.priceReply = PlayReply(PlayCode.NO_PRODUCT)
        rig.repository.refresh(showOffer = true)
        runCurrent()
        assertEquals(BillingStatus.NO_PRODUCT, rig.repository.state.value.status)
        rig.store.priceReply = PlayReply(PlayCode.OK, Prices)
        rig.ready = false
        rig.repository.refresh(showOffer = true)
        runCurrent()
        assertEquals(BillingStatus.VERIFIER_UNAVAILABLE, rig.repository.state.value.status)
        assertFalse(rig.repository.state.value.canBuy(PremiumPlan.WEEK))
        rig.ready = true
        rig.repository.refresh(showOffer = true)
        runCurrent()
        rig.store.priceReply = PlayReply(PlayCode.OK, Prices - PremiumPlan.WEEK)
        rig.repository.buy(PremiumPlan.WEEK) { error("Missing plan must stop payment") }
        runCurrent()
        assertFalse(rig.repository.state.value.canBuy(PremiumPlan.WEEK))
        assertTrue(rig.repository.state.value.canBuy(PremiumPlan.MONTH))
    }

    @Test
    fun missingCheckoutCallbackRecoversByQueryingPlayAgain() = runTest {
        val rig = Rig(backgroundScope)
        val repo = rig.newRepository(periodic = true)
        repo.refresh(showOffer = true)
        runCurrent()
        repo.buy(PremiumPlan.WEEK) { PlayCode.OK }
        runCurrent()
        assertEquals(BillingStatus.PURCHASE_IN_PROGRESS, repo.state.value.status)
        rig.elapsed += 181_000
        advanceTimeBy(5_001)
        assertEquals(BillingStatus.READY, repo.state.value.status)
        assertTrue(repo.state.value.canBuy(PremiumPlan.WEEK))
    }

    @Test
    fun proofBindsInstallationPackageProductNonceTokenAndExpiry() {
        val payload = claims(paidUntil = Now + 300)
        val envelope = sign(payload)
        assertEquals(Now + 300L, Reader.read(envelope, Installation, Nonce, tokenHash(DemoToken), PremiumProductId)?.entitlement?.paidUntil)
        assertNull(Reader.read(envelope.replace("signature", "missing"), Installation))
        assertNull(Reader.read(envelope, Nonce))
        assertNull(Reader.read(envelope, Installation, Installation))
        assertNull(Reader.read(envelope, Installation, Nonce, "0".repeat(64)))
        assertNull(Reader.read(envelope, Installation, productId = LifetimeProductId))
        assertNull(Reader.read(sign(payload.deepCopy().apply { addProperty("packageName", "pl.prawko.app.qa") }), Installation))
        assertNull(Reader.read(sign(payload.deepCopy().apply { addProperty("expiresAt", Now + 301) }), Installation))
        assertNull(Reader.read(sign(payload.deepCopy().apply { addProperty("expiresAt", Now + OfflineAccessSeconds + 1) }), Installation))
    }

    @Test
    fun valueBadgeRequiresThreeComparableLocalizedPricesAndARealSaving() {
        assertTrue(isQuarterBetterValue(Prices))
        assertFalse(isQuarterBetterValue(Prices - PremiumPlan.WEEK))
        assertFalse(isQuarterBetterValue(Prices + (PremiumPlan.WEEK to PremiumPrice("3,00 €", 3_000_000, "EUR"))))
        assertFalse(isQuarterBetterValue(Prices + (PremiumPlan.QUARTER to PremiumPrice("71,00 zł", 71_000_000, "PLN"))))
    }

    private class Rig(private val scope: CoroutineScope) {
        val store = FakeStore()
        val cache = FakeCache()
        var online = true
        var ready = true
        var boot = 8
        var elapsed = 2_000L
        var verified = 0
        var result: (StorePurchase) -> JsonObject? = { purchase -> claims(product = purchase.productId, token = purchase.token) }
        private val verifier = object : PremiumVerifier {
            override val configured = true
            override suspend fun decode(envelope: String) = Reader.read(envelope, Installation)
            override suspend fun ready() = ready
            override suspend fun verify(purchase: StorePurchase): VerifiedReceipt? {
                verified++
                val envelope = result(purchase)?.apply {
                    addProperty("tokenHash", tokenHash(purchase.token))
                    addProperty("issuedAt", Now + (elapsed - 2_000).coerceAtLeast(0) / 1_000)
                }?.let(::sign) ?: return null
                val proof = Reader.read(envelope, Installation, Nonce, tokenHash(purchase.token), purchase.productId) ?: return null
                return VerifiedReceipt(envelope, proof)
            }
        }
        val repository = newRepository()

        fun newRepository(periodic: Boolean = false) = VerifiedBillingRepository(
            store, verifier, cache, scope, { online }, { BillingClock(elapsed, boot) }, periodic = periodic,
        )

        suspend fun report(purchase: StorePurchase) {
            store.owned = listOf(purchase)
            store.events.emit(PlayReply(PlayCode.OK, store.owned))
        }
    }

    private class FakeStore : PlayStore {
        val events = MutableSharedFlow<PlayReply<List<StorePurchase>>>(extraBufferCapacity = 8)
        override val updates = events
        var code = PlayCode.OK
        var owned = emptyList<StorePurchase>()
        var priceReply = PlayReply(PlayCode.OK, Prices)
        override suspend fun purchases() = PlayReply(code, owned)
        override suspend fun offers() = priceReply
    }

    private class FakeCache : EntitlementCache {
        var receipt: CachedReceipt? = null
        override suspend fun read() = receipt
        override suspend fun write(receipt: CachedReceipt) { this.receipt = receipt }
        override suspend fun clear() { receipt = null }
    }

    private companion object {
        const val Now = 1_791_000_000L
        const val DemoToken = "synthetic-store-token"
        const val Installation = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        const val Nonce = "zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz"
        val Purchased = StorePurchase(DemoToken, PremiumProductId, PurchaseStage.PURCHASED)
        val Keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val Reader = PremiumProof(Base64.encode(Keys.public.encoded))
        val UrlEncoding = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
        val Prices = mapOf(
            PremiumPlan.WEEK to PremiumPrice("9,99 zł", 9_990_000L, "PLN"),
            PremiumPlan.MONTH to PremiumPrice("19,99 zł", 19_990_000L, "PLN"),
            PremiumPlan.QUARTER to PremiumPrice("39,99 zł", 39_990_000L, "PLN"),
        )

        fun claims(
            plan: PremiumPlan = PremiumPlan.WEEK,
            paidUntil: Long = Now + 700_000,
            extendAfter: Long? = null,
            product: String = PremiumProductId,
            token: String = DemoToken,
            state: ProofState = ProofState.ENTITLED,
        ) = JsonObject().apply {
            addProperty("v", 2)
            addProperty("packageName", PremiumPackage)
            addProperty("productId", product)
            addProperty("installation", Installation)
            addProperty("nonce", Nonce)
            addProperty("status", state.name)
            addProperty("issuedAt", Now)
            addProperty("expiresAt", if (product == PremiumProductId) minOf(paidUntil, Now + OfflineAccessSeconds) else Now + OfflineAccessSeconds)
            addProperty("tokenHash", tokenHash(token))
            if (state == ProofState.ENTITLED && product == PremiumProductId) {
                addProperty("basePlanId", plan.id)
                addProperty("paidUntil", paidUntil)
                extendAfter?.let { addProperty("extendAfter", it) }
            }
        }

        fun sign(claims: JsonObject): String {
            val bytes = claims.toString().encodeToByteArray()
            val signature = Signature.getInstance("SHA256withRSA").apply { initSign(Keys.private); update(bytes) }.sign()
            return JsonObject().apply {
                addProperty("payload", UrlEncoding.encode(bytes))
                addProperty("signature", UrlEncoding.encode(signature))
            }.toString()
        }
    }
}
