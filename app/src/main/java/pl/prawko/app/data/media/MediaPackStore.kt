package pl.prawko.app.data.media

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException
import okio.FileSystem
import okio.Path.Companion.toOkioPath

internal val MediaVersionPattern = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,79}")
internal val MediaPathPattern = Regex("media/([0-9a-f]{64})\\.(jpg|mp4)")
internal val MediaPackDigestPattern = Regex("[0-9a-f]{64}")
internal const val MAX_MEDIA_PACK_BYTES = 128L * 1024 * 1024
internal const val MEDIA_DISK_RESERVE_BYTES = 256L * 1024 * 1024
internal const val MAX_MEDIA_BYTES = 64L * 1024 * 1024
private const val MAX_MANIFEST_BYTES = 64L * 1024
private const val MAX_FILE_COUNT = 128
private const val MANIFEST_ENTRY = "manifest.json"
private const val WORK_PREFIX = ".pack-"

data class MediaPackInstallation(val packId: String, val fileCount: Int)

internal data class MediaPackManifest(
    val schemaVersion: Int,
    val datasetVersion: String,
    val packId: String,
    val files: List<MediaPackFile>,
)

internal data class MediaPackFile(val path: String, val sizeBytes: Long)

internal class MediaPackTransfer(val onBytesCopied: (Long) -> Unit, val onVerifying: () -> Unit)

internal class MediaSpaceException(val requiredBytes: Long, val availableBytes: Long) :
    IOException("Za mało wolnego miejsca na multimedia.")

