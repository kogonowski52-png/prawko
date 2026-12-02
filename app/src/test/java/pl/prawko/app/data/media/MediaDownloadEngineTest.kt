package pl.prawko.app.data.media

import com.google.gson.Gson
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MediaDownloadEngineTest {
    @get:Rule val temporary = TemporaryFolder()
    private val version = "DEMO-https-packs"

    @Test
    fun downloadsOneZipAtATimeAndResumesFromThreeVerifiedPacks() = runBlocking {
        val packs = (1..60).map { demoPack(version, it) }
        val library = mediaLibrary()
        val requests = mutableListOf<String>()
        val sizes = packs.associate { it.name to it.zip.size.toLong() }
        val firstEngine = engine(packs, library, requests) { pack ->
            if (pack.packId != "pack-004") MediaResponse(bytes = pack.zip) else {
                MediaResponse(bytes = pack.zip, body = { object : InputStream() {
                    override fun read(): Int = throw CancellationException("DEMO transfer paused")
                } })
            }
        }
        val index = firstEngine.fetchIndex(true)
        val checksums = authenticatedMediaIndex(index, version, mediaIndexSha256(index))
        val initial = firstEngine.measure(firstEngine.inspect(checksums, emptyMap()), true) {}
        assertEquals(sizes.values.sum(), initial.totalBytes)
        var savedCount = 0
        try {
            firstEngine.install(initial, true) { plan, _ -> savedCount = plan.installedCount }
            error("Interruption was not propagated")
        } catch (_: CancellationException) {
            assertEquals(3, savedCount)
        }
        assertEquals(packs.take(4).map(DemoPack::name), requests)
        assertFalse(File(library.cache, version).exists())

        val orphan = File(library.cache, "$version/archive.zip")
        orphan.parentFile!!.mkdirs()
        orphan.writeBytes(byteArrayOf(1, 2, 3))
        requests.clear()
        val restarted = engine(packs, library, requests)
        val resume = restarted.inspect(checksums, sizes)
        assertEquals(3, resume.installedCount)
        assertFalse(orphan.exists())
        var complete = resume
        var verifiedStages = 0
        restarted.install(resume, true) { plan, active ->
            complete = plan
            if (active?.verifying == true) {
                assertEquals(active.totalBytes, active.receivedBytes)
                assertTrue(orphan.isFile)
                verifiedStages++
            }
        }
        assertTrue(complete.complete)
        assertEquals(57, verifiedStages)
        assertEquals(packs.drop(3).map(DemoPack::name), requests)
        assertEquals(60, complete.fileCount)
        assertFalse(orphan.exists())
        assertTrue(File(library.root, "$version/${packs.last().path}").isFile)
    }

    @Test
    fun continuesPastCorruptShortAndMissingPacksAndRetriesThem() = runBlocking {
        val packs = (1..4).map { demoPack(version, it) }
        val library = mediaLibrary()
        val requests = mutableListOf<String>()
        val broken = engine(packs, library, requests) { pack ->
            when (pack.packId) {
                "pack-001" -> MediaResponse(bytes = pack.zip.copyOf().apply { this[lastIndex] = (this[lastIndex] + 1).toByte() })
                "pack-002" -> MediaResponse(bytes = pack.zip, body = { pack.zip.copyOf(pack.zip.size - 1).inputStream() })
                "pack-003" -> MediaResponse(404)
                else -> MediaResponse(bytes = pack.zip)
            }
        }
        val index = broken.fetchIndex(true)
        val checksums = authenticatedMediaIndex(index, version, mediaIndexSha256(index))
        val sizes = packs.associate { it.name to it.zip.size.toLong() }
        var progress = broken.inspect(checksums, sizes)
        broken.install(progress, true) { plan, _ -> progress = plan }
        assertEquals(1, progress.installedCount)
        assertTrue(progress.packs[0].problem.orEmpty().contains("SHA-256"))
        assertTrue(progress.packs[1].problem.orEmpty().contains("niepełny ZIP"))
        assertTrue(progress.packs[2].problem.orEmpty().contains("404"))
        assertNull(progress.packs[3].problem)
        assertFalse(File(library.cache, version).exists())

        requests.clear()
        val fixed = engine(packs, library, requests)
        fixed.install(fixed.inspect(checksums, sizes), true) { plan, _ -> progress = plan }
        assertTrue(progress.complete)
        assertEquals(packs.take(3).map(DemoPack::name), requests)
    }

    @Test
    fun blocksGetWhenNextPackDoesNotFitAndKeepsPreviouslyInstalledMedia() = runBlocking {
        val packs = listOf(demoPack(version, 1), demoPack(version, 2))
        var space = MEDIA_DISK_RESERVE_BYTES + 10_000
        val library = mediaLibrary { space }
        val requests = mutableListOf<String>()
        val engine = engine(packs, library, requests)
        val checksums = parseMediaChecksums(engine.fetchIndex(true).inputStream(), version)
        val plan = engine.measure(engine.inspect(checksums, emptyMap()), true) {}
        val shortage = assertThrows(MediaSpaceException::class.java) {
            runBlocking {
                engine.install(plan, true) { state, _ -> if (state.installedCount == 1) space = MEDIA_DISK_RESERVE_BYTES }
            }
        }
        assertEquals(listOf(packs.first().name), requests)
        assertEquals(space, shortage.availableBytes)
        assertNotNull(library.store().locate(version, packs.first().path))
        assertNull(library.store().locate(version, packs.last().path))
    }

    @Test
    fun serverThrottleStopsTheBatchWithoutLosingTheFirstPack() = runBlocking {
        val packs = (1..3).map { demoPack(version, it) }
        val library = mediaLibrary()
        val requests = mutableListOf<String>()
        val engine = engine(packs, library, requests) { pack ->
            if (pack == packs[1]) MediaResponse(429, headers = mapOf("Retry-After" to "60")) else MediaResponse(bytes = pack.zip)
        }
        val checksums = parseMediaChecksums(engine.fetchIndex(true).inputStream(), version)
        val plan = engine.measure(engine.inspect(checksums, emptyMap()), true) {}
        val failure = assertThrows(MediaDownloadException::class.java) { runBlocking { engine.install(plan, true) { _, _ -> } } }
        assertTrue(failure.message.orEmpty().contains("HTTP 429"))
        assertEquals(packs.take(2).map(DemoPack::name), requests)
        assertEquals(1, engine.inspect(checksums, emptyMap()).installedCount)
        assertFalse(File(library.cache, version).exists())
    }

    private fun mediaLibrary(available: () -> Long = { 16 * MEDIA_DISK_RESERVE_BYTES }): TestLibrary =
        TestLibrary(temporary.newFolder(), temporary.newFolder(), available)

    private fun engine(
        packs: List<DemoPack>,
        library: TestLibrary,
        zipRequests: MutableList<String>,
        get: (DemoPack) -> MediaResponse = { MediaResponse(bytes = it.zip) },
    ): MediaDownloadEngine {
        val index = checksumDocument(packs).open().use { it.readBytes() }
        val transport = MediaHttpsTransport { url, _ ->
            SyntheticMediaConnection(url) { method ->
                val name = url.path.substringAfterLast('/')
                if (name == MEDIA_CHECKSUM_FILE) MediaResponse(bytes = index) else {
                    val pack = packs.single { it.name == name }
                    if (method == "HEAD") MediaResponse(bytes = pack.zip) else {
                        zipRequests += name
                        get(pack)
                    }
                }
            }
        }
        val store = library.store()
        return MediaDownloadEngine(
            version, transport,
            recover = { store.recoverInterruptedInstallations(version) },
            verified = { store.verifiedInstallation(version, it.sha256, it.packId) },
            available = library.available,
            install = { checksum, input, size, transfer ->
                val job = currentCoroutineContext()
                store.install(version, input, checksum.sha256, checksum.packId, size, transfer) { job.ensureActive() }
            },
        )
    }

    private class TestLibrary(val root: File, val cache: File, val available: () -> Long) {
        fun store() = MediaPackStore(root, { Gson().fromJson(it, MediaPackManifest::class.java) }, cache, available)
    }
}
