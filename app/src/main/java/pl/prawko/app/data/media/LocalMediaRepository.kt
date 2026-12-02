package pl.prawko.app.data.media

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.StatFs
import android.util.LruCache
import androidx.core.net.toUri
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import pl.prawko.app.domain.LocalMedia
import pl.prawko.app.domain.MediaRepository
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionMediaReference
import pl.prawko.app.domain.QuestionMediaType
import pl.prawko.app.domain.primaryMediaReference

private const val ASSET_URI_PREFIX = "asset:///"
private const val MAX_IMAGE_DIMENSION = 16_384

class LocalMediaRepository internal constructor(
    context: Context,
    private val online: OnlineMediaStore?,
    private val networkAvailable: () -> Boolean,
) : MediaRepository {
    constructor(context: Context) : this(context, null, { false })

    private val appContext = context.applicationContext
    private val storage = MediaPackStore(
        root = File(appContext.noBackupFilesDir, "catalog-media"),
        parseManifest = ::parseManifest,
        downloadCache = File(appContext.cacheDir, "catalog-media-download"),
        availableSpace = { StatFs(appContext.noBackupFilesDir.absolutePath).availableBytes },
    )
    private val legacyFolder = File(appContext.cacheDir, "catalog-media")
    private val validation = LruCache<String, Boolean>(4_096)
    private val installLock = Mutex()
    private val codecs by lazy { MediaCodecList(MediaCodecList.REGULAR_CODECS) }

    override suspend fun resolve(datasetVersion: String, reference: QuestionMediaReference): LocalMedia? =
        resolve(datasetVersion, reference, streamVideo = true)

    override suspend fun prepareExamMedia(datasetVersion: String, reference: QuestionMediaReference): LocalMedia? =
        resolve(datasetVersion, reference, streamVideo = false)

    private suspend fun resolve(
        datasetVersion: String,
        reference: QuestionMediaReference,
        streamVideo: Boolean,
    ): LocalMedia? = withContext(Dispatchers.IO) {
        val path = reference.validatedPath() ?: return@withContext null
        if (!MediaVersionPattern.matches(datasetVersion)) return@withContext null
        val type = requireNotNull(reference.type)

        val localFiles = sequence {
            storage.locate(datasetVersion, path)?.let { yield(it) }
            locateLegacyMedia(legacyFolder, datasetVersion, path)?.let { yield(it) }
        }
        for (file in localFiles) {
            val uri = Uri.fromFile(file).toString()
            val stamp = "$uri:${file.length()}:${file.lastModified()}"
            if (usable(uri, type, stamp)) return@withContext LocalMedia(type, uri)
        }

        if (path in bundledPaths) {
            val bundledUri = "${ASSET_URI_PREFIX}catalog/$path"
            if (usable(bundledUri, type, bundledUri)) return@withContext LocalMedia(type, bundledUri)
        }

        val remote = online?.takeIf { datasetVersion == HostedMediaVersion } ?: return@withContext null
        val job = currentCoroutineContext()
        val cached = runInterruptible { remote.cached(path) { job.ensureActive() } }
        cached?.let { return@withContext LocalMedia(type, Uri.fromFile(it).toString()) }
        if (!networkAvailable()) return@withContext null
        if (streamVideo && type == QuestionMediaType.VIDEO) {
            return@withContext LocalMedia(type, hostedAssetUrl(path).toString())
        }
        val file = runInterruptible { remote.fetch(path) { job.ensureActive() } }
        LocalMedia(type, Uri.fromFile(file).toString())
    }

    private val bundledPaths: Set<String> by lazy {
        appContext.assets.list("catalog/media").orEmpty().mapTo(hashSetOf()) { "media/$it" }
    }

    override suspend fun availableQuestions(questions: List<Question>, online: Boolean): Set<String> =
        withContext(Dispatchers.IO) {
            val accessible = online && this@LocalMediaRepository.online != null && networkAvailable()
            val result = hashSetOf<String>()
            for ((version, group) in questions.groupBy(Question::datasetVersion)) {
                if (!MediaVersionPattern.matches(version)) continue
                val canStream = accessible && version == HostedMediaVersion
                val paths = if (canStream) emptySet() else availablePaths(version)
                for (question in group) {
                    val reference = question.primaryMediaReference
                    if (reference == null || reference.validatedPath()?.let { canStream || it in paths } == true) {
                        result.add(question.id)
                    }
                }
            }
            result
        }

    private fun availablePaths(version: String): Set<String> = buildSet {
        addAll(bundledPaths)
        addAll(storage.availablePaths(version))
        File(legacyFolder, version).listFiles().orEmpty()
            .filter { MediaPackDigestPattern.matches(it.name) }
            .forEach { folder -> File(folder, "media").list().orEmpty().forEach { add("media/$it") } }
        if (version == HostedMediaVersion) addAll(online?.cachedPaths().orEmpty())
    }

    internal fun videoStore(uri: String): OnlineMediaStore? = online?.takeIf {
        val path = "media/${uri.substringAfterLast('/')}"
        path.endsWith(".mp4") && MediaPathPattern.matches(path) && hostedAssetUrl(path).toString() == uri
    }

    override suspend fun invalidate(media: LocalMedia) = withContext(Dispatchers.IO) {
        val path = "media/${media.uri.substringAfterLast('/')}"
        if (MediaPathPattern.matches(path) && media.uri.startsWith(Uri.fromFile(File(appContext.cacheDir, OnlineCacheFolder)).toString() + "/")) {
            online?.remove(path)
        }
    }

    /** Installs an independently verified pack into private persistent storage. */
    suspend fun installPack(
        datasetVersion: String,
        archive: InputStream,
        expectedZipSha256: String,
    ): MediaPackInstallation = installPack(datasetVersion, archive, expectedZipSha256, null, null)

    internal suspend fun installPack(
        datasetVersion: String,
        archive: InputStream,
        expectedZipSha256: String,
        expectedPackId: String?,
        archiveBytes: Long?,
        transfer: MediaPackTransfer? = null,
    ): MediaPackInstallation = withContext(Dispatchers.IO) {
        installLock.withLock {
            val context = currentCoroutineContext()
            storage.install(datasetVersion, archive, expectedZipSha256.trim().lowercase(), expectedPackId, archiveBytes, transfer) {
                context.ensureActive()
            }.also { validation.evictAll() }
        }
    }

    internal fun availableSpace(): Long = storage.availableBytes()

    internal suspend fun presentPacks(version: String, expected: Map<String, String?>): Int = withContext(Dispatchers.IO) {
        storage.presentPacks(version, expected)
    }

    internal suspend fun recoverInterruptedInstallations(datasetVersion: String) = withContext(Dispatchers.IO) {
        installLock.withLock { storage.recoverInterruptedInstallations(datasetVersion) }
    }

    internal suspend fun verifiedInstallation(datasetVersion: String, checksum: MediaPackChecksum): MediaPackInstallation? =
        withContext(Dispatchers.IO) {
            installLock.withLock {
                val context = currentCoroutineContext()
                storage.verifiedInstallation(datasetVersion, checksum.sha256, checksum.packId) { context.ensureActive() }
            }
        }

    private fun usable(uri: String, type: QuestionMediaType, stamp: String): Boolean {
        validation.get(stamp)?.let { return it }
        val valid = try {
            when (type) {
                QuestionMediaType.IMAGE -> validJpeg(uri)
                QuestionMediaType.VIDEO -> validMp4(uri)
            }
        } catch (_: IOException) {
            false
        } catch (_: RuntimeException) {
            false
        }
        validation.put(stamp, valid)
        return valid
    }

    private fun validJpeg(uri: String): Boolean {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        appContext.openLocalMedia(uri).use { BitmapFactory.decodeStream(it, null, options) }
        return options.outMimeType == "image/jpeg" &&
            options.outWidth in 1..MAX_IMAGE_DIMENSION && options.outHeight in 1..MAX_IMAGE_DIMENSION
    }

    private fun validMp4(uri: String): Boolean {
        appContext.openLocalMedia(uri).use { stream ->
            // Prepared clips are MP4/AVC, with an ISO Base Media File Type box at the start.
            val header = stream.buffered()
            repeat(4) { if (header.read() < 0) return false }
            if (buildString { repeat(4) { append(header.read().toChar()) } } != "ftyp") return false
        }
        val extractor = MediaExtractor()
        try {
            if (uri.startsWith(ASSET_URI_PREFIX)) {
                appContext.assets.openFd(uri.removePrefix(ASSET_URI_PREFIX)).use { asset ->
                    extractor.setDataSource(asset.fileDescriptor, asset.startOffset, asset.length)
                }
            } else {
                extractor.setDataSource(appContext, uri.toUri(), null)
            }
            return (0 until extractor.trackCount).any { index ->
                val format = extractor.getTrackFormat(index)
                format.getString(MediaFormat.KEY_MIME) == "video/avc" &&
                    format.containsKey(MediaFormat.KEY_DURATION) &&
                    format.getLong(MediaFormat.KEY_DURATION) > 0 &&
                    codecs.findDecoderForFormat(format) != null
            }
        } finally {
            extractor.release()
        }
    }
}

