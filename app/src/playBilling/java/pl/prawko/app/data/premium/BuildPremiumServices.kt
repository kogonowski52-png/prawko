package pl.prawko.app.data.premium

import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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
import pl.prawko.app.domain.premium.PlayCode
import pl.prawko.app.domain.premium.PremiumProductId

internal fun createPremiumServices(context: Context, scope: CoroutineScope): PremiumServices {
    val store = GooglePlayStore(context)
    val storage = PremiumStorage(context.noBackupFilesDir)
    val verifier = HttpPremiumVerifier(
        BuildConfig.PREMIUM_VERIFY_URL, BuildConfig.PREMIUM_PUBLIC_KEY, storage,
    )
    val network = context.getSystemService(ConnectivityManager::class.java)
    val repository = VerifiedBillingRepository(store, verifier, storage, scope, online = {
        network.getNetworkCapabilities(network.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }, now = ::epochSeconds)
    return PremiumServices(repository, store::launch)
}

private class GooglePlayStore(context: Context) : PlayStore {
    private val purchaseEvents = Channel<PlayReply<List<StorePurchase>>>(Channel.UNLIMITED)
    override val updates = purchaseEvents.receiveAsFlow()
    private val client = BillingClient.newBuilder(context)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .setListener { result, purchases -> purchaseEvents.trySend(PlayReply(result.code(), matching(purchases.orEmpty()))) }
        .build()
    private var offer: Pair<ProductDetails, String>? = null

    override suspend fun purchases(): PlayReply<List<StorePurchase>> {
        val connection = connect()
        if (connection != PlayCode.OK) return PlayReply(connection)
        val params = QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
        return callback { done ->
            client.queryPurchasesAsync(params) { result, purchases -> done(result.code(), matching(purchases)) }
        }
    }

    override suspend fun price(): PlayReply<String> {
        offer = null
        val connection = connect()
        if (connection != PlayCode.OK) return PlayReply(connection)
        val product = QueryProductDetailsParams.Product.newBuilder().setProductId(PremiumProductId)
            .setProductType(BillingClient.ProductType.INAPP).build()
        val params = QueryProductDetailsParams.newBuilder().setProductList(listOf(product)).build()
        val result = callback { done ->
            client.queryProductDetailsAsync(params) { response, products -> done(response.code(), products.productDetailsList) }
        }
        if (result.code != PlayCode.OK) return PlayReply(result.code)
        val details = result.value?.firstOrNull { it.productId == PremiumProductId && it.productType == BillingClient.ProductType.INAPP }
            ?: return PlayReply(PlayCode.NO_PRODUCT)
        val oneTime = details.oneTimePurchaseOfferDetailsList.orEmpty().singleOrNull {
            it.rentalDetails == null && it.preorderDetails == null && it.offerId == null && it.purchaseOptionId == PurchaseOption
        } ?: return PlayReply(PlayCode.NO_PRODUCT)
        offer = details to (oneTime.offerToken ?: return PlayReply(PlayCode.NO_PRODUCT))
        return PlayReply(PlayCode.OK, oneTime.formattedPrice)
    }

    fun launch(activity: Activity): PlayCode {
        val current = offer ?: return PlayCode.NO_PRODUCT
        if (activity.isFinishing || activity.isDestroyed ||
            (activity as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) != true
        ) return PlayCode.USER_CANCELED
        val product = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(current.first).setOfferToken(current.second).build()
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(product)).build()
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
        if (purchase.products != listOf(PremiumProductId) || purchase.purchaseToken.isBlank()) return@mapNotNull null
        when (purchase.purchaseState) {
            Purchase.PurchaseState.PURCHASED -> StorePurchase(purchase.purchaseToken, PurchaseStage.PURCHASED)
            Purchase.PurchaseState.PENDING -> StorePurchase(purchase.purchaseToken, PurchaseStage.PENDING)
            else -> null
        }
    }
}

private const val PurchaseOption = "lifetime"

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
    private val receipt = AtomicFile(File(directory, "premium-proof.json"))
    private val identity = AtomicFile(File(directory, "premium-installation"))
    // Access is serialized by the billing repository and moved off the UI thread.
    private val installation by lazy {
        read(identity)?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{43}")) }
            ?: randomProofId().also { save(identity, it) }
    }

    fun installationId(): String = installation

    override suspend fun read(): String? = withContext(Dispatchers.IO) { read(receipt) }
    override suspend fun write(envelope: String) = withContext(Dispatchers.IO) { save(receipt, envelope) }
    override suspend fun clear() = withContext(Dispatchers.IO) { receipt.delete() }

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

private fun epochSeconds() = System.currentTimeMillis() / 1_000

private class HttpPremiumVerifier(
    private val endpoint: String,
    publicKey: String,
    private val storage: PremiumStorage,
) : PremiumVerifier {
    private val codec = publicKey.takeIf { it.isNotEmpty() }?.let { runCatching { PremiumProof(it) }.getOrNull() }
    override val configured = endpoint.isNotEmpty() && codec != null
    private var installation: String? = null

    override suspend fun decode(envelope: String, now: Long) = withContext(Dispatchers.IO) {
        val id = installationId() ?: return@withContext null
        codec?.read(envelope, id, now)
    }

    override suspend fun ready(): Boolean = request(null)?.second?.state == ProofState.READY

    override suspend fun verify(token: String): String? = request(token)?.first

    private suspend fun request(token: String?): Pair<String, SignedProof>? = withContext(Dispatchers.IO) {
        val id = installationId() ?: return@withContext null
        val nonce = randomProofId()
        val connection = URL(endpoint).openConnection() as HttpsURLConnection
        try {
            val body = proofRequest(id, nonce, token).encodeToByteArray()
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
            val parsed = codec?.read(envelope, id, epochSeconds(), nonce, token?.let(::tokenHash) ?: "")
                ?: return@withContext null
            envelope to parsed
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
