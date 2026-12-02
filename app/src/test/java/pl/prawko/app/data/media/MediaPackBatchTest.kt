package pl.prawko.app.data.media

import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MediaPackBatchTest {
    @get:Rule val temporary = TemporaryFolder()
    private val version = "DEMO-B-MEDIA.2"

    @Test
    fun parsesUtf8WithBomCrLfAndOrdersThePackNumbers() {
        val first = "$version-pack-001.zip"
        val second = "$version-pack-005.zip"
        val text = "\uFEFF${"AB".repeat(32)}  $second\r\n\r\n${"1".repeat(64)}\t$first\r\n"
        assertEquals(
            listOf(
                MediaPackChecksum(first, "pack-001", "1".repeat(64)),
                MediaPackChecksum(second, "pack-005", "ab".repeat(32)),
            ),
            parseMediaChecksums(text.byteInputStream(), version),
        )
    }

    @Test
    fun rejectsMalformedLinesForeignVersionsTraversalAndDuplicateNamesOrDigests() {
        val name = "$version-pack-001.zip"
        val one = "a".repeat(64)
        val two = "b".repeat(64)
        val valid = "$one  $name"
        for (invalid in listOf(
            "",
            "XYZ  $name",
            "$one$name",
            "$one  $name  ",
            "$one  ../$name",
            "$one  zips/$name",
            "$one  /$name",
            "$one  C:\\$name",
            "$one  DEMO-other-pack-001.zip",
            "$one  ${version.replace('.', '_')}-pack-001.zip",
            "$one  $version-pack-000.zip",
            "$valid\n$two  $name",
            "$valid\n${one.uppercase()}  $version-pack-002.zip",
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                parseMediaChecksums(invalid.byteInputStream(), version)
            }
        }
    }

    @Test
    fun capsTheIndexSizeAndNumberOfPacks() {
        val tooMany = (1..129).joinToString("\n") { number ->
            "${number.toString(16).padStart(64, '0')}  $version-pack-${number.toString().padStart(3, '0')}.zip"
        }
        assertThrows(IllegalArgumentException::class.java) { parseMediaChecksums(tooMany.byteInputStream(), version) }
        assertThrows(IllegalArgumentException::class.java) {
            parseMediaChecksums(ByteArrayInputStream(ByteArray(64 * 1024 + 1) { ' '.code.toByte() }), version)
        }
    }

    @Test
    fun previewsMissingUnknownAndOversizedArchivesWithoutOpeningThem() = runBlocking {
        val first = demoPack(version, 1)
        val second = demoPack(version, 2)
        val third = demoPack(version, 3)
        val plan = planMediaImport(
            version,
            MediaFolderContents(
                "DEMO folder",
                listOf(
                    checksumDocument(listOf(first, second, third)),
                    MediaFolderDocument(first.name, null) { error("Scan should not read a pending ZIP") },
                    MediaFolderDocument(third.name, MAX_MEDIA_PACK_BYTES + 1) { error("Invalid ZIP") },
                    MediaFolderDocument("other.zip", 12L) { error("Unexpected ZIP") },
                ),
            ),
            { 32 * MEDIA_DISK_RESERVE_BYTES },
        ) { null }
        assertEquals(3, plan.zipCount)
        assertEquals(1, plan.missingCount)
        assertEquals(2, plan.invalidCount)
        assertTrue(plan.hasUnknownSizes)
        assertFalse(plan.readyToInstall)
    }

    @Test
    fun resumesSixtyPacksAfterThreeCommitsAndCleansInterruptedWork() = runBlocking {
        val root = temporary.newFolder()
        val packs = (1..60).map { demoPack(version, it) }
        val opened = mutableListOf<String>()
        val folder = demoFolder(packs, onZipOpened = { opened += it })
        val firstInstance = demoStore(root)
        val initial = scan(firstInstance, folder)
        assertEquals(0, initial.installedCount)
        val interrupted = runCatching {
            runBatch(initial, firstInstance) { plan, current ->
                if (current == null && plan.installedCount == 3) throw CancellationException("Simulated process exit")
            }
        }.exceptionOrNull()
        assertTrue(interrupted is CancellationException)
        assertEquals(packs.take(3).map { it.name }, opened)

        val abandoned = File(root, "$version/.pack-interrupted/archive.zip")
        val orphan = File(root, "$version/${packs[3].path}")
        abandoned.parentFile!!.mkdirs()
        abandoned.writeBytes(packs[3].zip)
        orphan.writeBytes(packs[3].asset)
        val restarted = demoStore(root)
        restarted.recoverInterruptedInstallations(version)
        assertFalse(abandoned.exists())
        assertFalse(orphan.exists())
        val resumed = scan(restarted, folder)
        assertEquals(3, resumed.installedCount)
        val complete = runBatch(resumed, restarted)
        assertTrue(complete.complete)
        assertEquals(60, complete.installedCount)
        assertEquals(60, complete.verifiedFileCount)
        assertEquals(packs.map { it.name }, opened)
    }

    @Test
    fun continuesPastCorruptArchiveAndOnlyRetriesThatPack() = runBlocking {
        val root = temporary.newFolder()
        val packs = (1..3).map { demoPack(version, it) }
        val store = demoStore(root)
        val damaged = packs[1].zip.copyOf().apply { set(lastIndex, (last().toInt() xor 1).toByte()) }
        val brokenFolder = demoFolder(packs, replacement = packs[1].name to damaged)
        val firstRun = runBatch(scan(store, brokenFolder), store)
        assertEquals(2, firstRun.installedCount)
        assertEquals(MediaPackProblem.FAILED, firstRun.packs[1].issue?.kind)
        assertTrue(firstRun.packs[1].issue?.message.orEmpty().contains("SHA-256"))
        assertFalse(firstRun.complete)

        val retried = mutableListOf<String>()
        val repaired = demoFolder(packs, onZipOpened = { retried += it })
        val plan = scan(demoStore(root), repaired)
        assertNotNull(plan.packs[0].verifiedFiles)
        assertTrue(runBatch(plan, store).complete)
        assertEquals(listOf(packs[1].name), retried)
    }

    @Test
    fun preflightAndRuntimeReserveStorageForTheCurrentZip() = runBlocking {
        val store = demoStore(temporary.newFolder())
        val pack = demoPack(version, 1)
        val folder = demoFolder(listOf(pack))
        val required = 2L * pack.zip.size + MEDIA_DISK_RESERVE_BYTES
        val blocked = planMediaImport(version, folder, { required - 1 }) { null }
        assertEquals(required, blocked.requiredBytes)
        assertFalse(blocked.readyToInstall)
        val failure = runCatching {
            installMediaBatch(scan(store, folder), { required - 1 }, { _, _ -> error("Must check free space first") }) { _, _ -> }
        }.exceptionOrNull()
        assertTrue(failure is MediaSpaceException)
    }

    private suspend fun scan(store: MediaPackStore, folder: MediaFolderContents): MediaImportPlan =
        planMediaImport(version, folder, store::availableBytes) {
            store.verifiedInstallation(version, it.sha256, it.packId)
        }

    private suspend fun runBatch(
        plan: MediaImportPlan,
        store: MediaPackStore,
        onUpdate: (MediaImportPlan, String?) -> Unit = { _, _ -> },
    ): MediaImportPlan = installMediaBatch(plan, store::availableBytes, { checksum, document ->
        document.open().use { store.install(version, it, checksum.sha256, checksum.packId, document.sizeBytes) }
    }, onUpdate)
}