internal const val OnlineCacheFolder = "question-media"

private fun QuestionMediaReference.validatedPath(): String? {
    val path = assetPath ?: return null
    val extension = MediaPathPattern.matchEntire(path)?.groupValues?.get(2) ?: return null
    val expected = if (extension == "jpg") QuestionMediaType.IMAGE else QuestionMediaType.VIDEO
    return path.takeIf { type == expected }
}

internal fun Context.openLocalMedia(uri: String): InputStream {
    if (uri.startsWith(ASSET_URI_PREFIX)) {
        return assets.open(uri.removePrefix(ASSET_URI_PREFIX))
    }

    val local = uri.toUri()
    require(local.scheme == "file") { "Obsługiwane są tylko lokalne pliki multimedialne." }
    return contentResolver.openInputStream(local) ?: throw IOException("Plik jest niedostępny.")
}

internal fun parseManifest(json: String): MediaPackManifest {
    val manifest = JSONObject(json)
    val files = manifest.getJSONArray("files")
    val entries = List(files.length()) { index ->
        val item = files.getJSONObject(index)
        val size = item.get("sizeBytes")
        require(size is Int || size is Long) { "Rozmiar pliku musi być liczbą całkowitą." }
        MediaPackFile(item.getString("path"), (size as Number).toLong())
    }
    return MediaPackManifest(
        (manifest.get("schemaVersion") as? Int) ?: throw IllegalArgumentException("Nieprawidłowa wersja manifestu."),
        manifest.getString("datasetVersion"),
        manifest.getString("packId"),
        entries,
    )
}
