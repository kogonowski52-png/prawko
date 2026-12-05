package pl.prawko.app.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import pl.prawko.app.data.local.MIGRATION_10_11
import pl.prawko.app.data.local.PrawkoDatabase
import pl.prawko.app.data.local.RoomExamRepository
import pl.prawko.app.domain.AnswerChoice
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.QuestionType
import pl.prawko.app.domain.exam.ExamClock
import pl.prawko.app.domain.exam.ExamCompletion
import pl.prawko.app.domain.exam.ExamEngine
import pl.prawko.app.domain.exam.ExamMode
import pl.prawko.app.domain.exam.ExamQuestion
import pl.prawko.app.domain.exam.ExamRules
import pl.prawko.app.domain.exam.ExamSession
import pl.prawko.app.domain.exam.ExamTrialQuota

@RunWith(AndroidJUnit4::class)
class ExamTrialQuotaTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun freeTrialsAreGlobalAndSurviveResumingAndReopening() = runBlocking<Unit> {
        val name = "test-quota-${UUID.randomUUID()}.db"
        var paid = false
        try {
            withDatabase(open(name)) { db ->
                assertEquals(ExamTrialQuota(), db.examAttemptDao().trialQuota())
                val first = session("first", LicenseCategory.A)
                val a = RoomExamRepository(db, LicenseCategory.A) { paid }
                assertFalse(a.start(first.copy(id = "quick", mode = ExamMode.QUICK)))
                // Two concurrent starts of the same attempt reserve exactly one global slot.
                assertEquals(1, List(2) { async { a.start(first) } }.awaitAll().count { it })
                assertEquals(1, db.examAttemptDao().trialQuota().reserved)
                assertEquals(2, db.examAttemptDao().trialQuota().remaining)

                val resumed = requireNotNull(a.activeSession.first())
                assertEquals(first, resumed)
                val answered = enterAnswer(a, resumed)
                assertEquals(1, db.examAttemptDao().trialQuota().remaining)
                assertTrue(a.save(resumed.copy(selection = AnswerChoice.YES), answered))
                assertEquals(1, db.examAttemptDao().trialQuota().used)
                assertTrue(a.save(answered, ExamEngine.interrupt(answered, ExamCompletion.ABANDONED, clock(21_100))))
                assertEquals(1, db.examAttemptDao().trialQuota().remaining)

                val b = RoomExamRepository(db, LicenseCategory.B) { paid }
                val second = session("second", LicenseCategory.B)
                assertTrue(b.start(second))
                enterAnswer(b, second)
                assertEquals(0, db.examAttemptDao().trialQuota().remaining)
            }
            withDatabase(open(name)) { db ->
                val t = RoomExamRepository(db, LicenseCategory.T) { paid }
                val third = session("third", LicenseCategory.T)
                assertFalse(t.start(third))
                paid = true
                assertTrue(t.start(third))
                enterAnswer(t, third)
                assertEquals(2, db.examAttemptDao().trialQuota().used)
                val a = RoomExamRepository(db, LicenseCategory.A)
                assertEquals("first", a.observeResults(onlyTrials = true).first().single().session.id)
                val b = RoomExamRepository(db, LicenseCategory.B)
                assertEquals("second", b.activeSession.first()?.id)
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun waitingForMediaAndSkippingWithoutAnswerReleaseOnlyTheReservation() = runBlocking<Unit> {
        withDatabase(Room.inMemoryDatabaseBuilder(context, PrawkoDatabase::class.java).build()) { db ->
            val repository = RoomExamRepository(db) { false }
            val waiting = session("waiting", LicenseCategory.B, media = true)
            assertTrue(repository.start(waiting))
            assertTrue(repository.save(waiting, ExamEngine.interrupt(waiting, ExamCompletion.MEDIA_UNAVAILABLE, clock(8000))))
            assertEquals(ExamTrialQuota(), db.examAttemptDao().trialQuota())
            val noChoice = session("skip", LicenseCategory.B)
            assertTrue(repository.start(noChoice))
            val skipped = ExamEngine.submit(noChoice, noChoice.questions.first().questionId, clock(21_001))
            assertTrue(repository.save(noChoice, skipped))
            assertNull(skipped.answers.single().choice)
            assertEquals(0, db.examAttemptDao().trialQuota().used)
            val ended = ExamEngine.interrupt(skipped, ExamCompletion.ABANDONED, clock(21_100))
            assertTrue(repository.save(skipped, ended))
            assertEquals(ExamTrialQuota(), db.examAttemptDao().trialQuota())
        }
    }

    @Test
    fun migrationCountsOldWordAnswersAndKeepsBothModesAndProgress() = runBlocking<Unit> {
        val name = "test-migrate-quota-${UUID.randomUUID()}.db"
        try {
            createDatabaseFromSchema(context.getDatabasePath(name), 10) { db ->
                db.execSQL("INSERT INTO study_favorites(datasetVersion, questionId, category) VALUES ('DEMO', '1', 'B')")
                db.execSQL("INSERT INTO study_answers(attemptId, datasetVersion, questionId, choice, correct, answeredAtEpochMs, category) VALUES ('study', 'DEMO', '1', 'YES', 1, 150, 'B')")
                for ((id, category, mode, choice) in listOf(
                    listOf("quick", "B", "QUICK", "YES"),
                    listOf("skipped", "B", "WORD", null),
                    listOf("word-a", "A", "WORD", "YES"),
                    listOf("word-b", "B", "WORD", "NO"),
                    listOf("word-c", "C", "WORD", "YES"),
                )) {
                    db.execSQL(
                        """INSERT INTO exam_attempts(id, datasetVersion, category, bootId, startedAtElapsedMs,
                            startedAtEpochMs, questionStartedAtElapsedMs, completion, completedAtEpochMs, mode)
                            VALUES (?, 'DEMO', ?, 'boot', 1000, 100000, 1000, 'COMPLETED', 140000, ?)""",
                        arrayOf(id, category, mode),
                    )
                    db.execSQL(
                        """INSERT INTO exam_attempt_questions(attemptId, position, questionId, type, points, correctChoice, isAnswered, answerChoice)
                            VALUES (?, 0, '1', 'BASIC', 3, 'YES', 1, ?)""",
                        arrayOf(id, choice),
                    )
                }
            }
            withDatabase(open(name)) { db ->
                assertEquals(2, db.examAttemptDao().trialQuota().used)
                val b = RoomExamRepository(db, LicenseCategory.B) { false }
                assertEquals(setOf("quick", "skipped", "word-b"), b.observeResults().first().map { it.session.id }.toSet())
                assertEquals("word-b", b.observeResults(onlyTrials = true).first().single().session.id)
                assertEquals(AnswerChoice.NO, b.observeSession("word-b").first()?.answers?.single()?.choice)
                assertFalse(b.start(session("new", LicenseCategory.B)))
                for (table in listOf("study_favorites", "study_answers")) {
                    db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table WHERE category='B'").use {
                        assertTrue(it.moveToFirst())
                        assertEquals(1, it.getInt(0))
                    }
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private suspend fun withDatabase(database: PrawkoDatabase, test: suspend (PrawkoDatabase) -> Unit) {
        try {
            test(database)
        } finally {
            database.close()
        }
    }

    private fun open(name: String) = Room.databaseBuilder(context, PrawkoDatabase::class.java, name)
        .addMigrations(MIGRATION_10_11).build()

    private fun session(id: String, category: LicenseCategory, media: Boolean = false) = ExamSession(
        id = id, datasetVersion = "DEMO", category = category, bootId = "boot", startedAtElapsedMs = 1000, startedAtEpochMs = 100000,
        questionStartedAtElapsedMs = 1000, waitingForMediaSinceMs = 1000L.takeIf { media },
        questions = List(ExamRules.QUESTION_COUNT) { index -> ExamQuestion(
            "DEMO-$index", QuestionType.BASIC, 3, AnswerChoice.YES, media && index == 0,
        ) },
    )

    private suspend fun enterAnswer(repository: RoomExamRepository, session: ExamSession): ExamSession {
        val id = session.questions.first().questionId
        val selected = ExamEngine.choose(session, id, AnswerChoice.YES, clock(21_000))
        assertTrue(repository.save(session, selected))
        val answered = ExamEngine.submit(selected, id, clock(21_001))
        assertTrue(repository.save(selected, answered))
        return answered
    }

    private fun clock(elapsed: Long) = ExamClock(bootId = "boot", elapsedRealtimeMs = elapsed, epochMillis = 99_000 + elapsed)
}
