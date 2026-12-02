package pl.prawko.app.data.media

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal const val MEDIA_CHECKSUM_FILE = "SHA256SUMS"
internal const val MAX_CHECKSUM_BYTES = 64 * 1024
private const val MAX_PACKS_PER_FOLDER = 128
private val ChecksumLine = Regex("([0-9a-fA-F]{64})[ \t]+([^ \t]+)")

internal data class MediaPackChecksum(val name: String, val packId: String, val sha256: String)

/** UTF-8, optional BOM, and one digest and a bare versioned ZIP name per nonblank line. */
internal fun parseMediaChecksums(input: InputStream, datasetVersion: String): List<MediaPackChecksum> {
    require(MediaVersionPattern.matches(datasetVersion)) { "Nieprawidłowa wersja aktywnego katalogu." }
    val packName = mediaPackNamePattern(datasetVersion)
    val names = mutableSetOf<String>()
    val digests = mutableSetOf<String>()
    val entries = mutableListOf<MediaPackChecksum>()
    val utf8 = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
    InputStreamReader(ChecksumInput(input), utf8).buffered().useLines { lines ->
        lines.forEachIndexed { index, line ->
            val text = if (index == 0) line.removePrefix("\uFEFF") else line
            if (text.isBlank()) return@forEachIndexed
            val number = index + 1
            require(entries.size < MAX_PACKS_PER_FOLDER) { "Folder może zawierać do 128 paczek." }
            val match = requireNotNull(ChecksumLine.matchEntire(text)) {
                "Wiersz $number w SHA256SUMS ma nieprawidłowy format."
            }
            val (digest, name) = match.destructured
            val packId = requireNotNull(packName.matchEntire(name)) {
                "Wiersz $number w SHA256SUMS nie wskazuje paczki aktywnego katalogu."
            }.groupValues[1]
            val normalized = digest.lowercase()
            require(names.add(name)) { "Paczka $name występuje w SHA256SUMS więcej niż raz." }
            require(digests.add(normalized)) { "Powtórzona suma SHA-256 w wierszu $number." }
            entries += MediaPackChecksum(name, packId, normalized)
        }
    }
    require(entries.isNotEmpty()) { "Plik SHA256SUMS nie zawiera paczek." }
    return entries.sortedBy(MediaPackChecksum::packId)
}

internal fun mediaPackNamePattern(datasetVersion: String) = Regex("${Regex.escape(datasetVersion)}-(pack-(?!000)[0-9]{3})\\.zip")

internal data class MediaFolderDocument(val name: String, val sizeBytes: Long?, val open: () -> InputStream) {
    val estimatedBytes: Long
        get() = sizeBytes?.takeIf { it in 1..MAX_MEDIA_PACK_BYTES } ?: MAX_MEDIA_PACK_BYTES
}

internal data class MediaFolderContents(val name: String, val files: List<MediaFolderDocument>)

internal enum class MediaPackProblem { MISSING, INVALID, FAILED }
internal data class MediaPackIssue(val kind: MediaPackProblem, val message: String)

internal data class PlannedMediaPack(
    val checksum: MediaPackChecksum,
    val archive: MediaFolderDocument?,
    val verifiedFiles: Int? = null,
    val issue: MediaPackIssue? = null,
)

internal data class MediaImportPlan(
    val datasetVersion: String,
    val folderName: String,
    val packs: List<PlannedMediaPack>,
    val zipCount: Int,
    val unexpectedZips: List<String>,
    val availableBytes: Long,
) {
    val installedCount: Int = packs.count { it.verifiedFiles != null }
    val verifiedFileCount: Int = packs.sumOf { it.verifiedFiles ?: 0 }
    val missingCount: Int = packs.count { it.issue?.kind == MediaPackProblem.MISSING }
    val invalidCount: Int = packs.count {
        it.issue?.kind == MediaPackProblem.INVALID || it.issue?.kind == MediaPackProblem.FAILED
    } + unexpectedZips.size
    val hasInstallFailures: Boolean = packs.any { it.issue?.kind == MediaPackProblem.FAILED }
    val complete: Boolean = installedCount == packs.size && invalidCount == 0
    val archiveBytes: Long = packs.sumOf { it.archive?.estimatedBytes ?: 0 }
    val hasUnknownSizes: Boolean = packs.any { it.archive != null && it.archive.sizeBytes == null }
    val requiredBytes: Long = estimateMediaSpace(
        packs.mapNotNull { pack -> pack.archive?.estimatedBytes?.takeIf { pack.verifiedFiles == null } },
    )
    val readyToInstall: Boolean = !complete && missingCount == 0 && invalidCount == 0 && availableBytes >= requiredBytes
}

internal fun estimateMediaSpace(archiveSizes: List<Long>): Long =
    if (archiveSizes.isEmpty()) 0 else archiveSizes.sum() + archiveSizes.max() + MEDIA_DISK_RESERVE_BYTES

