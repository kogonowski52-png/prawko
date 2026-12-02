package pl.prawko.app.data.media

import com.google.gson.Gson
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MediaPackStoreTest {
    @get:Rule val temporary = TemporaryFolder()
    private val version = "DEMO-store"

    @Test
    fun sharesAssetsBetweenPacksAndRevalidatesDigestsOnRestart() {
        val root = temporary.newFolder()
        val photo = "DEMO shared photo".toByteArray()
        val first = demoPack(version, 1, photo)
        val second = demoPack(version, 2, photo)
        val store = demoStore(root)
        install(store, first)
        install(store, second)
        assertEquals(listOf(File(first.path).name), File(root, "$version/media").list()!!.toList())
        val restarted = demoStore(root)
        assertNotNull(restarted.verifiedInstallation(version, first.sha, first.packId))
        assertNotNull(restarted.verifiedInstallation(version, second.sha, second.packId))
        assertNull(restarted.verifiedInstallation(version, first.sha, second.packId))
        assertNull(restarted.locate("DEMO-different", first.path))

        File(root, "$version/${first.path}").writeBytes(ByteArray(photo.size))
        assertNull(restarted.verifiedInstallation(version, first.sha, first.packId))
        assertNull(restarted.verifiedInstallation(version, second.sha, second.packId))
        install(restarted, second)
        assertNotNull(restarted.verifiedInstallation(version, first.sha, first.packId))
    }

    @Test
    fun rejectsWrongVersionIdAndBrokenZipWithoutPublishingReceipts() {
        val root = temporary.newFolder()
        val store = demoStore(root)
        val pack = demoPack(version, 1)
        val foreign = demoPack("DEMO-other", 1)
        assertThrows(IllegalArgumentException::class.java) {
            store.install(version, foreign.zip.inputStream(), foreign.sha, foreign.packId, foreign.zip.size.toLong())
        }
        assertThrows(IllegalArgumentException::class.java) {
            store.install(version, pack.zip.inputStream(), pack.sha, "pack-009", pack.zip.size.toLong())
        }
        val broken = "DEMO this is not a ZIP".toByteArray()
        assertThrows(IllegalArgumentException::class.java) {
            store.install(version, broken.inputStream(), digestOf(broken), pack.packId, broken.size.toLong())
        }
        assertNull(store.locate(version, pack.path))
        assertNull(store.verifiedInstallation(version, pack.sha, pack.packId))
        assertFalse(File(root, version).listFiles().orEmpty().any { it.name.startsWith(".pack-") })
    }

    @Test
    fun checksUncompressedSizeAgainstFreeSpaceBeforeExtracting() {
        val root = temporary.newFolder()
        val pack = demoPack(version, 1, ByteArray(20_000) { 33 })
        var spaceChecks = 0
        val store = demoStore(root) {
            if (spaceChecks++ == 0) MEDIA_DISK_RESERVE_BYTES + pack.zip.size else MEDIA_DISK_RESERVE_BYTES + 4
        }
        val error = assertThrows(MediaSpaceException::class.java) { install(store, pack) }
        assertEquals(MEDIA_DISK_RESERVE_BYTES + pack.asset.size, error.requiredBytes)
        assertNull(store.locate(version, pack.path))
        assertFalse(File(root, version).listFiles().orEmpty().any { it.name.startsWith(".pack-") })
    }

    @Test
    fun settingsCountsOnlyExpectedReceiptsWithTheirAssetsPresent() {
        val root = temporary.newFolder()
        val store = demoStore(root)
        val pack = demoPack(version, 1)
        install(store, pack)
        assertEquals(1, store.presentPacks(version, mapOf(pack.packId to pack.sha, "pack-002" to null)))
        assertEquals(0, store.presentPacks(version, mapOf(pack.packId to "a".repeat(64))))
        File(root, "$version/${pack.path}").delete()
        assertEquals(0, store.presentPacks(version, mapOf(pack.packId to null)))
    }

    @Test
    fun cancellationDuringCopyKeepsPreviousPackAndLeavesNoPublishedPartialAssets() {
        val root = temporary.newFolder()
        val first = demoPack(version, 1)
        val second = demoPack(version, 2)
        val store = demoStore(root)
        install(store, first)
        var checkpoints = 0
        assertThrows(CancellationException::class.java) {
            store.install(version, second.zip.inputStream(), second.sha, second.packId, second.zip.size.toLong()) {
                if (++checkpoints == 3) throw CancellationException()
            }
        }
        assertNotNull(store.verifiedInstallation(version, first.sha, first.packId))
        assertNull(store.verifiedInstallation(version, second.sha, second.packId))
        assertFalse(File(root, version).listFiles().orEmpty().any { it.name.startsWith(".pack-") })
        assertTrue(File(root, "$version/${first.path}").isFile)
    }

    private fun install(store: MediaPackStore, pack: DemoPack) =
        store.install(version, pack.zip.inputStream(), pack.sha, pack.packId, pack.zip.size.toLong())
}

internal data class DemoPack(
    val name: String,
    val packId: String,
    val path: String,
    val asset: ByteArray,
    val zip: ByteArray,
    val sha: String,
)

internal fun demoPack(version: String, number: Int, asset: ByteArray = "DEMO asset $number".toByteArray()): DemoPack {
    val id = "pack-${number.toString().padStart(3, '0')}"
    val path = "media/${digestOf(asset)}.jpg"
    val manifest = MediaPackManifest(1, version, id, listOf(MediaPackFile(path, asset.size.toLong())))
    val bytes = ByteArrayOutputStream()
    ZipOutputStream(bytes).use { zip ->
        for ((name, data) in mapOf("manifest.json" to Gson().toJson(manifest).toByteArray(), path to asset)) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(data)
            zip.closeEntry()
        }
    }
    val zip = bytes.toByteArray()
    return DemoPack("$version-$id.zip", id, path, asset, zip, digestOf(zip))
}

internal fun checksumDocument(packs: List<DemoPack>): MediaFolderDocument {
    val bytes = packs.joinToString("\n") { "${it.sha}  ${it.name}" }.toByteArray()
    return MediaFolderDocument(MEDIA_CHECKSUM_FILE, bytes.size.toLong(), bytes::inputStream)
}

internal fun demoFolder(
    packs: List<DemoPack>,
    replacement: Pair<String, ByteArray>? = null,
    onZipOpened: (String) -> Unit = {},
): MediaFolderContents = MediaFolderContents("DEMO folder", listOf(checksumDocument(packs)) + packs.map { pack ->
    val bytes = replacement?.second?.takeIf { replacement.first == pack.name } ?: pack.zip
    MediaFolderDocument(pack.name, bytes.size.toLong()) {
        onZipOpened(pack.name)
        bytes.inputStream()
    }
})

internal fun demoStore(root: File, available: () -> Long = { 8 * MEDIA_DISK_RESERVE_BYTES }): MediaPackStore =
    MediaPackStore(root, { Gson().fromJson(it, MediaPackManifest::class.java) }, availableSpace = available)

private fun digestOf(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
