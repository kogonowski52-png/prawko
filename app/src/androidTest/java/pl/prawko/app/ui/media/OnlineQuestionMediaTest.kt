package pl.prawko.app.ui.media

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import pl.prawko.app.data.media.HostedMediaVersion
import pl.prawko.app.data.media.LocalMediaRepository
import pl.prawko.app.data.media.MediaAssetTransport
import pl.prawko.app.data.media.OnlineMediaStore
import pl.prawko.app.data.media.hexDigest
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionAnswers
import pl.prawko.app.domain.QuestionMediaReference
import pl.prawko.app.domain.QuestionMediaRole
import pl.prawko.app.domain.QuestionMediaType
import pl.prawko.app.ui.theme.PrawkoTheme

class OnlineQuestionMediaTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun loadsCategoryCJpegAfterRetryAndStreamsMp4UsingTheCacheSharedWithB() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val directory = File(app.cacheDir, "online-fixture-${UUID.randomUUID()}")
        val image = ByteArrayOutputStream().use { output ->
            val bitmap = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
            try {
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, output))
                output.toByteArray()
            } finally {
                bitmap.recycle()
            }
        }
        val video = assets.open("demo-clip.mp4").use { it.readBytes() }
        val imageRef = reference(image, "jpg", QuestionMediaType.IMAGE)
        val videoRef = reference(video, "mp4", QuestionMediaType.VIDEO)
        val replies = mapOf(imageRef.assetPath to image, videoRef.assetPath to video)
        val requests = ConcurrentLinkedQueue<String>()
        val store = OnlineMediaStore(directory, MediaAssetTransport { url ->
            val path = "media/${url.path.substringAfterLast('/')}"
            requests.add(path)
            FixtureConnection(url, requireNotNull(replies[path]))
        })
        val connected = AtomicBoolean(false)
        val repository = LocalMediaRepository(app, store, connected::get)
        val base = Question(
            "DEMO-retry-jpg", HostedMediaVersion, LicenseCategory.C, "DEMO — materiał testowy", 1,
            QuestionAnswers.YesNo(true), categories = setOf("B", "C"), mediaReferences = listOf(imageRef),
        )
        var shown by mutableStateOf(base)
        val ready = AtomicBoolean()
        try {
            compose.setContent {
                PrawkoTheme {
                    QuestionMediaContent(shown, repository, onReady = { ready.set(true) })
                }
            }
            compose.waitUntil(30_000) { compose.onAllNodesWithText("Spróbuj ponownie").fetchSemanticsNodes().isNotEmpty() }
            assertTrue(requests.isEmpty())
            connected.set(true)
            compose.onNodeWithText("Spróbuj ponownie").performClick()
            compose.waitUntil(30_000, ready::get)
            compose.onNodeWithContentDescription("Ilustracja sytuacji do pytania").assertIsDisplayed()
            assertEquals(1, requests.count { it == imageRef.assetPath })
            assertTrue(imageRef.assetPath in store.cachedPaths())

            compose.runOnIdle {
                ready.set(false)
                shown = base.copy(id = "DEMO-stream-mp4", mediaReferences = listOf(videoRef))
            }
            compose.waitUntil(60_000, ready::get)
            compose.onNodeWithContentDescription("Odtwórz film").assertIsDisplayed().performClick()
            compose.waitUntil(60_000) {
                compose.onAllNodesWithContentDescription("Odtwórz film ponownie").fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(videoRef.assetPath in requests)
            assertTrue(videoRef.assetPath in store.cachedPaths())
            connected.set(false)
            compose.runOnIdle {
                ready.set(false)
                shown = base.copy(id = "DEMO-shared-jpg-B", category = LicenseCategory.B)
            }
            compose.waitUntil(30_000, ready::get)
            assertEquals(1, requests.count { it == imageRef.assetPath })
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun reference(bytes: ByteArray, extension: String, type: QuestionMediaType): QuestionMediaReference {
        val digest = MessageDigest.getInstance("SHA-256").apply { update(bytes) }
        return QuestionMediaReference(QuestionMediaRole.QUESTION, "DEMO.$extension", "media/${digest.hexDigest()}.$extension", type)
    }

    private class FixtureConnection(url: URL, private val media: ByteArray) : HttpURLConnection(url) {
        private val requested get() = getRequestProperty("Range")
        private val start get() = requested?.removePrefix("bytes=")?.substringBefore('-')?.toInt() ?: 0
        private val last get() = minOf(
            requested?.substringAfter('-')?.toIntOrNull() ?: media.lastIndex, media.lastIndex,
        )

        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode() = if (requested == null) 200 else 206
        override fun getContentType() = if (url.path.endsWith(".jpg")) "image/jpeg" else "video/mp4"
        override fun getHeaderField(name: String): String? = when (name) {
            "Content-Length" -> (last - start + 1).toString()
            "Content-Range" -> requested?.let { "bytes $start-$last/${media.size}" }
            else -> null
        }
        override fun getInputStream() = ByteArrayInputStream(media, start, last - start + 1)
    }
}
