package pl.prawko.app.data.premium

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
import pl.prawko.app.domain.premium.PremiumState

internal data class PlayReply<T>(val code: PlayCode, val value: T? = null)
internal enum class PurchaseStage { PURCHASED, PENDING }
internal class StorePurchase(val token: String, val stage: PurchaseStage)

internal interface PlayStore {
    val updates: Flow<PlayReply<List<StorePurchase>>>
    suspend fun purchases(): PlayReply<List<StorePurchase>>
    suspend fun price(): PlayReply<String>
}

internal interface PremiumVerifier {
    val configured: Boolean
    suspend fun decode(envelope: String, now: Long): SignedProof?
    suspend fun ready(): Boolean
    suspend fun verify(token: String): String?
}

internal interface EntitlementCache {
    suspend fun read(): String?
    suspend fun write(envelope: String)
    suspend fun clear()
}

internal class VerifiedBillingRepository(
    private val store: PlayStore,
    private val verifier: PremiumVerifier,
    private val cache: EntitlementCache,
    private val scope: CoroutineScope,
    private val online: () -> Boolean,
    private val now: () -> Long,
    periodic: Boolean = true,
) : BillingRepository {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(PremiumState(status = if (verifier.configured) BillingStatus.LOADING else BillingStatus.DISABLED))
    override val state = _state.asStateFlow()
    private var loadedCache = false
    private var getOffer = false
    private var lastRefresh = 0L

    init {
        if (verifier.configured) {
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                store.updates.collect { event ->
                    mutex.withLock {
                        loadCache()
                        when (event.code) {
                            PlayCode.OK -> applyPurchases(event.value.orEmpty(), fromUpdate = true)
                            PlayCode.ALREADY_OWNED -> syncPurchases(restore = true)
                            else -> _state.update { it.copy(busy = false, status = event.code.status()) }
                        }
                    }
                }
            }
            if (periodic) scope.launch {
                while (true) {
                    delay(60_000)
                    mutex.withLock {
                        val current = state.value
                        expire()
                        val retryConnection = current.status in setOf(BillingStatus.OFFLINE, BillingStatus.DISCONNECTED) &&
                            (current.entitlement != null || current.hasStorePurchase || getOffer)
                        val renew = current.hasStorePurchase &&
                            (state.value.entitlement == null || now() - lastRefresh >= 6 * 60 * 60)
                        if (online() && (retryConnection || renew)) synchronize()

                    }
                }
            }
        }
    }

    override fun refresh(showOffer: Boolean, restore: Boolean) {
        if (!verifier.configured) return
        scope.launch {
            mutex.withLock {
                loadCache()
                if (showOffer) getOffer = true
                synchronize(restore)
            }
        }
    }

    override fun buy(launch: () -> PlayCode) {
        if (!state.value.canBuy || !mutex.tryLock()) return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                expire()
                if (!online()) {
                    _state.update { it.copy(status = BillingStatus.OFFLINE, checkoutAvailable = false) }
                    return@launch
                }
                val shownPrice = state.value.formattedPrice
                if (!syncPurchases() || !state.value.canBuy) return@launch
                _state.update { it.copy(busy = true) }
                loadOffer()
                _state.update { it.copy(busy = false) }
                if (!state.value.canBuy || shownPrice != state.value.formattedPrice) return@launch
                when (val code = launch()) {
                    PlayCode.ALREADY_OWNED -> syncPurchases(restore = true)
                    else -> _state.update {
                        it.copy(
                            status = code.status(),
                            checkoutAvailable = it.checkoutAvailable && (code == PlayCode.OK || code == PlayCode.USER_CANCELED),
                        )
                    }
                }
            } finally {
                _state.update { it.copy(busy = false) }
                mutex.unlock()
            }
        }
    }

    private suspend fun synchronize(restore: Boolean = false) {
        if (syncPurchases(restore) && getOffer && !state.value.hasStorePurchase && state.value.entitlement == null) {
            loadOffer()
        }
    }

    private suspend fun syncPurchases(restore: Boolean = false): Boolean {
        lastRefresh = now()
        expire()
        if (!online()) {
            _state.update { it.copy(status = BillingStatus.OFFLINE, checkoutAvailable = false, busy = false) }
            return false
        }
        _state.update { it.copy(busy = true) }
        val result = store.purchases()
        if (result.code == PlayCode.OK) {
            applyPurchases(result.value.orEmpty(), restore)
        } else {
            _state.update { it.copy(status = result.code.status(), checkoutAvailable = false, busy = false) }
        }
        return result.code == PlayCode.OK
    }

    private suspend fun applyPurchases(purchases: List<StorePurchase>, restore: Boolean = false, fromUpdate: Boolean = false) {
        val owned = purchases.firstOrNull { it.stage == PurchaseStage.PURCHASED }
        if (owned != null) {
            _state.update { it.copy(status = BillingStatus.VERIFYING, hasStorePurchase = true, busy = true) }
            val envelope = verifier.verify(owned.token)
            val proof = envelope?.let { verifier.decode(it, now()) }
            when (proof?.state) {
                ProofState.ENTITLED -> {
                    val entitlement = requireNotNull(proof.entitlement)
                    _state.update {
                        it.copy(
                            entitlement = entitlement, busy = false, checkoutAvailable = false,
                            status = if (restore) BillingStatus.RESTORED else BillingStatus.READY,
                        )
                    }
                    // A storage error can remove offline access after a restart, without granting an unverified purchase.
                    writeCache { cache.write(envelope) }
                }
                ProofState.PENDING -> revoke(BillingStatus.PENDING, hasStorePurchase = true)
                ProofState.REVOKED -> revoke(BillingStatus.REVOKED, hasStorePurchase = true)
                else -> _state.update { it.copy(status = BillingStatus.VERIFIER_UNAVAILABLE, busy = false, checkoutAvailable = false) }
            }
        } else if (purchases.any { it.stage == PurchaseStage.PENDING }) {
            revoke(BillingStatus.PENDING, hasStorePurchase = true)
        } else if (!fromUpdate) {
            val notice = when {
                state.value.entitlement != null -> BillingStatus.REVOKED
                restore -> BillingStatus.NO_PURCHASE
                else -> BillingStatus.READY
            }
            revoke(notice, hasStorePurchase = false)
        } else {
            _state.update { it.copy(status = BillingStatus.ERROR, busy = false, checkoutAvailable = false) }
        }
    }

    private suspend fun loadOffer() {
        val offer = store.price()
        val ready = offer.code == PlayCode.OK && offer.value != null && verifier.ready()
        _state.update { state ->
            val notice = when {
                offer.code != PlayCode.OK -> offer.code.status()
                offer.value == null -> BillingStatus.NO_PRODUCT
                !ready -> BillingStatus.VERIFIER_UNAVAILABLE
                state.status in setOf(BillingStatus.NO_PURCHASE, BillingStatus.REVOKED) -> state.status
                else -> BillingStatus.READY
            }
            state.copy(formattedPrice = offer.value, checkoutAvailable = ready, status = notice)
        }
    }

    private suspend fun loadCache() {
        if (loadedCache) return
        loadedCache = true
        val envelope = try { cache.read() } catch (error: CancellationException) { throw error } catch (_: Exception) { null }
        val entitlement = envelope?.let { verifier.decode(it, now()) }?.entitlement
        _state.update { it.copy(entitlement = entitlement) }
    }

    private suspend fun revoke(status: BillingStatus, hasStorePurchase: Boolean) {
        val hadEntitlement = state.value.entitlement != null
        if (hadEntitlement) writeCache { cache.clear() }
        _state.update {
            it.copy(
                entitlement = null, status = status, hasStorePurchase = hasStorePurchase, busy = false,
                checkoutAvailable = it.checkoutAvailable && !hasStorePurchase && !hadEntitlement,
            )
        }
    }

    private fun expire() {
        _state.update { if (it.entitlement?.validAt(now()) == false) it.copy(entitlement = null) else it }
    }

    private suspend fun writeCache(write: suspend () -> Unit) {
        try {
            write()
        } catch (error: CancellationException) {
            throw error
        } catch (_: java.io.IOException) {
            _state.update { it.copy(status = BillingStatus.ERROR) }
        }
    }
}

private fun PlayCode.status(): BillingStatus = when (this) {
    PlayCode.OK -> BillingStatus.PURCHASE_IN_PROGRESS
    PlayCode.USER_CANCELED -> BillingStatus.CANCELED
    PlayCode.UNAVAILABLE -> BillingStatus.UNAVAILABLE
    PlayCode.DISCONNECTED -> BillingStatus.DISCONNECTED
    PlayCode.OFFLINE -> BillingStatus.OFFLINE
    PlayCode.NO_PRODUCT -> BillingStatus.NO_PRODUCT
    PlayCode.ALREADY_OWNED, PlayCode.ERROR -> BillingStatus.ERROR
}
