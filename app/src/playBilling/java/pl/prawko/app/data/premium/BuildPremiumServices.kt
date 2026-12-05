package pl.prawko.app.data.premium

import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.provider.Settings
import android.util.AtomicFile
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pl.prawko.app.BuildConfig
import pl.prawko.app.domain.premium.LifetimeProductId
import pl.prawko.app.domain.premium.PlayCode
import pl.prawko.app.domain.premium.PremiumPlan
import pl.prawko.app.domain.premium.PremiumPrice
import pl.prawko.app.domain.premium.PremiumProductId

internal fun createPremiumServices(context: Context, scope: CoroutineScope): PremiumServices {
    val store = GooglePlayStore(context)
    val storage = PremiumStorage(context.noBackupFilesDir)
    val verifier = HttpPremiumVerifier(
        BuildConfig.PREMIUM_VERIFY_URL, BuildConfig.PREMIUM_PUBLIC_KEY, storage,
    )
    val network = context.getSystemService(ConnectivityManager::class.java)
    val boot = try {
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1).takeIf { it >= 0 }
    } catch (_: SecurityException) { null }
    val repository = VerifiedBillingRepository(store, verifier, storage, scope, online = {
        network.getNetworkCapabilities(network.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }, clock = { BillingClock(SystemClock.elapsedRealtime(), boot) })
    return PremiumServices(repository, store::launch)
}

