package pl.prawko.app.data.signs

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import pl.prawko.app.data.local.PrawkoDatabase
import pl.prawko.app.domain.signs.SignGraphic
import pl.prawko.app.domain.signs.SignGroup
import pl.prawko.app.domain.signs.SignQuizMode
import pl.prawko.app.domain.signs.SignQuizQuestion

@RunWith(AndroidJUnit4::class)
class RoadSignsRepositoryTest {
    @Test
    fun rendersValidatedLocalPngAndRejectsAnIncorrectDigest() = runBlocking {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val loader = RoadSignsAssets(assets)
        val digest = "56acc69c977e506859a94416757607b356463cb847deec534a3998424e1edbb5"
        val graphic = SignGraphic("images/$digest.png", digest, "https://example.test", "TEST_ONLY", "DEMO")
        val image = loader.bitmap(graphic)
        assertEquals(64, image.width)
        assertEquals(36, image.height)
        assertSame(image, loader.bitmap(graphic))
        assertTrue(runCatching { loader.bitmap(graphic.copy(sha256 = "f".repeat(64))) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun selectionAndProgressSurviveReopenAndHistoryUsesOnlyCheckedAnswers() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "zdajko-signs-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context, PrawkoDatabase::class.java, name).build()
        val first = SignQuizQuestion("ZZ-991", SignQuizMode.CLAIM, "DEMO twierdzenie", listOf("Prawda", "Fałsz"), 1, "DEMO wyjaśnienie")
        val second = first.copy(signId = "ZZ-992", correctIndex = 0)
        try {
            val id = open().useDatabase { database ->
                val roadSigns = RoadSignsRepository(database)
                roadSigns.viewed(first.signId)
                roadSigns.toggleFavorite(first.signId)
                assertTrue(roadSigns.start("demo-fixture", SignQuizMode.CLAIM, SignGroup.WARNING, listOf(first, second)))
                assertFalse(roadSigns.start("demo-fixture", SignQuizMode.CLAIM, null, listOf(second)))
                val quiz = requireNotNull(roadSigns.activeQuiz.first())
                roadSigns.select(quiz.id, 0, 0)
                assertFalse(roadSigns.advance(quiz.id, 0))
                assertTrue(roadSigns.history.first().isEmpty())
                quiz.id
            }
            open().useDatabase { database ->
                val roadSigns = RoadSignsRepository(database)
                val resumed = requireNotNull(roadSigns.activeQuiz.first())
                assertEquals(id, resumed.id)
                assertEquals(0, resumed.current?.selection)
                assertFalse(requireNotNull(resumed.current).checked)
                assertEquals(SignGroup.WARNING, resumed.group)
                roadSigns.check(id, 0)
                roadSigns.check(id, 0)
                roadSigns.select(id, 0, 1)
                assertFalse(roadSigns.advance(id, 0))
                roadSigns.select(id, 1, 0)
                roadSigns.check(id, 1)
                assertTrue(roadSigns.advance(id, 1))
                assertNull(roadSigns.activeQuiz.first())
                val history = roadSigns.history.first().single()
                assertEquals(2, history.questionCount)
                assertEquals(1, history.correct)
                assertEquals(listOf(first.signId), requireNotNull(roadSigns.observeQuiz(id).first()).mistakes)
                val progress = roadSigns.progress.first()
                assertTrue(progress.getValue(first.signId).favorite)
                assertEquals(1, progress.getValue(first.signId).review.attempts)
                assertEquals(1, progress.getValue(first.signId).review.errors)
                assertEquals(1, progress.getValue(second.signId).review.correctAttempts)
                assertTrue(database.examAttemptDao().observeResults(pl.prawko.app.domain.LicenseCategory.B).first().isEmpty())
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private inline fun <T> PrawkoDatabase.useDatabase(block: (PrawkoDatabase) -> T): T = try {
        block(this)
    } finally {
        close()
    }
}
