package pl.prawko.app.data.media

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.byteArrayPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pl.prawko.app.data.prawkoPreferences

internal enum class MediaNetwork {
    OFFLINE, WIFI, OTHER;

    fun allows(wifiOnly: Boolean): Boolean = this == WIFI || (this == OTHER && !wifiOnly)
}

internal data class MediaDownloadSnapshot(
    val wifiOnly: Boolean,
    val trusted: Boolean,
    val plan: MediaDownloadPlan?,
)

internal data class OfflinePackStatus(val installed: Int, val total: Int, val canDownload: Boolean)

internal class MediaDownloader(
    context: Context,
    val version: String,
    val pinnedIndexSha: String?,
    transport: MediaHttpsTransport,
    val network: Flow<MediaNetwork>,
    private val media: LocalMediaRepository,
    private val hostedPackCount: Int = 0,
) {
    private val appContext = context.applicationContext
    private val preferences = appContext.prawkoPreferences
    private val downloadLock = Mutex()
    private val wifiOnlyKey = booleanPreferencesKey("media_download_wifi_only")
    private val localShaKey = stringPreferencesKey("media_download_trust_$version")
    private val indexKey = byteArrayPreferencesKey("media_download_index_$version")
    private val sizesKey = stringSetPreferencesKey("media_download_sizes_$version")
    private val engine = MediaDownloadEngine(
        version,
        transport,
        recover = { media.recoverInterruptedInstallations(version) },
        verified = { media.verifiedInstallation(version, it) },
        available = media::availableSpace,
        install = { checksum, input, size, transfer ->
            media.installPack(version, input, checksum.sha256, checksum.packId, size, transfer)
        },
    )

    suspend fun restore(onSettings: (wifiOnly: Boolean, trusted: Boolean) -> Unit): MediaDownloadSnapshot =
        withContext(Dispatchers.IO) {
            val saved = preferences.data.first()
            val wifiOnly = saved[wifiOnlyKey] ?: true
            val trusted = trust(saved)
            onSettings(wifiOnly, trusted != null)
            val checksums = savedChecksums(saved)
            val plan = checksums?.let { engine.inspect(it, sizes(saved)) }
            MediaDownloadSnapshot(wifiOnly, trusted != null, plan)
        }

    suspend fun hasTrust(): Boolean = trust(preferences.data.first()) != null

    suspend fun offlineStatus(): OfflinePackStatus = withContext(Dispatchers.IO) {
        val saved = preferences.data.first()
        val expected = savedChecksums(saved)?.associate { it.packId to it.sha256 }
            ?: (1..hostedPackCount).associate { "pack-%03d".format(Locale.ROOT, it) to null }
        OfflinePackStatus(media.presentPacks(version, expected), expected.size, trust(saved) != null)
    }

    private fun savedChecksums(saved: Preferences): List<MediaPackChecksum>? = trust(saved)?.let { digest ->
        saved[indexKey]?.takeIf { mediaIndexSha256(it) == digest }?.let { authenticatedMediaIndex(it, version, digest) }
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        preferences.edit { it[wifiOnlyKey] = enabled }
    }

    suspend fun trustLocalIndex(uri: Uri) = withContext(Dispatchers.IO) {
        check(pinnedIndexSha == null)
        val input = appContext.contentResolver.openInputStream(uri) ?: throw IOException("Nie udało się otworzyć spisu.")
        val bytes = input.use(::readMediaIndex)
        parseMediaChecksums(bytes.inputStream(), version)
        val digest = mediaIndexSha256(bytes)
        preferences.edit { saved ->
            if (saved[localShaKey] != digest) saved.remove(sizesKey)
            saved[localShaKey] = digest
            saved[indexKey] = bytes
        }
    }

    suspend fun prepare(
        wifiOnly: Boolean,
        recheckSizes: Boolean = true,
        onUpdate: (MediaDownloadPlan) -> Unit,
    ): MediaDownloadPlan = withContext(Dispatchers.IO) {
        val saved = preferences.data.first()
        val digest = requireNotNull(trust(saved)) { "Wybierz oryginalny plik SHA256SUMS." }
        val index = engine.fetchIndex(wifiOnly)
        val checksums = authenticatedMediaIndex(index, version, digest)
        val knownSizes = if (saved[indexKey]?.contentEquals(index) == true) sizes(saved) else emptyMap()
        val inspected = engine.inspect(checksums, knownSizes)
        val initial = if (recheckSizes) {
            inspected.copy(packs = inspected.packs.map { if (it.installedFiles == null) it.copy(sizeBytes = null) else it })
        } else inspected
        onUpdate(initial)
        savePlan(digest, index, initial)
        val measured = engine.measure(initial, wifiOnly, onUpdate)
        savePlan(digest, index, measured)
        measured
    }

    suspend fun downloadAll(
        wifiOnly: Boolean,
        recheckSizes: Boolean,
        onUpdate: (MediaDownloadPlan, MediaPackDownloadProgress?) -> Unit,
    ) = withContext(Dispatchers.IO) {
        downloadLock.withLock {
            val plan = prepare(wifiOnly, recheckSizes) { onUpdate(it, null) }
            engine.install(plan, wifiOnly, onUpdate)
        }
    }

    private fun trust(saved: Preferences): String? = pinnedIndexSha ?: saved[localShaKey]

    private fun sizes(saved: Preferences): Map<String, Long> = buildMap {
        for (pair in saved[sizesKey].orEmpty()) {
            val size = pair.substringAfter(':').toLongOrNull()?.takeIf { it in 1..MAX_MEDIA_PACK_BYTES } ?: continue
            put(pair.substringBefore(':'), size)
        }
    }

    private suspend fun savePlan(trustedSha: String, index: ByteArray, plan: MediaDownloadPlan) {
        preferences.edit { saved ->
            if (trust(saved) != trustedSha) throw MediaDownloadException("Spis został zmieniony. Sprawdź paczki ponownie.")
            saved[indexKey] = index
            saved[sizesKey] = plan.packs.mapNotNull { pack ->
                pack.sizeBytes?.let { "${pack.checksum.name}:$it" }
            }.toSet()
        }
    }
}
