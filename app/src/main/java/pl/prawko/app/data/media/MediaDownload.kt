package pl.prawko.app.data.media

import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class RemoteMediaPack(
    val checksum: MediaPackChecksum,
    val sizeBytes: Long? = null,
    val installedFiles: Int? = null,
    val problem: String? = null,
)

internal data class MediaDownloadPlan(val packs: List<RemoteMediaPack>, val freeBytes: Long) {
    val installedCount: Int = packs.count { it.installedFiles != null }
    val fileCount: Int = packs.sumOf { it.installedFiles ?: 0 }
    val complete: Boolean = installedCount == packs.size
    val totalBytes: Long? = packs.sumKnownSizes()
    val installedBytes: Long? = packs.filter { it.installedFiles != null }.sumKnownSizes()
    val remainingBytes: Long = estimateMediaSpace(
        packs.mapNotNull { pack -> (pack.sizeBytes ?: MAX_MEDIA_PACK_BYTES).takeIf { pack.installedFiles == null } },
    )
    val nextPackBytes: Long? = packs.firstNotNullOfOrNull { pack ->
        pack.sizeBytes?.takeIf { pack.installedFiles == null }?.let(::downloadSpace)
    }

    private fun List<RemoteMediaPack>.sumKnownSizes(): Long? =
        if (all { it.sizeBytes != null }) sumOf { requireNotNull(it.sizeBytes) } else null
}

internal data class MediaPackDownloadProgress(
    val name: String,
    val totalBytes: Long,
    val receivedBytes: Long = 0,
    val verifying: Boolean = false,
)

internal fun mediaIndexSha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

internal fun authenticatedMediaIndex(bytes: ByteArray, version: String, trustedSha: String): List<MediaPackChecksum> {
    require(MediaPackDigestPattern.matches(trustedSha) && mediaIndexSha256(bytes) == trustedSha) {
        "SHA256SUMS z serwera różni się od zaufanego spisu. Sprawdź oryginalny plik lub ustawienie APK."
    }
    return parseMediaChecksums(bytes.inputStream(), version)
}

// Server packs are ZIP_STORED. The shared installer checks the exact extracted size before writing it.
private fun downloadSpace(zipBytes: Long) = estimateMediaSpace(listOf(zipBytes))

internal class MediaDownloadEngine(
    val version: String,
    private val transport: MediaHttpsTransport,
    private val recover: suspend () -> Unit,
    private val verified: suspend (MediaPackChecksum) -> MediaPackInstallation?,
    private val available: () -> Long,
    private val install: suspend (MediaPackChecksum, InputStream, Long, MediaPackTransfer) -> MediaPackInstallation,
) {
    suspend fun fetchIndex(wifiOnly: Boolean): ByteArray = transport.index(version, wifiOnly)

    suspend fun inspect(checksums: List<MediaPackChecksum>, knownSizes: Map<String, Long>): MediaDownloadPlan {
        recover()
        val packs = checksums.map { checksum ->
            currentCoroutineContext().ensureActive()
            RemoteMediaPack(checksum, knownSizes[checksum.name], installedFiles = verified(checksum)?.fileCount)
        }
        return MediaDownloadPlan(packs, available())
    }

    suspend fun measure(
        initial: MediaDownloadPlan,
        wifiOnly: Boolean,
        onUpdate: (MediaDownloadPlan) -> Unit,
    ): MediaDownloadPlan {
        var plan = initial
        for ((index, pack) in initial.packs.withIndex()) {
            if (pack.sizeBytes != null) continue
            val name = pack.checksum.name
            val measured = try {
                pack.copy(sizeBytes = transport.archiveSize(version, name, wifiOnly), problem = null)
            } catch (error: MediaDownloadException) {
                currentCoroutineContext().ensureActive()
                if (!error.fileUnavailable) throw MediaDownloadException("$name · ${mediaDownloadMessage(error)}")
                pack.copy(problem = mediaDownloadMessage(error))
            }
            plan = plan.updated(index, measured, available())
            onUpdate(plan)
        }
        return plan
    }

    suspend fun install(
        initial: MediaDownloadPlan,
        wifiOnly: Boolean,
        onUpdate: (MediaDownloadPlan, MediaPackDownloadProgress?) -> Unit,
    ) {
        var plan = initial
        for ((index, pack) in initial.packs.withIndex()) {
            currentCoroutineContext().ensureActive()
            val size = pack.sizeBytes ?: continue
            if (pack.installedFiles != null) continue
            val required = downloadSpace(size)
            val free = available()
            if (free < required) throw MediaSpaceException(required, free)
            plan = plan.copy(freeBytes = free)
            val progress = MediaPackDownloadProgress(pack.checksum.name, totalBytes = size)
            onUpdate(plan, progress)
            var lastUpdate = 0L
            val transfer = MediaPackTransfer(
                onBytesCopied = { received ->
                    val now = System.nanoTime()
                    if (lastUpdate == 0L || now - lastUpdate >= 150_000_000L || received == size) {
                        onUpdate(plan, progress.copy(receivedBytes = received))
                        lastUpdate = now
                    }
                },
                onVerifying = { onUpdate(plan, progress.copy(receivedBytes = size, verifying = true)) },
            )
            val result = try {
                val receipt = transport.archive(version, pack.checksum.name, size, wifiOnly) { input ->
                    install(pack.checksum, input, size, transfer)
                }
                pack.copy(installedFiles = receipt.fileCount, problem = null)
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                if (error is CancellationException || error is MediaSpaceException) throw error
                val problem = mediaDownloadMessage(error)
                val failed = pack.copy(problem = problem)
                if (error !is IllegalArgumentException && (error !is MediaDownloadException || !error.fileUnavailable)) {
                    throw MediaDownloadException("${pack.checksum.name} · $problem")
                }
                failed
            }
            plan = plan.updated(index, result, available())
            onUpdate(plan, null)
        }
    }

    private fun MediaDownloadPlan.updated(index: Int, pack: RemoteMediaPack, free: Long): MediaDownloadPlan =
        copy(packs = packs.toMutableList().apply { set(index, pack) }, freeBytes = free)
}
