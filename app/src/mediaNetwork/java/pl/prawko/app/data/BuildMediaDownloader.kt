package pl.prawko.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.io.File
import java.net.HttpURLConnection
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import pl.prawko.app.BuildConfig
import pl.prawko.app.data.media.HostedMediaPackCount
import pl.prawko.app.data.media.HostedMediaVersion
import pl.prawko.app.data.media.LocalMediaRepository
import pl.prawko.app.data.media.MediaAssetTransport
import pl.prawko.app.data.media.MediaDownloadException
import pl.prawko.app.data.media.MediaDownloader
import pl.prawko.app.data.media.MediaHttpsTransport
import pl.prawko.app.data.media.MediaNetwork
import pl.prawko.app.data.media.OnlineCacheFolder
import pl.prawko.app.data.media.OnlineMediaStore

internal fun createMediaRepository(context: Context): LocalMediaRepository {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val store = OnlineMediaStore(File(context.cacheDir, OnlineCacheFolder), MediaAssetTransport())
    return LocalMediaRepository(context, store) {
        connectivity.getNetworkCapabilities(connectivity.activeNetwork).mediaNetwork() != MediaNetwork.OFFLINE
    }
}

internal fun createMediaDownloader(context: Context, media: LocalMediaRepository): MediaDownloader {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val connection = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(capabilities.mediaNetwork())
            }

            override fun onLost(network: Network) {
                trySend(MediaNetwork.OFFLINE)
            }
        }
        connectivity.registerDefaultNetworkCallback(callback)
        trySend(connectivity.getNetworkCapabilities(connectivity.activeNetwork).mediaNetwork())
        awaitClose { connectivity.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()
    val transport = MediaHttpsTransport { url, wifiOnly ->
        val network = connectivity.activeNetwork
        val current = connectivity.getNetworkCapabilities(network).mediaNetwork()
        if (network == null || !current.allows(wifiOnly)) {
            throw MediaDownloadException(if (wifiOnly) "Połącz telefon z Wi-Fi." else "Połącz telefon z internetem.")
        }
        // Bind each request so a transfer started on Wi-Fi cannot switch to mobile data.
        network.openConnection(url) as HttpURLConnection
    }
    return MediaDownloader(
        context,
        version = HostedMediaVersion,
        pinnedIndexSha = BuildConfig.PRAWKO_MEDIA_INDEX_SHA256.ifEmpty { null },
        transport = transport,
        network = connection,
        media = media,
        hostedPackCount = HostedMediaPackCount,
    )
}

private fun NetworkCapabilities?.mediaNetwork(): MediaNetwork = when {
    this == null || !hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> MediaNetwork.OFFLINE
    hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> MediaNetwork.WIFI
    else -> MediaNetwork.OTHER
}
