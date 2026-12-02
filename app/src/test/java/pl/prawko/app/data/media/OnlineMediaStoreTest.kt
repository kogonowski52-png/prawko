package pl.prawko.app.data.media

import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OnlineMediaStoreTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun reusesVerifiedImageAndInvalidatesChangedOrRemovedContent() {
        val bytes = "DEMO JPEG payload".toByteArray()
        val path = path(bytes, "jpg")
        val calls = AtomicInteger()
        val cache = OnlineMediaStore(temp.root, MediaAssetTransport { url ->
            calls.incrementAndGet()
            Response(url, bytes)
        })
        val file = cache.fetch(path) {}
        assertArrayEquals(bytes, file.readBytes())
        assertEquals(file, cache.fetch(path) {})
        assertEquals(1, calls.get())
        file.writeBytes(ByteArray(bytes.size))
        assertTrue(file.setLastModified(file.lastModified() - 2_000))
        assertNull(cache.cached(path))
        assertFalse(file.exists())
        assertArrayEquals(bytes, cache.fetch(path) {}.readBytes())
        assertTrue(file.delete())
        assertTrue(cache.cachedPaths().isEmpty())
        assertEquals(2, calls.get())
    }

    @Test
    fun handlesHttpFailuresTruncationAndWrongDigestWithoutLeavingAFile() {
        val bytes = "DEMO image".toByteArray()
        val path = path(bytes, "jpg")
        for (status in listOf(301, 404, 429, 503)) {
            val store = OnlineMediaStore(temp.root, MediaAssetTransport { Response(it, bytes, status) })
            assertThrows(IOException::class.java) { store.fetch(path) {} }
            assertTrue(temp.root.list().orEmpty().isEmpty())
        }
        val truncated = OnlineMediaStore(temp.root, MediaAssetTransport { Response(it, bytes, declaredLength = 100) })
        assertThrows(EOFException::class.java) { truncated.fetch(path) {} }
        val corrupt = OnlineMediaStore(temp.root, MediaAssetTransport { Response(it, ByteArray(bytes.size)) })
        assertThrows(IOException::class.java) { corrupt.fetch(path) {} }
        assertTrue(temp.root.list().orEmpty().isEmpty())
    }

    @Test
    fun videoUsesRangeAndStoresOnlyContiguousVerifiedReads() {
        val bytes = "DEMO video bytes".toByteArray()
        val path = path(bytes, "mp4")
        val requests = mutableListOf<String?>()
        val store = OnlineMediaStore(temp.root, MediaAssetTransport { url ->
            object : Response(url, bytes, type = "video/mp4") {
                override fun getResponseCode(): Int {
                    requests += getRequestProperty("Range")
                    return if (getRequestProperty("Range") == null) 200 else 206
                }
                override fun getHeaderField(name: String): String? =
                    if (getRequestProperty("Range") != null) when (name) {
                        "Content-Range" -> "bytes 5-7/${bytes.size}"
                        "Content-Length" -> "3"
                        else -> super.getHeaderField(name)
                    } else super.getHeaderField(name)

                override fun getInputStream() = if (getRequestProperty("Range") != null) ByteArrayInputStream(bytes, 5, 3)
                else super.getInputStream()
            }
        })
        store.openVideo(path, 5, 3).use { read ->
            assertEquals(3L, read.length)
            val requested = ByteArray(3)
            assertEquals(3, read.read(requested, 0, 3))
            assertArrayEquals(bytes.copyOfRange(5, 8), requested)
        }
        assertNull(store.cached(path))
        store.openVideo(path, 0, null).use { it.read(ByteArray(2), 0, 2) }
        assertNull(store.cached(path))
        store.openVideo(path, 0, null).use { assertEquals(bytes.size, it.read(ByteArray(bytes.size), 0, bytes.size)) }
        assertArrayEquals(bytes, store.cached(path)?.readBytes())
        store.openVideo(path, 5, 3).use { assertEquals(3, it.read(ByteArray(3), 0, 3)) }
        assertEquals(listOf("bytes=5-7", null, null), requests)
    }

    @Test
    fun refusesOtherHostsWrongRangeMimeAndExcessiveLength() {
        assertThrows(IllegalArgumentException::class.java) { hostedAssetUrl("../demo.mp4") }
        val bytes = "DEMO".toByteArray()
        val path = path(bytes, "mp4")
        for (response in listOf(
            Response(hostedAssetUrl(path), bytes, 200, "video/mp4"),
            Response(hostedAssetUrl(path), bytes, 206, "video/mp4", range = "bytes 0-3/10"),
            Response(hostedAssetUrl(path), bytes, 206, "text/html", range = "bytes 1-4/10"),
            Response(hostedAssetUrl(path), bytes, 206, "video/mp4", declaredLength = MAX_MEDIA_BYTES + 1),
        )) {
            assertThrows(IOException::class.java) { MediaAssetTransport { response }.open(path, 1, 4) }
            assertTrue(response.closed)
        }
    }

    @Test
    fun oneConcurrentDownloadPerPathAndEvictsLeastRecentlyUsed() {
        val first = ByteArray(10) { 1 }
        val second = ByteArray(10) { 2 }
        val firstPath = path(first, "jpg")
        val secondPath = path(second, "jpg")
        val requests = AtomicInteger()
        val opened = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        val store = OnlineMediaStore(temp.root, MediaAssetTransport { url ->
            requests.incrementAndGet()
            opened.countDown()
            check(proceed.await(5, TimeUnit.SECONDS))
            Response(url, if (url.toString().endsWith(firstPath)) first else second)
        }, budget = 15)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val a = pool.submit { store.fetch(firstPath) {} }
            assertTrue(opened.await(5, TimeUnit.SECONDS))
            val b = pool.submit { store.fetch(firstPath) {} }
            proceed.countDown()
            a.get(5, TimeUnit.SECONDS)
            b.get(5, TimeUnit.SECONDS)
            assertEquals(1, requests.get())
            assertNotNull(store.fetch(secondPath) {})
            assertEquals(setOf(secondPath), store.cachedPaths())
        } finally {
            proceed.countDown()
            pool.shutdownNow()
        }
    }

    private fun path(bytes: ByteArray, extension: String): String {
        val digest = MessageDigest.getInstance("SHA-256").apply { update(bytes) }
        return "media/${digest.hexDigest()}.$extension"
    }

    private open class Response(
        url: URL,
        private val body: ByteArray,
        private val status: Int = 200,
        private val type: String = "image/jpeg",
        private val declaredLength: Long = body.size.toLong(),
        private val range: String? = null,
    ) : HttpURLConnection(url) {
        var closed = false
        override fun connect() = Unit
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getContentType() = type
        override fun getInputStream() = ByteArrayInputStream(body)
        override fun getHeaderField(name: String): String? = when (name) {
            "Content-Length" -> declaredLength.toString()
            "Content-Type" -> type
            "Content-Range" -> range
            else -> null
        }
    }
}
