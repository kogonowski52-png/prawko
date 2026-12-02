package pl.prawko.app.data.media

import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaHttpsTransportTest {
    private val version = "DEMO-https"
    private val packName = "$version-pack-001.zip"

    @Test
    fun usesOnlyCanonicalHttpsFilesAndDisablesRedirects() = runBlocking {
        val index = "DEMO".toByteArray()
        val requests = mutableListOf<SyntheticMediaConnection>()
        val transport = MediaHttpsTransport { url, wifiOnly ->
            assertTrue(wifiOnly)
            SyntheticMediaConnection(url) { MediaResponse(bytes = index) }.also(requests::add)
        }
        assertArrayEquals(index, transport.index(version, true))
        val connection = requests.single()
        assertEquals("https://autofence.pl/prawko-media/$version/SHA256SUMS", connection.url.toString())
        assertEquals("GET", connection.requestMethod)
        assertEquals("identity", connection.getRequestProperty("Accept-Encoding"))
        assertFalse(connection.instanceFollowRedirects)
        assertTrue(connection.disconnected)
        for (invalid in listOf("../$packName", "DEMO-other-pack-001.zip", "$packName?x=1", "$version-pack-%30%30%31.zip")) {
            assertThrows(IllegalArgumentException::class.java) { mediaHttpsUrl(version, invalid) }
        }
        assertThrows(IllegalArgumentException::class.java) { mediaHttpsUrl("../$version", MEDIA_CHECKSUM_FILE) }
        Unit
    }

    @Test
    fun handlesMissingThrottledUnavailableAndRedirectedFiles() {
        for (status in listOf(302, 307, 404, 429, 503)) {
            val transport = fakeResponse(MediaResponse(status, headers = mapOf("Retry-After" to "20")))
            val failure = assertThrows(MediaDownloadException::class.java) { runBlocking { transport.index(version, true) } }
            assertTrue(failure.message.orEmpty().contains("HTTP $status"))
            assertEquals(status == 404, failure.fileUnavailable)
            if (status == 429) assertTrue(failure.message.orEmpty().contains("20 s"))
        }
    }

    @Test
    fun checksTimeoutAndRejectsHtmlOrEncodedBody() {
        val timeoutTransport = MediaHttpsTransport { url, _ -> SyntheticMediaConnection(url) { throw SocketTimeoutException() } }
        val timeout = assertThrows(SocketTimeoutException::class.java) { runBlocking { timeoutTransport.index(version, true) } }
        assertTrue(mediaDownloadMessage(timeout).contains("nie odpowiedział na czas"))
        for (headers in listOf(mapOf("Content-Type" to "text/html; charset=utf-8"), mapOf("Content-Encoding" to "gzip"))) {
            val transport = fakeResponse(MediaResponse(headers = headers))
            assertThrows(MediaDownloadException::class.java) { runBlocking { transport.archiveSize(version, packName, true) } }
        }
    }

    @Test
    fun boundsIndexAndRejectsInconsistentContentLengthBeforeInstalling() {
        val indexTooBig = fakeResponse(MediaResponse(bytes = ByteArray(MAX_CHECKSUM_BYTES + 1), includeSize = false))
        assertThrows(IllegalArgumentException::class.java) { runBlocking { indexTooBig.index(version, true) } }
        for (size in listOf("-1", "nieznany", "${MAX_MEDIA_PACK_BYTES + 1}")) {
            val transport = fakeResponse(MediaResponse(headers = mapOf("Content-Length" to size)))
            assertThrows(MediaDownloadException::class.java) { runBlocking { transport.archiveSize(version, packName, true) } }
        }
        val wrongLength = fakeResponse(MediaResponse(bytes = byteArrayOf(1), headers = mapOf("Content-Length" to "4")))
        assertThrows(MediaDownloadException::class.java) { runBlocking { wrongLength.index(version, true) } }
        assertThrows(MediaDownloadException::class.java) {
            runBlocking { wrongLength.archive(version, packName, 7, true) { error("Body must not reach the installer") } }
        }
    }

    @Test
    fun verifiesExactIndexBytesAgainstIndependentDigestBeforeParsing() {
        val pack = demoPack(version, 1)
        val index = "${pack.sha}  ${pack.name}\r\n".toByteArray()
        val digest = mediaIndexSha256(index)
        assertEquals(pack.name, authenticatedMediaIndex(index, version, digest).single().name)
        val changed = "${pack.sha}  ${pack.name}\n".toByteArray()
        assertThrows(IllegalArgumentException::class.java) { authenticatedMediaIndex(changed, version, digest) }
        assertThrows(IllegalArgumentException::class.java) { authenticatedMediaIndex(index, "DEMO-other", digest) }
    }

    private fun fakeResponse(response: MediaResponse) = MediaHttpsTransport { url, _ -> SyntheticMediaConnection(url) { response } }
}

internal class MediaResponse(
    val status: Int = 200,
    val bytes: ByteArray = byteArrayOf(),
    val headers: Map<String, String> = emptyMap(),
    val includeSize: Boolean = true,
    val body: () -> InputStream = bytes::inputStream,
)

internal class SyntheticMediaConnection(url: URL, result: (method: String) -> MediaResponse) : HttpURLConnection(url) {
    private val response by lazy { result(requestMethod) }
    var disconnected = false
        private set

    override fun connect() = Unit
    override fun disconnect() { disconnected = true }
    override fun usingProxy() = false
    override fun getResponseCode() = response.status
    override fun getHeaderField(name: String): String? = response.headers[name]
        ?: response.bytes.size.toString().takeIf { name == "Content-Length" && response.includeSize }
    override fun getInputStream(): InputStream = response.body()
}
