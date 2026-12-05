package pl.prawko.app.data.premium

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pl.prawko.app.domain.premium.BillingRepository
import pl.prawko.app.domain.premium.BillingStatus
import pl.prawko.app.domain.premium.PlayCode
import pl.prawko.app.domain.premium.PremiumEntitlement
import pl.prawko.app.domain.premium.PremiumPlan
import pl.prawko.app.domain.premium.PremiumPrice
import pl.prawko.app.domain.premium.PremiumState

internal data class PlayReply<T>(val code: PlayCode, val value: T? = null)
internal enum class PurchaseStage { PURCHASED, PENDING }
internal class StorePurchase(val token: String, val productId: String, val stage: PurchaseStage)

internal interface PlayStore {
    val updates: Flow<PlayReply<List<StorePurchase>>>
    suspend fun purchases(): PlayReply<List<StorePurchase>>
    suspend fun offers(): PlayReply<Map<PremiumPlan, PremiumPrice>>
}

internal data class VerifiedReceipt(val envelope: String, val proof: SignedProof)
internal data class BillingClock(val elapsedMillis: Long, val bootCount: Int?)
internal data class CachedReceipt(val envelope: String, val anchor: BillingClock)

internal interface PremiumVerifier {
    val configured: Boolean
    suspend fun decode(envelope: String): SignedProof?
    suspend fun ready(): Boolean
    suspend fun verify(purchase: StorePurchase): VerifiedReceipt?
}

internal interface EntitlementCache {
    suspend fun read(): CachedReceipt?
    suspend fun write(receipt: CachedReceipt)
    suspend fun clear()
}

private data class ActiveReceipt(val receipt: CachedReceipt, val proof: SignedProof) {
    fun now(clock: BillingClock): Long? {
        if (clock.bootCount != receipt.anchor.bootCount || clock.elapsedMillis < receipt.anchor.elapsedMillis) return null
        return proof.issuedAt + (clock.elapsedMillis - receipt.anchor.elapsedMillis) / 1_000
    }

    fun entitlement(clock: BillingClock) = now(clock)?.let { time -> proof.entitlement?.takeIf { it.validAt(time) } }
}