/** Callers serialize writes and verification. Lookups see assets only after their receipt is committed. */
internal class MediaPackStore(
    private val root: File,
    private val parseManifest: (String) -> MediaPackManifest,
    private val downloadCache: File? = null,
    private val availableSpace: () -> Long,
) {
    private val pathIndex = linkedMapOf<String, Map<String, Long>>()

    fun availableBytes(): Long = availableSpace().coerceAtLeast(0)

    /** A lightweight status for Settings. Before resuming a transfer we also verify every digest. */
    fun presentPacks(datasetVersion: String, expected: Map<String, String?>): Int {
        require(MediaVersionPattern.matches(datasetVersion))
        val folder = File(root, datasetVersion)
        return receipts(folder).listFiles().orEmpty().mapNotNull { receipt ->
            val pack = readReceipt(datasetVersion, receipt) ?: return@mapNotNull null
            if (pack.packId !in expected || expected[pack.packId]?.let { it != receipt.name } == true) return@mapNotNull null
            pack.packId.takeIf {
                pack.files.all { asset -> File(folder, asset.path).let { it.isFile && it.length() == asset.sizeBytes } }
            }
        }.toSet().size
    }

    fun locate(datasetVersion: String, path: String): File? {
        if (!MediaVersionPattern.matches(datasetVersion) || !MediaPathPattern.matches(path)) return null
        val size = indexedAssets(datasetVersion)[path] ?: return null
        return File(File(root, datasetVersion), path).takeIf { it.isFile && it.length() == size }
    }

    fun availablePaths(datasetVersion: String): Set<String> {
        require(MediaVersionPattern.matches(datasetVersion))
        val installed = indexedAssets(datasetVersion)
        return File(File(root, datasetVersion), "media").list().orEmpty()
            .mapNotNullTo(hashSetOf()) { name -> "media/$name".takeIf(installed::containsKey) }
    }

    private fun indexedAssets(datasetVersion: String): Map<String, Long> = synchronized(pathIndex) {
        pathIndex.getOrPut(datasetVersion) { referencedAssets(datasetVersion) }
    }

    fun recoverInterruptedInstallations(datasetVersion: String) {
        require(MediaVersionPattern.matches(datasetVersion))
        downloadCache?.let { cache ->
            if (!File(cache, datasetVersion).deleteRecursively()) {
                throw IOException("Nie udało się usunąć niedokończonego pobrania.")
            }
        }
        val versionFolder = File(root, datasetVersion)
        val interrupted = versionFolder.listFiles().orEmpty().filter { it.name.startsWith(WORK_PREFIX) }
        if (interrupted.isEmpty()) return
        removeUnreferencedAssets(datasetVersion)
        for (work in interrupted) {
            if (!work.deleteRecursively()) throw IOException("Nie udało się usunąć niedokończonej kopii roboczej.")
        }
        invalidateIndex(datasetVersion)
    }

    fun verifiedInstallation(
        datasetVersion: String,
        zipSha256: String,
        packId: String,
        checkpoint: () -> Unit = {},
    ): MediaPackInstallation? {
        if (!MediaVersionPattern.matches(datasetVersion) || !MediaPackDigestPattern.matches(zipSha256)) return null
        val folder = File(root, datasetVersion)
        val manifest = readReceipt(datasetVersion, File(receipts(folder), zipSha256)) ?: return null
        if (manifest.packId != packId || !manifest.files.all { assetIsVerified(folder, it, checkpoint) }) return null
        return MediaPackInstallation(manifest.packId, manifest.files.size)
    }

    fun install(
        datasetVersion: String,
        archive: InputStream,
        expectedZipSha256: String,
        expectedPackId: String? = null,
        archiveBytes: Long? = null,
        transfer: MediaPackTransfer? = null,
        checkpoint: () -> Unit = {},
    ): MediaPackInstallation {
        require(MediaVersionPattern.matches(datasetVersion)) { "Nieprawidłowa wersja katalogu." }
        require(MediaPackDigestPattern.matches(expectedZipSha256)) { "Nieprawidłowy SHA-256 archiwum." }
        require(archiveBytes == null || archiveBytes in 1..MAX_MEDIA_PACK_BYTES) {
            "Rozmiar paczki wykracza poza limit 128 MiB."
        }
        recoverInterruptedInstallations(datasetVersion)
        requireSpace((archiveBytes ?: MAX_MEDIA_PACK_BYTES) + MEDIA_DISK_RESERVE_BYTES)
        val versionFolder = File(root, datasetVersion)
        val receiptFolder = receipts(versionFolder)
        ensureDirectory(receiptFolder)
        ensureDirectory(File(versionFolder, "media"))
        val work = File(versionFolder, WORK_PREFIX + UUID.randomUUID())
        ensureDirectory(File(work, "media"))
        val archiveFolder = if (transfer == null) work else File(requireNotNull(downloadCache), datasetVersion)
        var publishing = false
        var committed = false
        try {
            checkpoint()
            ensureDirectory(archiveFolder)
            val checkedZip = File(archiveFolder, "archive.zip")
            val copied = checkedZip.outputStream().buffered().use { output ->
                copyAndHash(archive, output, archiveBytes ?: MAX_MEDIA_PACK_BYTES, checkpoint, transfer?.onBytesCopied)
            }
            require(archiveBytes == null || copied.size == archiveBytes) {
                "Odebrano niepełny ZIP lub jego rozmiar się zmienił."
            }
            require(copied.hash == expectedZipSha256) { "Suma SHA-256 archiwum się nie zgadza." }
            transfer?.onVerifying?.invoke()
            val manifest = unpack(checkedZip, work, versionFolder, datasetVersion, expectedPackId, checkpoint)
            val receipt = File(work, "receipt")
            receipt.outputStream().bufferedWriter(Charsets.UTF_8).use {
                it.appendLine(expectedZipSha256).append(manifest.text)
            }
            checkpoint()

            // Publishing the receipt makes all of this pack's assets visible at once.
            publishing = true
            for (file in manifest.newFiles) {
                publishAtomically(File(work, file.path), File(versionFolder, file.path),
                    "Nie udało się zapisać pliku multimedialnego.")
            }
            publishAtomically(receipt, File(receiptFolder, expectedZipSha256),
                "Nie udało się zatwierdzić zapisanej paczki.")
            committed = true
            invalidateIndex(datasetVersion)
            return MediaPackInstallation(manifest.pack.packId, manifest.pack.files.size)
        } finally {
            if (transfer != null) archiveFolder.deleteRecursively()
            // A killed process leaves the work directory as a recovery marker, even after moving some assets.
            if (publishing && !committed) {
                recoverInterruptedInstallations(datasetVersion)
            } else {
                work.deleteRecursively()
            }
        }
    }

    private fun unpack(
        zip: File,
        work: File,
        versionFolder: File,
        datasetVersion: String,
        expectedPackId: String?,
        checkpoint: () -> Unit,
    ): UnpackedMediaPack = ZipInputStream(zip.inputStream().buffered()).use { input ->
        require(input.nextEntry?.name == MANIFEST_ENTRY) { "Brakuje pierwszego wpisu manifest.json." }
        val text = input.readAtMost(MAX_MANIFEST_BYTES, checkpoint)
        val manifest = parseManifest(text)
        validateManifest(manifest, datasetVersion)
        require(expectedPackId == null || manifest.packId == expectedPackId) {
            "Identyfikator w manifeście różni się od nazwy paczki."
        }
        val toWrite = manifest.files.filterNot { assetIsVerified(versionFolder, it, checkpoint) }
        requireSpace(toWrite.sumOf { it.sizeBytes } + MEDIA_DISK_RESERVE_BYTES)
        val newPaths = toWrite.mapTo(hashSetOf()) { it.path }
        val expected = manifest.files.associateByTo(linkedMapOf()) { it.path }
        var mediaDirectorySeen = false
        while (true) {
            checkpoint()
            val entry = input.nextEntry ?: break
            if (entry.name == "media/" && entry.isDirectory && !mediaDirectorySeen) {
                mediaDirectorySeen = true
                require(input.read() == -1) { "Wpis katalogu mediów zawiera dane." }
                continue
            }
            val file = requireNotNull(expected.remove(entry.name)) { "Paczka zawiera nadmiarowy lub powielony plik." }
            val expectedHash = requireNotNull(MediaPathPattern.matchEntire(file.path)).groupValues[1]
            val copied = if (file.path in newPaths) {
                File(work, file.path).outputStream().buffered().use { output ->
                    copyAndHash(input, output, file.sizeBytes, checkpoint)
                }
            } else {
                // Content-addressed files are shared within the catalog. Verify the archive entry as usual.
                copyAndHash(input, null, file.sizeBytes, checkpoint)
            }
            require(copied.size == file.sizeBytes && copied.hash == expectedHash) {
                "Plik w paczce ma inny skrót lub rozmiar niż w manifeście."
            }
        }
        require(expected.isEmpty()) { "W paczce brakuje zadeklarowanych plików." }
        UnpackedMediaPack(text, manifest, toWrite)
    }

    private fun readReceipt(datasetVersion: String, file: File): MediaPackManifest? {
        if (!MediaPackDigestPattern.matches(file.name) || !file.isFile) return null
        return try {
            val contents = file.inputStream().buffered().use { it.readAtMost(MAX_MANIFEST_BYTES + 65) }
            require(contents.substringBefore('\n') == file.name)
            parseManifest(contents.substringAfter('\n')).also { validateManifest(it, datasetVersion) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private fun referencedAssets(datasetVersion: String): Map<String, Long> =
        receipts(File(root, datasetVersion)).listFiles().orEmpty()
            .flatMap { readReceipt(datasetVersion, it)?.files.orEmpty() }.associate { it.path to it.sizeBytes }

    private fun removeUnreferencedAssets(datasetVersion: String) {
        val referenced = referencedAssets(datasetVersion)
        for (file in File(File(root, datasetVersion), "media").listFiles().orEmpty()) {
            val path = "media/${file.name}"
            if (MediaPathPattern.matches(path) && path !in referenced && !file.delete()) {
                throw IOException("Nie udało się usunąć pliku z niedokończonej paczki.")
            }
        }
    }

    private fun invalidateIndex(datasetVersion: String) = synchronized(pathIndex) { pathIndex.remove(datasetVersion) }

    private fun requireSpace(bytes: Long) {
        val available = availableBytes()
        if (available < bytes) throw MediaSpaceException(bytes, available)
    }

    private fun receipts(versionFolder: File) = File(versionFolder, "verified-packs")
}

internal fun locateLegacyMedia(root: File, datasetVersion: String, path: String): File? =
    File(root, datasetVersion).listFiles().orEmpty().asSequence()
        .filter { pack -> MediaPackDigestPattern.matches(pack.name) && pack.isDirectory }
        .map { pack -> File(pack, path) }
        .firstOrNull { it.isFile && it.length() in 1..MAX_MEDIA_BYTES }

private data class UnpackedMediaPack(val text: String, val pack: MediaPackManifest, val newFiles: List<MediaPackFile>)

private fun validateManifest(manifest: MediaPackManifest, datasetVersion: String) {
    require(manifest.schemaVersion == 1) { "Nieobsługiwana wersja manifestu mediów." }
    require(manifest.datasetVersion == datasetVersion) { "Paczka używa innej wersji katalogu." }
    require(MediaVersionPattern.matches(manifest.packId)) { "Nieprawidłowy identyfikator paczki." }
    require(manifest.files.size in 1..MAX_FILE_COUNT) { "Nieprawidłowa liczba plików w paczce." }
    require(manifest.files.map { it.path }.distinct().size == manifest.files.size) {
        "Manifest zawiera powielone ścieżki."
    }
    require(manifest.files.all { MediaPathPattern.matches(it.path) && it.sizeBytes in 1..MAX_MEDIA_BYTES }) {
        "Nieprawidłowa nazwa lub rozmiar pliku w manifeście."
    }
    require(manifest.files.sumOf { it.sizeBytes } <= MAX_MEDIA_PACK_BYTES) {
        "Paczka rozpakowuje się do rozmiaru powyżej 128 MiB."
    }
}

private fun assetIsVerified(root: File, asset: MediaPackFile, checkpoint: () -> Unit): Boolean {
    checkpoint()
    val file = File(root, asset.path)
    if (!file.isFile || file.length() != asset.sizeBytes) return false
    return try {
        file.inputStream().buffered().use { source ->
            val digest = copyAndHash(source, null, asset.sizeBytes, checkpoint).hash
            digest == MediaPathPattern.matchEntire(asset.path)?.groupValues?.get(1)
        }
    } catch (_: IOException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }
}

private fun InputStream.readAtMost(limit: Long, checkpoint: () -> Unit = {}): String {
    val output = ByteArrayOutputStream()
    copyAndHash(this, output, limit, checkpoint)
    return output.toString(Charsets.UTF_8.name())
}

// The source and target are on the same filesystem. Unlike File.renameTo,
// Okio's NIO-backed JVM implementation also replaces existing files on Windows.
private fun publishAtomically(source: File, target: File, message: String) {
    try {
        FileSystem.SYSTEM.atomicMove(source.toOkioPath(), target.toOkioPath())
    } catch (failure: IOException) {
        throw IOException(message, failure)
    }
}

private fun ensureDirectory(file: File) {
    if (!file.isDirectory && !file.mkdirs() && !file.isDirectory) throw IOException("Nie można utworzyć folderu multimediów.")
}

internal data class CopyReceipt(val size: Long, val hash: String)

internal fun copyAndHash(
    source: InputStream,
    target: OutputStream?,
    limit: Long,
    checkpoint: () -> Unit,
    onBytesCopied: ((Long) -> Unit)? = null,
): CopyReceipt {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var size = 0L
    while (true) {
        checkpoint()
        val count = source.read(buffer)
        if (count < 0) break
        size += count
        require(size <= limit) { "Dane przekraczają dozwolony rozmiar paczki." }
        digest.update(buffer, 0, count)
        target?.write(buffer, 0, count)
        onBytesCopied?.invoke(size)
    }
    return CopyReceipt(size, digest.hexDigest())
}

internal fun MessageDigest.hexDigest(): String = digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