private class GooglePlayStore(context: Context) : PlayStore {
    private val purchaseEvents = Channel<PlayReply<List<StorePurchase>>>(Channel.UNLIMITED)
    override val updates = purchaseEvents.receiveAsFlow()
    private val client = BillingClient.newBuilder(context)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().enablePrepaidPlans().build())
        .enableAutoServiceReconnection()
        .setListener { result, purchases -> purchaseEvents.trySend(PlayReply(result.code(), matching(purchases.orEmpty()))) }
        .build()
    private var offers = emptyMap<PremiumPlan, Pair<ProductDetails, String>>()

    override suspend fun purchases(): PlayReply<List<StorePurchase>> {
        val connection = connect()
        if (connection != PlayCode.OK) return PlayReply(connection)
        val prepaid = queryPurchases(BillingClient.ProductType.SUBS)
        val legacy = queryPurchases(BillingClient.ProductType.INAPP)
        val code = if (prepaid.code != PlayCode.OK) prepaid.code else legacy.code
        return PlayReply(code, prepaid.value.orEmpty() + legacy.value.orEmpty())
    }

    private suspend fun queryPurchases(type: String): PlayReply<List<StorePurchase>> {
        val params = QueryPurchasesParams.newBuilder().setProductType(type).build()
        return callback { done ->
            client.queryPurchasesAsync(params) { result, purchases -> done(result.code(), matching(purchases)) }
        }
    }

    override suspend fun offers(): PlayReply<Map<PremiumPlan, PremiumPrice>> {
        offers = emptyMap()
        val connection = connect()
        if (connection != PlayCode.OK) return PlayReply(connection)
        val product = QueryProductDetailsParams.Product.newBuilder().setProductId(PremiumProductId)
            .setProductType(BillingClient.ProductType.SUBS).build()
        val params = QueryProductDetailsParams.newBuilder().setProductList(listOf(product)).build()
        val result = callback { done ->
            client.queryProductDetailsAsync(params) { response, products -> done(response.code(), products.productDetailsList) }
        }
        if (result.code != PlayCode.OK) return PlayReply(result.code)
        val details = result.value.orEmpty().singleOrNull {
            it.productId == PremiumProductId && it.productType == BillingClient.ProductType.SUBS
        } ?: return PlayReply(PlayCode.NO_PRODUCT)
        val selected = mutableMapOf<PremiumPlan, Pair<ProductDetails, String>>()
        val prices = buildMap {
            for (plan in PremiumPlan.entries) {
                val base = details.subscriptionOfferDetails.orEmpty().singleOrNull {
                    it.basePlanId == plan.id && it.offerId == null && it.installmentPlanDetails == null
                } ?: continue
                val phase = base.pricingPhases.pricingPhaseList.singleOrNull() ?: continue
                if (phase.recurrenceMode != ProductDetails.RecurrenceMode.NON_RECURRING || phase.billingPeriod != plan.period ||
                    phase.formattedPrice.isBlank() || phase.priceAmountMicros <= 0 || !phase.priceCurrencyCode.matches(Regex("[A-Z]{3}")) ||
                    base.offerToken.isBlank()
                ) continue
                selected[plan] = details to base.offerToken
                put(plan, PremiumPrice(phase.formattedPrice, phase.priceAmountMicros, phase.priceCurrencyCode))
            }
        }
        offers = selected
        return PlayReply(if (prices.isEmpty()) PlayCode.NO_PRODUCT else PlayCode.OK, prices)
    }

    @Suppress("DEPRECATION") // Billing 9.1 still accepts the subscription update mode with the old token.
    fun launch(activity: Activity, plan: PremiumPlan, oldPurchaseToken: String?): PlayCode {
        val current = offers[plan] ?: return PlayCode.NO_PRODUCT
        if (activity.isFinishing || activity.isDestroyed ||
            (activity as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) != true
        ) return PlayCode.USER_CANCELED
        val product = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(current.first).setOfferToken(current.second).build()
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(product)).apply {
            if (oldPurchaseToken != null) {
                setSubscriptionUpdateParams(BillingFlowParams.SubscriptionUpdateParams.newBuilder()
                    .setOldPurchaseToken(oldPurchaseToken)
                    .setSubscriptionReplacementMode(BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.CHARGE_FULL_PRICE)
                    .build())
            }
        }.build()
        return try {
            client.launchBillingFlow(activity, params).code()
        } catch (_: IllegalStateException) {
            PlayCode.DISCONNECTED
        } catch (_: SecurityException) {
            PlayCode.UNAVAILABLE
        }
    }

    private suspend fun connect(): PlayCode {
        // With automatic reconnection the SDK reconnects before each operation after its first setup.
        if (client.isReady || connectedOnce) return PlayCode.OK
        return callback<Unit> { done ->
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) = done(result.code(), Unit)
                override fun onBillingServiceDisconnected() = done(PlayCode.DISCONNECTED, Unit)
            })
        }.code.also { connectedOnce = it == PlayCode.OK }
    }

    private var connectedOnce = false

    private suspend fun <T> callback(start: ((PlayCode, T) -> Unit) -> Unit): PlayReply<T> = try {
        withTimeoutOrNull(12_000) {
            suspendCancellableCoroutine { continuation ->
                val delivered = java.util.concurrent.atomic.AtomicBoolean()
                start { code, value ->
                    if (delivered.compareAndSet(false, true) && continuation.isActive) {
                        continuation.resume(PlayReply(code, value))
                    }
                }
            }
        } ?: PlayReply(PlayCode.DISCONNECTED)
    } catch (error: CancellationException) {
        throw error
    } catch (_: IllegalStateException) {
        PlayReply(PlayCode.DISCONNECTED)
    } catch (_: SecurityException) {
        PlayReply(PlayCode.UNAVAILABLE)
    }

    private fun matching(purchases: List<Purchase>): List<StorePurchase> = purchases.mapNotNull { purchase ->
        val product = purchase.products.singleOrNull()
        if (product !in setOf(PremiumProductId, LifetimeProductId) || purchase.purchaseToken.isBlank()) return@mapNotNull null
        val stage = when (purchase.purchaseState) {
            Purchase.PurchaseState.PURCHASED -> PurchaseStage.PURCHASED
            Purchase.PurchaseState.PENDING -> PurchaseStage.PENDING
            else -> return@mapNotNull null
        }
        StorePurchase(purchase.purchaseToken, requireNotNull(product), stage)
    }
}

private fun BillingResult.code() = when (responseCode) {
    BillingResponseCode.OK -> PlayCode.OK
    BillingResponseCode.USER_CANCELED -> PlayCode.USER_CANCELED
    BillingResponseCode.ITEM_ALREADY_OWNED -> PlayCode.ALREADY_OWNED
    BillingResponseCode.SERVICE_DISCONNECTED, BillingResponseCode.SERVICE_UNAVAILABLE -> PlayCode.DISCONNECTED
    BillingResponseCode.BILLING_UNAVAILABLE, BillingResponseCode.FEATURE_NOT_SUPPORTED -> PlayCode.UNAVAILABLE
    BillingResponseCode.NETWORK_ERROR -> PlayCode.OFFLINE
    BillingResponseCode.ITEM_UNAVAILABLE -> PlayCode.NO_PRODUCT
    else -> PlayCode.ERROR
}