internal class VerifiedBillingRepository(
    private val store: PlayStore,
    private val verifier: PremiumVerifier,
    private val cache: EntitlementCache,
    private val scope: CoroutineScope,
    private val online: () -> Boolean,
    private val clock: () -> BillingClock,
    periodic: Boolean = true,
    private val onVerifiedPurchase: (VerifiedReceipt) -> Unit = {},
) : BillingRepository {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(PremiumState(status = if (verifier.configured) BillingStatus.LOADING else BillingStatus.DISABLED))
    override val state = _state.asStateFlow()
    @Volatile private var active: ActiveReceipt? = null
    private var activeToken: String? = null
    private var loadedCache = false
    private var getOffer = false
    private var lastRefresh = 0L
    private var checkoutStarted: Long? = null

    init {
        if (verifier.configured) {
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                store.updates.collect { event ->
                    mutex.withLock {
                        checkoutStarted = null
                        loadCache()
                        when (event.code) {
                            PlayCode.OK -> synchronize(reported = event.value.orEmpty())
                            PlayCode.ALREADY_OWNED -> synchronize(restore = true)
                            else -> _state.update { it.copy(busy = false, status = event.code.status()) }
                        }
                    }
                }
            }
            if (periodic) scope.launch {
                while (true) {
                    delay(5_000)
                    publishAccess()
                    mutex.withLock {
                        val snapshot = state.value
                        val retrySoon = checkoutStarted != null || snapshot.pending || snapshot.status in RetryStatuses
                        val interval = if (retrySoon) 60_000L else 15 * 60_000L
                        if (clock().elapsedMillis - lastRefresh >= interval && online() && !waitingForCheckout()) {
                            loadCache()
                            synchronize()
                        }
                    }
                }
            }
        }
    }

    override fun hasAccess() = active?.entitlement(clock()) != null

    override fun refresh(showOffer: Boolean, restore: Boolean) {
        if (!verifier.configured) return
        scope.launch {
            mutex.withLock {
                loadCache()
                if (showOffer) getOffer = true
                if (!waitingForCheckout()) synchronize(restore)
            }
        }
    }

    override fun buy(plan: PremiumPlan, launch: (String?) -> PlayCode) {
        if (!state.value.canBuy(plan) || !mutex.tryLock()) return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val shownPrice = state.value.prices[plan]
                getOffer = true
                synchronize()
                if (!state.value.canBuy(plan) || shownPrice != state.value.prices[plan]) return@launch
                val replacing = state.value.entitlement != null
                if (replacing && activeToken == null) return@launch
                when (val code = launch(activeToken.takeIf { replacing })) {
                    PlayCode.ALREADY_OWNED -> synchronize(restore = true)
                    else -> {
                        if (code == PlayCode.OK) checkoutStarted = clock().elapsedMillis
                        _state.update { it.copy(status = code.status()) }
                    }
                }
            } finally {
                _state.update { it.copy(busy = false) }
                mutex.unlock()
            }
        }
    }

    private fun waitingForCheckout(): Boolean {
        val started = checkoutStarted ?: return false
        if (clock().elapsedMillis - started < 180_000) return true
        checkoutStarted = null
        return false
    }

    private suspend fun synchronize(restore: Boolean = false, reported: List<StorePurchase> = emptyList()) {
        lastRefresh = clock().elapsedMillis
        publishAccess()
        if (!online()) {
            _state.update { it.copy(status = BillingStatus.OFFLINE, checkoutAvailable = false, busy = false) }
            return
        }
        _state.update { it.copy(busy = true, checkoutAvailable = false) }
        val result = store.purchases()
        if (result.code != PlayCode.OK && result.value.isNullOrEmpty() && reported.isEmpty()) {
            _state.update { it.copy(status = result.code.status(), busy = false) }
            return
        }
        val purchases = (result.value.orEmpty() + reported)
            .sortedBy { it.stage } // PURCHASED supersedes an older PENDING report for the same token.
            .distinctBy { it.token }
        reconcile(purchases, restore, complete = result.code == PlayCode.OK)
        if (getOffer && result.code == PlayCode.OK && state.value.status != BillingStatus.VERIFIER_UNAVAILABLE &&
            !state.value.pending && state.value.entitlement?.lifetime != true
        ) loadOffers()
        _state.update { it.copy(busy = false) }
    }

    private suspend fun reconcile(purchases: List<StorePurchase>, restore: Boolean, complete: Boolean) {
        val purchased = purchases.filter { it.stage == PurchaseStage.PURCHASED }
        val pending = purchases.any { it.stage == PurchaseStage.PENDING }
        if (purchased.isNotEmpty()) _state.update { it.copy(status = BillingStatus.VERIFYING) }
        var uncertain = !complete
        var waiting = pending
        var expired = false
        var revoked = false
        var best: Pair<StorePurchase, ActiveReceipt>? = null
        for (purchase in purchased) {
            // Anchor at request start so transfer delay cannot extend the signed period.
            val anchor = clock()
            val verified = verifier.verify(purchase)
            val receipt = verified?.let { ActiveReceipt(CachedReceipt(it.envelope, anchor), it.proof) }
            when (receipt?.proof?.state) {
                ProofState.ENTITLED -> {
                    val term = receipt.entitlement(clock()) ?: continue
                    val better = best?.second?.proof?.entitlement
                    if (better == null || term.covers(better)) {
                        best = purchase to receipt
                    }
                }
                ProofState.PENDING -> waiting = true
                ProofState.EXPIRED -> {
                    expired = true
                    if (active?.proof?.entitlement?.tokenHash == tokenHash(purchase.token)) dropReceipt()
                }
                ProofState.REVOKED -> {
                    revoked = true
                    if (active?.proof?.entitlement?.tokenHash == tokenHash(purchase.token)) dropReceipt()
                }
                else -> uncertain = true
            }
        }
        val previous = state.value.entitlement
        val stillVerified = active?.entitlement(clock())
        if (best != null && (stillVerified == null || !uncertain && !waiting ||
                requireNotNull(best.second.proof.entitlement).covers(stillVerified))
        ) {
            activeToken = best.first.token
            active = best.second
            safelyPersist { cache.write(best.second.receipt) }
            onVerifiedPurchase(VerifiedReceipt(best.second.receipt.envelope, best.second.proof))
        } else if (best == null && !uncertain && !waiting) dropReceipt()
        // A pending top-up or a transport error cannot displace an already verified term.
        publishAccess()
        val status = when {
            waiting -> BillingStatus.PENDING
            uncertain -> BillingStatus.VERIFIER_UNAVAILABLE
            best != null -> if (restore) BillingStatus.RESTORED else BillingStatus.READY
            revoked -> BillingStatus.REVOKED
            expired || state.value.status == BillingStatus.EXPIRED -> BillingStatus.EXPIRED
            previous != null -> BillingStatus.REVOKED
            restore -> BillingStatus.NO_PURCHASE
            else -> BillingStatus.READY
        }
        _state.update { it.copy(pending = waiting, status = status) }
    }

    private suspend fun loadOffers() {
        val reply = store.offers()
        val prices = reply.value.orEmpty()
        val ready = reply.code == PlayCode.OK && prices.isNotEmpty() && verifier.ready()
        _state.update { snapshot ->
            val notice = when {
                reply.code != PlayCode.OK -> reply.code.status()
                prices.isEmpty() -> BillingStatus.NO_PRODUCT
                !ready -> BillingStatus.VERIFIER_UNAVAILABLE
                snapshot.status in setOf(BillingStatus.RESTORED, BillingStatus.NO_PURCHASE, BillingStatus.REVOKED, BillingStatus.EXPIRED) -> snapshot.status
                else -> BillingStatus.READY
            }
            snapshot.copy(prices = prices, checkoutAvailable = ready, status = notice)
        }
    }

    private suspend fun loadCache() {
        if (loadedCache) return
        loadedCache = true
        val receipt = try { cache.read() } catch (error: CancellationException) { throw error } catch (_: IOException) { null }
        if (receipt == null) return
        val proof = verifier.decode(receipt.envelope)
        if (proof?.state != ProofState.ENTITLED || receipt.anchor.bootCount == null) {
            _state.update { it.copy(status = BillingStatus.RECHECK_REQUIRED) }
            return
        }
        active = ActiveReceipt(receipt, proof)
        publishAccess()
    }

    private suspend fun dropReceipt() {
        active = null
        activeToken = null
        safelyPersist { cache.clear() }
    }

    private fun publishAccess() {
        val receipt = active
        val current = clock()
        val now = receipt?.now(current)
        val entitlement = receipt?.entitlement(current)
        _state.update { snapshot ->
            val notice = when {
                receipt == null || entitlement != null || snapshot.busy || snapshot.status == BillingStatus.PURCHASE_IN_PROGRESS -> snapshot.status
                now != null && receipt.proof.entitlement?.paidUntil?.let { now >= it } == true -> BillingStatus.EXPIRED
                else -> BillingStatus.RECHECK_REQUIRED
            }
            snapshot.copy(entitlement = entitlement, verifiedNow = now ?: 0L, status = notice)
        }
    }

    private suspend fun safelyPersist(operation: suspend () -> Unit) {
        try {
            operation()
        } catch (_: IOException) {
            _state.update { it.copy(status = BillingStatus.ERROR) }
        }
    }

    private companion object {
        val RetryStatuses = setOf(BillingStatus.OFFLINE, BillingStatus.DISCONNECTED, BillingStatus.VERIFIER_UNAVAILABLE, BillingStatus.RECHECK_REQUIRED)
    }
}

private fun PremiumEntitlement.covers(other: PremiumEntitlement): Boolean =
    lifetime || (!other.lifetime && requireNotNull(paidUntil) >= requireNotNull(other.paidUntil))

private fun PlayCode.status(): BillingStatus = when (this) {
    PlayCode.OK -> BillingStatus.PURCHASE_IN_PROGRESS
    PlayCode.USER_CANCELED -> BillingStatus.CANCELED
    PlayCode.UNAVAILABLE -> BillingStatus.UNAVAILABLE
    PlayCode.DISCONNECTED -> BillingStatus.DISCONNECTED
    PlayCode.OFFLINE -> BillingStatus.OFFLINE
    PlayCode.NO_PRODUCT -> BillingStatus.NO_PRODUCT
    PlayCode.ALREADY_OWNED, PlayCode.ERROR -> BillingStatus.ERROR
}
