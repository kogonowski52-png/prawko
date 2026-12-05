package pl.prawko.app.data.promo

import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pl.prawko.app.data.premium.BillingClock
import pl.prawko.app.data.premium.CachedReceipt
import pl.prawko.app.data.premium.VerifiedReceipt
import pl.prawko.app.data.premium.randomProofId
import pl.prawko.app.domain.promo.PromoAccess
import pl.prawko.app.domain.promo.PromoResult
import pl.prawko.app.domain.promo.PromoState

internal class PromoIdentity(val credential: String, val installation: String)

internal data class PromoReply(val result: String, val envelope: String? = null)

internal interface PromoTransport {
    suspend fun send(
        identity: PromoIdentity,
        nonce: String,
        action: String,
        fields: Map<String, String>,
        playProof: String?,
    ): PromoReply?
}

internal interface PromoLocalStorage {
    suspend fun identity(create: Boolean): PromoIdentity?
    suspend fun read(): CachedReceipt?
    suspend fun save(receipt: CachedReceipt)
    suspend fun clear()
}

internal class PromoRepository(
    private val reader: PromoProofReader,
    private val transport: PromoTransport,
    private val storage: PromoLocalStorage,
    private val scope: CoroutineScope,
    private val online: () -> Boolean,
    private val clock: () -> BillingClock,
    periodic: Boolean = true,
) : PromoAccess {
    private val lock = Mutex()
    private val manual = AtomicBoolean()
    private val mutable = MutableStateFlow(PromoState())
    override val state = mutable.asStateFlow()

    @Volatile private var access: AnchoredPromo? = null
    private var cacheLoaded = false
    private var lastRefresh = 0L
    private var pendingRedemption: Pair<String, String>? = null
    private var pendingRecovery: Pair<String, String>? = null
    private var lastAttribution: Pair<String, Long>? = null

    init {
        if (periodic) scope.launch {
            while (true) {
                delay(5_000)
                publish()
                if (online() && clock().elapsedMillis - lastRefresh >= 15 * 60_000L) refresh()
            }
        }
    }

    override fun hasAccess(): Boolean = access?.term(clock()) != null

    override fun refresh() {
        scope.launch {
            lock.withLock {
                try {
                    load()
                    if (online()) request("status", create = false)
                } catch (_: IOException) {
                    publish()
                }
            }
        }
    }

    override fun register() = action { request("register") }

    override fun redeem(code: String) = action {
        val normalized = code.trim().uppercase(java.util.Locale.ROOT)
        val id = pendingRedemption?.takeIf { it.first == normalized }?.second ?: randomProofId()
        pendingRedemption = normalized to id
        val result = request("redeem", mapOf("value" to normalized, "requestId" to id))
        if (result != PromoResult.UNAVAILABLE && result != PromoResult.OFFLINE) pendingRedemption = null
        result
    }

    override fun setRecoveryKey() = action {
        val (key, id) = pendingRecovery ?: (randomProofId() to randomProofId()).also { pendingRecovery = it }
        val result = request("recovery", mapOf("key" to key, "requestId" to id))
        if (result == PromoResult.RECOVERY_SET) mutable.update { it.copy(recoveryKey = key) }
        if (result != PromoResult.UNAVAILABLE && result != PromoResult.OFFLINE) pendingRecovery = null
        result
    }

    override fun restore(key: String) = action { request("restore", mapOf("key" to key.trim())) }

    override fun hideRecoveryKey() {
        mutable.update { it.copy(recoveryKey = null) }
    }

    fun attribute(receipt: VerifiedReceipt) {
        val hash = receipt.proof.entitlement?.tokenHash ?: return
        if (receipt.proof.purchaseStartedAt == null) return
        scope.launch {
            lock.withLock {
                try {
                    load()
                    if (state.value.accountId == null || !online()) return@withLock
                    val now = clock().elapsedMillis
                    if (lastAttribution?.let { it.first == hash && now - it.second < 15 * 60_000L } == true) return@withLock
                    lastAttribution = hash to now
                    request("conversion", create = false, playProof = receipt.envelope)
                } catch (_: IOException) {
                    // Attribution is independent from granting and acknowledging Play purchases.
                }
            }
        }
    }

    private fun action(run: suspend () -> PromoResult) {
        if (!manual.compareAndSet(false, true)) return
        mutable.update { it.copy(busy = true, result = PromoResult.IDLE, recoveryKey = null) }
        scope.launch {
            try {
                val result = lock.withLock {
                    load()
                    if (!online()) PromoResult.OFFLINE else run()
                }
                mutable.update { it.copy(result = result) }
            } catch (_: IOException) {
                mutable.update { it.copy(result = PromoResult.UNAVAILABLE) }
            } finally {
                mutable.update { it.copy(busy = false) }
                manual.set(false)
            }
        }
    }

    private suspend fun load() {
        if (cacheLoaded) return
        val identity = storage.identity(create = false)
        val saved = if (identity != null) try { storage.read() } catch (_: IOException) { null } else null
        if (saved != null && identity != null && saved.anchor.bootCount != null) {
            reader.read(saved.envelope, identity.installation, identity.credential)?.let {
                access = AnchoredPromo(it, saved.anchor)
            }
        }
        cacheLoaded = true
        publish()
    }

    private suspend fun request(
        action: String,
        fields: Map<String, String> = emptyMap(),
        create: Boolean = true,
        playProof: String? = null,
    ): PromoResult {
        val anchor = clock()
        lastRefresh = anchor.elapsedMillis
        val identity = storage.identity(create) ?: return PromoResult.ACCOUNT_NOT_FOUND
        val nonce = randomProofId()
        val reply = transport.send(identity, nonce, action, fields, playProof) ?: return PromoResult.UNAVAILABLE
        val result = PromoResult.entries.firstOrNull { it.name == reply.result } ?: PromoResult.UNAVAILABLE
        if (reply.envelope == null) {
            if (result == PromoResult.UNAUTHORIZED || result == PromoResult.ACCOUNT_NOT_FOUND) {
                access = null
                clearSaved()
                publish()
            }
            return when (result) {
                PromoResult.ACCOUNT_NOT_FOUND, PromoResult.UNAUTHORIZED, PromoResult.RATE_LIMITED,
                PromoResult.RECOVERY_INVALID, PromoResult.ACCOUNT_IN_USE -> result
                else -> PromoResult.UNAVAILABLE
            }
        }
        val proof = reader.read(reply.envelope, identity.installation, identity.credential, nonce)
            ?: return PromoResult.UNAVAILABLE
        access = AnchoredPromo(proof, anchor)
        try {
            storage.save(CachedReceipt(reply.envelope, anchor))
        } catch (_: IOException) {
            clearSaved()
        }
        publish()
        return result
    }

    private suspend fun clearSaved() {
        try {
            storage.clear()
        } catch (error: CancellationException) {
            throw error
        } catch (_: IOException) {
            // Access in the current process already reflects the authoritative response.
        }
    }

    private fun publish() {
        val receipt = access
        val current = clock()
        val now = receipt?.serverTime(current)
        val proof = receipt?.proof
        val term = receipt?.term(current)
        val expired = proof?.kind == PromoAccessKind.EXPIRED || (now != null && proof?.until?.let { now >= it } == true)
        mutable.update {
            it.copy(
                accountId = proof?.accountId,
                term = term,
                verifiedNow = now,
                expired = expired,
                needsRefresh = term == null && !expired && proof?.kind == PromoAccessKind.ACTIVE,
                recoverySet = proof?.recoverySet == true,
            )
        }
    }
}