private class PremiumStorage(directory: File) : EntitlementCache {
    private val proofFile = AtomicFile(File(directory, "premium-proof-v2.json"))
    private val identity = AtomicFile(File(directory, "premium-installation"))
    // Access is serialized by the billing repository and moved off the UI thread.
    private val installation by lazy {
        read(identity)?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{43}")) }
            ?: randomProofId().also { save(identity, it) }
    }

    fun installationId(): String = installation

    override suspend fun read(): CachedReceipt? = withContext(Dispatchers.IO) {
        val stored = read(proofFile) ?: return@withContext null
        runCatching {
            val fields = JsonParser.parseString(stored).asJsonObject
            val anchor = BillingClock(fields.get("elapsed").asLong, fields.get("boot")?.asInt)
            CachedReceipt(fields.get("proof").asString, anchor)
        }.getOrNull()
    }
    override suspend fun write(receipt: CachedReceipt) = withContext(Dispatchers.IO) {
        val payload = JsonObject().apply {
            addProperty("proof", receipt.envelope)
            addProperty("elapsed", receipt.anchor.elapsedMillis)
            receipt.anchor.bootCount?.let { addProperty("boot", it) }
        }
        save(proofFile, payload.toString())
    }
    override suspend fun clear() = withContext(Dispatchers.IO) { proofFile.delete() }

    private fun read(file: AtomicFile): String? = try {
        file.openRead().use { input ->
            val buffer = ByteArray(MaxProofBytes + 1)
            val size = input.readNBytesCompat(buffer)
            buffer.decodeToString(endIndex = size).takeIf { size <= MaxProofBytes }
        }
    } catch (_: java.io.FileNotFoundException) {
        null
    }

    private fun save(file: AtomicFile, value: String) {
        val pending = file.startWrite()
        try {
            pending.write(value.encodeToByteArray())
            file.finishWrite(pending)
        } catch (error: java.io.IOException) {
            file.failWrite(pending)
            throw error
        }
    }
}

private const val MaxProofBytes = 8_192

private fun java.io.InputStream.readNBytesCompat(buffer: ByteArray): Int {
    var count = 0
    while (count < buffer.size) {
        val read = read(buffer, count, buffer.size - count)
        if (read < 0) break
        count += read
    }
    return count
}

private class HttpPremiumVerifier(
    private val endpoint: String,
    publicKey: String,
    private val storage: PremiumStorage,
) : PremiumVerifier {
    private val codec = publicKey.takeIf { it.isNotEmpty() }?.let { runCatching { PremiumProof(it) }.getOrNull() }
    override val configured = endpoint.isNotEmpty() && codec != null
    private var installation: String? = null

    override suspend fun decode(envelope: String) = withContext(Dispatchers.IO) {
        val id = installationId() ?: return@withContext null
        codec?.read(envelope, id)
    }

    override suspend fun ready(): Boolean = request(PremiumProductId, null)?.proof?.state == ProofState.READY

    override suspend fun verify(purchase: StorePurchase): VerifiedReceipt? = request(purchase.productId, purchase.token)

    private suspend fun request(product: String, token: String?): VerifiedReceipt? = withContext(Dispatchers.IO) {
        val id = installationId() ?: return@withContext null
        val nonce = randomProofId()
        val connection = URL(endpoint).openConnection() as HttpsURLConnection
        try {
            val body = proofRequest(id, nonce, product, token).encodeToByteArray()
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 22_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            if (connection.responseCode != 200) return@withContext null
            val buffer = ByteArray(MaxProofBytes + 1)
            val size = connection.inputStream.use { it.readNBytesCompat(buffer) }
            if (size > MaxProofBytes) return@withContext null
            val envelope = buffer.decodeToString(endIndex = size)
            val parsed = codec?.read(envelope, id, nonce, token?.let(::tokenHash) ?: "", product)
                ?: return@withContext null
            VerifiedReceipt(envelope, parsed)
        } catch (_: java.io.IOException) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun installationId(): String? = try {
        installation ?: storage.installationId().also { installation = it }
    } catch (_: java.io.IOException) {
        null
    }
}
