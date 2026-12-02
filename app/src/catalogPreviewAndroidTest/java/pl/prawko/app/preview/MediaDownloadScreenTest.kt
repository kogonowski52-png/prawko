package pl.prawko.app.preview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import pl.prawko.app.data.media.LocalMediaRepository
import pl.prawko.app.data.media.MediaDownloader
import pl.prawko.app.data.media.MediaHttpsTransport
import pl.prawko.app.data.media.MediaNetwork
import pl.prawko.app.data.media.mediaIndexSha256
import pl.prawko.app.domain.QuestionMediaReference
import pl.prawko.app.domain.QuestionMediaRole
import pl.prawko.app.domain.QuestionMediaType
import pl.prawko.app.ui.settings.MediaDownloadScreen
import pl.prawko.app.ui.theme.PrawkoTheme

class MediaDownloadScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun requiresWifiAndAnExplicitTapThenResumesWithoutDownloadingTheSavedPack() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val version = "DEMO-https-${UUID.randomUUID()}"
        val photo = makePack(version, "pack-001", "jpg", jpeg(), QuestionMediaType.IMAGE)
        val clip = InstrumentationRegistry.getInstrumentation().context.assets.open("demo-clip.mp4").use(InputStream::readBytes)
        val video = makePack(version, "pack-002", "mp4", clip, QuestionMediaType.VIDEO)
        val index = listOf(photo, video).joinToString("\n") { "${mediaIndexSha256(it.zip)}  ${it.name}" }.toByteArray()
        val digest = mediaIndexSha256(index)
        val network = MutableStateFlow(MediaNetwork.OTHER)
        val receivedZips = CopyOnWriteArrayList<String>()
        val transport = MediaHttpsTransport { url, wifiOnly ->
            assertTrue(wifiOnly)
            val name = url.path.substringAfterLast('/')
            val bytes = when (name) {
                photo.name -> photo.zip
                video.name -> video.zip
                else -> index
            }
            DemoDownloadConnection(url, bytes) {
                if (name == "SHA256SUMS") false else {
                    receivedZips.add(name)
                    name == video.name && receivedZips.count { it == video.name } == 1
                }
            }
        }
        val media = LocalMediaRepository(context)
        val downloader = MediaDownloader(context, version, digest, transport, network, media)
        try {
            runBlocking { downloader.setWifiOnly(true) }
            compose.setContent { PrawkoTheme { MediaDownloadScreen(downloader) {} } }
            waitFor(hasText("Połącz telefon z Wi-Fi"))
            assertTrue(receivedZips.isEmpty())
            network.value = MediaNetwork.WIFI
            scrollTo(hasText("Pobierz paczki") and isEnabled())
            assertTrue(receivedZips.isEmpty())
            tapWhenEnabled("Pobierz paczki")
            compose.onNode(hasScrollAction()).performScrollToIndex(0)
            waitFor(hasText("1/2 paczek"))
            compose.waitUntil(60_000) { receivedZips.size == 2 }
            tapWhenEnabled("Pauza")
            scrollTo(hasText("Pobieranie wstrzymane", substring = true))

            network.value = MediaNetwork.OTHER
            scrollTo(hasText("Wznów pobieranie") and isNotEnabled())
            assertEquals(listOf(photo.name, video.name), receivedZips.toList())
            network.value = MediaNetwork.WIFI
            tapWhenEnabled("Wznów pobieranie")
            compose.onNode(hasScrollAction()).performScrollToIndex(0)
            waitFor(hasText("Multimedia offline — gotowe"))
            compose.onNodeWithText("Multimedia offline — gotowe").assertIsDisplayed()
            compose.onNodeWithText("SHA256SUMS", substring = true).assertDoesNotExist()
            compose.onNodeWithText(version, substring = true).assertDoesNotExist()
            assertEquals(listOf(photo.name, video.name, video.name), receivedZips.toList())

            network.value = MediaNetwork.OFFLINE
            val reopened = LocalMediaRepository(context)
            val offline = MediaDownloader(context, version, digest, transport, network, reopened)
            runBlocking {
                assertEquals(2, offline.restore { _, _ -> }.plan?.installedCount)
                val status = offline.offlineStatus()
                assertEquals(2, status.installed)
                assertEquals(2, status.total)
                for (pack in listOf(photo, video)) {
                    assertTrue(requireNotNull(reopened.resolve(version, pack.reference)).uri.contains("/no_backup/catalog-media/"))
                }
            }
            assertFalse(File(context.cacheDir, "catalog-media-download/$version").exists())
        } finally {
            File(context.noBackupFilesDir, "catalog-media/$version").deleteRecursively()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    fun localIndexAuthenticatesTheServerResponseAcrossNewRepositoryInstances() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val version = "DEMO-trust-${UUID.randomUUID()}"
        val pack = makePack(version, "pack-001", "jpg", jpeg(), QuestionMediaType.IMAGE)
        val local = "${mediaIndexSha256(pack.zip)}  ${pack.name}\n".toByteArray()
        var servedIndex = local + byteArrayOf('\n'.code.toByte())
        val transport = MediaHttpsTransport { url, _ ->
            DemoDownloadConnection(url, if (url.path.endsWith("SHA256SUMS")) servedIndex else pack.zip) { false }
        }
        val network = MutableStateFlow(MediaNetwork.WIFI)
        fun downloader() = MediaDownloader(context, version, null, transport, network, LocalMediaRepository(context))

        DemoCatalogDocuments(context.contentResolver).use { documents ->
            val chosen = documents.create { write(local) }
            runBlocking { downloader().trustLocalIndex(chosen) }
            val mismatch = assertThrows(IllegalArgumentException::class.java) {
                runBlocking { downloader().prepare(true) {} }
            }
            assertTrue(mismatch.message.orEmpty().contains("różni się od zaufanego spisu"))
            servedIndex = local
            runBlocking {
                assertEquals(pack.zip.size.toLong(), downloader().prepare(true) {}.totalBytes)
                val restored = downloader().restore { _, _ -> }
                assertTrue(restored.trusted)
                assertEquals(pack.zip.size.toLong(), restored.plan?.totalBytes)
            }
        }
    }

    private fun tapWhenEnabled(label: String) {
        scrollTo(hasText(label) and isEnabled())
        compose.onNodeWithText(label).performClick()
    }

    private fun scrollTo(target: SemanticsMatcher) {
        compose.waitUntil(60_000) {
            try {
                compose.onNode(hasScrollAction()).performScrollToNode(target)
                compose.onAllNodes(target).fetchSemanticsNodes().isNotEmpty()
            } catch (_: AssertionError) {
                false
            }
        }
    }

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(60_000) {
        compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    }

    private class DemoDownloadConnection(url: URL, private val bytes: ByteArray, private val pauseDuringBody: () -> Boolean) :
        HttpURLConnection(url) {
        private val disconnected = CountDownLatch(1)

        override fun connect() = Unit
        override fun disconnect() { disconnected.countDown() }
        override fun usingProxy() = false
        override fun getResponseCode() = 200
        override fun getHeaderField(name: String): String? = bytes.size.toString().takeIf { name == "Content-Length" }

        override fun getInputStream(): InputStream {
            if (!pauseDuringBody()) return bytes.inputStream()
            return object : FilterInputStream(bytes.inputStream()) {
                var deliveredFirstBytes = false
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    if (deliveredFirstBytes) {
                        disconnected.await(30, TimeUnit.SECONDS)
                        throw InterruptedIOException("DEMO paused")
                    }
                    deliveredFirstBytes = true
                    return super.read(buffer, offset, minOf(length, 32))
                }
            }
        }
    }

    private data class Pack(val name: String, val zip: ByteArray, val reference: QuestionMediaReference)

    private fun makePack(version: String, id: String, extension: String, data: ByteArray, type: QuestionMediaType): Pack {
        val path = "media/${mediaIndexSha256(data)}.$extension"
        val file = JSONObject().put("path", path).put("sizeBytes", data.size)
        val manifest = JSONObject().put("schemaVersion", 1).put("datasetVersion", version).put("packId", id)
            .put("files", JSONArray().put(file))
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            for ((name, value) in mapOf("manifest.json" to manifest.toString().toByteArray(), path to data)) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(value)
                zip.closeEntry()
            }
        }
        val reference = QuestionMediaReference(QuestionMediaRole.QUESTION, "DEMO.$extension", path, type)
        return Pack("$version-$id.zip", output.toByteArray(), reference)
    }

    private fun jpeg(): ByteArray {
        val photo = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        try {
            photo.eraseColor(Color.BLUE)
            return ByteArrayOutputStream().use { output ->
                check(photo.compress(Bitmap.CompressFormat.JPEG, 85, output))
                output.toByteArray()
            }
        } finally {
            photo.recycle()
        }
    }
}