internal suspend fun planMediaImport(
    datasetVersion: String,
    folder: MediaFolderContents,
    freeSpace: () -> Long,
    verified: suspend (MediaPackChecksum) -> MediaPackInstallation?,
): MediaImportPlan {
    val index = requireNotNull(folder.files.singleOrNull { it.name == MEDIA_CHECKSUM_FILE }) {
        "Umieść jeden plik SHA256SUMS w folderze z paczkami ZIP."
    }
    require(index.sizeBytes == null || index.sizeBytes <= MAX_CHECKSUM_BYTES) { "Plik SHA256SUMS przekracza 64 KiB." }
    val checksums = index.open().use { parseMediaChecksums(it, datasetVersion) }
    val zips = folder.files.filter { it.name.endsWith(".zip", ignoreCase = true) }.groupBy { it.name }
    val names = checksums.mapTo(hashSetOf()) { it.name }
    val entries = checksums.map { checksum ->
        currentCoroutineContext().ensureActive()
        val documents = zips[checksum.name].orEmpty()
        val archive = documents.singleOrNull()
        val installed = verified(checksum)
        val issue = when {
            documents.size > 1 -> MediaPackIssue(MediaPackProblem.INVALID, "Folder zawiera kilka plików o tej nazwie.")
            installed != null -> null
            archive == null -> MediaPackIssue(MediaPackProblem.MISSING, "Pliku brakuje w wybranym folderze.")
            archive.sizeBytes != null && archive.sizeBytes !in 1..MAX_MEDIA_PACK_BYTES ->
                MediaPackIssue(MediaPackProblem.INVALID, "Rozmiar paczki wykracza poza limit 128 MiB.")
            else -> null
        }
        PlannedMediaPack(checksum, archive, installed?.fileCount, issue)
    }
    return MediaImportPlan(
        datasetVersion = datasetVersion,
        folderName = folder.name,
        packs = entries,
        zipCount = zips.values.sumOf { it.size },
        unexpectedZips = zips.keys.filter { it !in names }.sorted(),
        availableBytes = freeSpace(),
    )
}

internal suspend fun installMediaBatch(
    initialPlan: MediaImportPlan,
    freeSpace: () -> Long,
    install: suspend (MediaPackChecksum, MediaFolderDocument) -> MediaPackInstallation,
    onUpdate: (MediaImportPlan, String?) -> Unit,
): MediaImportPlan {
    require(initialPlan.readyToInstall)
    var plan = initialPlan
    for (index in plan.packs.indices) {
        currentCoroutineContext().ensureActive()
        val pack = plan.packs[index]
        if (pack.verifiedFiles != null) continue
        val archive = requireNotNull(pack.archive)
        val available = freeSpace()
        val needed = estimateMediaSpace(listOf(archive.estimatedBytes))
        if (available < needed) throw MediaSpaceException(needed, available)
        onUpdate(plan.copy(availableBytes = available), pack.checksum.name)
        val result = try {
            pack.copy(verifiedFiles = install(pack.checksum, archive).fileCount)
        } catch (failure: Exception) {
            if (failure is CancellationException || failure is MediaSpaceException) throw failure
            pack.copy(issue = MediaPackIssue(MediaPackProblem.FAILED, mediaImportMessage(failure)))
        }
        val entries = plan.packs.toMutableList().apply { set(index, result) }
        plan = plan.copy(packs = entries, availableBytes = freeSpace())
        onUpdate(plan, null)
    }
    return plan
}

internal fun mediaImportMessage(error: Exception): String = when (error) {
    is SecurityException -> "Wybierz folder ponownie, aby przywrócić dostęp do plików."
    is ZipException -> "ZIP jest uszkodzony. Skopiuj paczkę ponownie."
    is CharacterCodingException -> "Zapisz SHA256SUMS w formacie UTF-8."
    is IllegalArgumentException -> error.message ?: "Dane paczki są nieprawidłowe."
    is IOException -> "Nie udało się odczytać lub zapisać danych. Sprawdź pliki i wolne miejsce."
    else -> "Nie udało się zweryfikować struktury paczki."
}

internal class ChecksumInput(input: InputStream) : FilterInputStream(input) {
    private var bytesRead = 0

    override fun available(): Int = minOf(super.available(), MAX_CHECKSUM_BYTES - bytesRead)

    override fun read(): Int = super.read().also { if (it >= 0) count(1) }

    override fun read(bytes: ByteArray, offset: Int, length: Int): Int =
        super.read(bytes, offset, length).also { if (it > 0) count(it) }

    private fun count(count: Int) {
        bytesRead += count
        require(bytesRead <= MAX_CHECKSUM_BYTES) { "Plik SHA256SUMS przekracza 64 KiB." }
    }
}
