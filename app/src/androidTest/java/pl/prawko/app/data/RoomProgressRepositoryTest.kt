package pl.prawko.app.data

import pl.prawko.app.data.local.MIGRATION_10_11
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import pl.prawko.app.data.drivercenter.LocalDriverCenterStore
import pl.prawko.app.data.local.DatasetSource
import pl.prawko.app.data.local.MIGRATION_2_3
import pl.prawko.app.data.local.MIGRATION_3_4
import pl.prawko.app.data.local.MIGRATION_4_5
import pl.prawko.app.data.local.MIGRATION_5_6
import pl.prawko.app.data.local.MIGRATION_6_7
import pl.prawko.app.data.local.MIGRATION_7_8
import pl.prawko.app.data.local.MIGRATION_8_9
import pl.prawko.app.data.theory.MIGRATION_9_10
import pl.prawko.app.data.local.PrawkoDatabase
import pl.prawko.app.data.local.RoomExamRepository
import pl.prawko.app.data.local.RoomStudyProgressRepository
import pl.prawko.app.data.local.RoomStudyReviewRepository
import pl.prawko.app.domain.AnswerChoice
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionAnswers
import pl.prawko.app.domain.QuestionType
import pl.prawko.app.domain.StudyQuestionProgress
import pl.prawko.app.domain.drivercenter.DriverCategory
import pl.prawko.app.domain.drivercenter.DriverExamDraft
import pl.prawko.app.domain.drivercenter.DriverExamKind
import pl.prawko.app.domain.drivercenter.PlannedDriverExam
import pl.prawko.app.domain.exam.ExamAnswer
import pl.prawko.app.domain.exam.ExamClock
import pl.prawko.app.domain.exam.ExamCompletion
import pl.prawko.app.domain.exam.ExamEngine
import pl.prawko.app.domain.exam.ExamMode
import pl.prawko.app.domain.exam.ExamQuestion
import pl.prawko.app.domain.exam.ExamSession
import pl.prawko.app.domain.study.DayMillis
import pl.prawko.app.domain.study.ReviewKind
import pl.prawko.app.domain.study.ReviewStatus
import pl.prawko.app.domain.study.ReviewPlanOptions
import pl.prawko.app.domain.study.StudyGoal
import pl.prawko.app.domain.study.TrainingOptions
import pl.prawko.app.domain.study.TrainingPreset
import pl.prawko.app.domain.study.studyDay

@RunWith(AndroidJUnit4::class)
class RoomProgressRepositoryTest {
    private val appContext get() = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun enablingDriverCenterKeepsItsOwnDataDuringLegacyRoomMigration() = runBlocking {
        val name = "driver-center-migration-${UUID.randomUUID()}.db"
        val preferencesFile = File(appContext.cacheDir, "$name.preferences_pb")
        val job = SupervisorJob()
        val store = LocalDriverCenterStore(PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) { preferencesFile })
        val plan = PlannedDriverExam("local-plan", DriverExamDraft(LocalDate.of(2026, 12, 21), LocalTime.of(10, 30),
            DriverExamKind.THEORY, DriverCategory.B, "WORD testowy"))
        val version = "DEMO-from-v2"
        val id = "DEMO-existing"
        try {
            withContext(Dispatchers.IO) {
                createLegacyDatabase(name, 7) { db ->
                    db.execSQL("INSERT INTO study_favorites VALUES ('$version', '$id')")
                }
            }
            store.update { it.copy(exam = plan) }
            openDatabase(name).useDatabase { database ->
                val progress = RoomStudyProgressRepository(database).observeProgress(version).first()
                assertTrue(progress.getValue(id).isFavorite)
                assertEquals(plan, store.state.first().exam)
            }
        } finally {
            job.cancelAndJoin()
            preferencesFile.delete()
            appContext.deleteDatabase(name)
        }
        Unit
    }

    @Test
    fun studyAttemptsAndFavoritesSurviveReopeningAndStayScopedToCatalogVersion() = runBlocking {
        val name = "prawko-study-${UUID.randomUUID()}.db"
        val question = demoQuestion()
        try {
            openDatabase(name).useDatabase { database ->
                val progress = RoomStudyProgressRepository(database)
                assertTrue(progress.observeProgress(question.datasetVersion).first().isEmpty())
                progress.setFavorite(question.datasetVersion, question.id, true)
                val unrelatedFavorite = "DEMO-unanswered"
                progress.setFavorite(question.datasetVersion, unrelatedFavorite, true)
                assertEquals(
                    StudyQuestionProgress(0, 0, null, true),
                    progress.observeProgress(question.datasetVersion).first().getValue(unrelatedFavorite),
                )
                progress.recordAnswer(question, AnswerChoice.NO, "DEMO-study-first")
                progress.recordAnswer(question, AnswerChoice.NO, "DEMO-study-first")
                progress.recordAnswer(question, AnswerChoice.YES, "DEMO-study-second")
                val laterVersion = question.copy(datasetVersion = "DEMO-next")
                progress.recordAnswer(laterVersion, AnswerChoice.NO, "DEMO-study-later-version")
            }
            openDatabase(name).useDatabase { database ->
                val progress = RoomStudyProgressRepository(database)
                assertEquals(
                    StudyQuestionProgress(2, 1, true, true),
                    progress.observeProgress(question.datasetVersion).first().getValue(question.id),
                )
                assertEquals(
                    StudyQuestionProgress(1, 0, false, false),
                    progress.observeProgress("DEMO-next").first().getValue(question.id),
                )
                progress.setFavorite(question.datasetVersion, question.id, false)
                assertFalse(progress.observeProgress(question.datasetVersion).first().getValue(question.id).isFavorite)
            }
        } finally {
            appContext.deleteDatabase(name)
        }
    }

    @Test
    fun examTransitionsRestoreAndHistoryIsAtomicAndIdempotent() = runBlocking {
        val name = "prawko-exam-${UUID.randomUUID()}.db"
        try {
            val inProgress = openDatabase(name).useDatabase { database ->
                val exams = RoomExamRepository(database)
                val first = demoSession("DEMO-attempt-one").copy(mode = ExamMode.QUICK)
                val second = demoSession("DEMO-attempt-two").copy(mode = ExamMode.QUICK)
                val winners = listOf(
                    async { exams.start(first) },
                    async { exams.start(second) },
                ).awaitAll()
                assertEquals(1, winners.count { it })

                val initial = requireNotNull(exams.activeSession.first())
                val selected = initial.copy(selection = AnswerChoice.YES)
                assertTrue(exams.save(initial, selected))
                assertTrue(exams.save(initial, selected))
                assertFalse(exams.save(initial, initial.copy(selection = AnswerChoice.NO)))
                val committed = selected.copy(
                    answers = listOf(ExamAnswer(initial.questions.first().questionId, AnswerChoice.YES)),
                    selection = null,
                    questionStartedAtElapsedMs = 22_000,
                )
                assertTrue(exams.save(selected, committed))
                committed
            }

            openDatabase(name).useDatabase { database ->
                val exams = RoomExamRepository(database)
                assertEquals(inProgress, exams.activeSession.first())
                assertEquals(inProgress, exams.observeSession(inProgress.id).first())
                assertTrue(exams.observeResults().first().isEmpty())

                val ended = inProgress.copy(
                    answers = inProgress.answers + ExamAnswer(inProgress.questions.last().questionId, null),
                    completion = ExamCompletion.COMPLETED,
                    completedAtEpochMs = 200_000,
                )
                assertTrue(exams.save(inProgress, ended))
                assertTrue(exams.save(inProgress, ended))
                assertFalse(exams.save(inProgress, ended.copy(completion = ExamCompletion.ABANDONED)))
                assertNull(exams.activeSession.first())
                val result = exams.observeResults().first().single()
                assertEquals(ended, result.session)
                assertEquals(ExamMode.QUICK, result.session.mode)
                assertEquals(3, result.session.score)
                assertEquals(200_000L, result.completedAtEpochMillis)
                assertTrue(exams.start(demoSession("DEMO-attempt-three")))
            }
        } finally {
            appContext.deleteDatabase(name)
        }
    }

    @Test
    fun migrationFromVersionTwoRetainsCatalogAndSupportsProgressTables() = runBlocking {
        val name = "prawko-migration-v2-${UUID.randomUUID()}.db"
        try {
            withContext(Dispatchers.IO) { createLegacyDatabase(name, 2) }
            openDatabase(name).useDatabase { database ->
                val dao = database.questionDao()
                val dataset = requireNotNull(dao.dataset("DEMO-from-v2"))
                assertEquals(DatasetSource.DEMO, dataset.source)
                val question = dao.observeQuestions(dataset.version, "B", DatasetSource.DEMO).first().single()
                assertEquals("DEMO-existing", question.id)
                assertEquals("DEMO — zachowane pytanie", question.prompt)
                assertEquals("B", dao.categories(dataset.version).single().category)

                val study = RoomStudyProgressRepository(database)
                val key = demoQuestion().copy(id = question.id, datasetVersion = dataset.version)
                study.recordAnswer(key, AnswerChoice.YES, "DEMO-after-migration")
                assertEquals(
                    StudyQuestionProgress(1, 1, true, false),
                    study.observeProgress(dataset.version).first().getValue(question.id),
                )
                val exams = RoomExamRepository(database)
                assertTrue(exams.start(demoSession("DEMO-migrated-attempt")))
                assertEquals("DEMO-migrated-attempt", exams.activeSession.first()?.id)
            }
        } finally {
            appContext.deleteDatabase(name)
        }
    }

    @Test
    fun updateFromVersionThreeKeepsCatalogHistoryFavoritesAndActiveWordAttempt() = runBlocking {
        val name = "prawko-migration-v3-${UUID.randomUUID()}.db"
        try {
            withContext(Dispatchers.IO) {
                createLegacyDatabase(name, 3) { db ->
                    db.execSQL("INSERT INTO active_question_datasets VALUES ('B', 'DEMO-from-v2')")
                    db.execSQL("INSERT INTO study_favorites VALUES ('DEMO-from-v2', 'DEMO-existing')")
                    db.execSQL("INSERT INTO study_answers VALUES (1, 'DEMO-study', 'DEMO-from-v2', 'DEMO-existing', 'YES', 1, 150)")
                    db.execSQL("INSERT INTO exam_attempts VALUES ('DEMO-history', 'DEMO-from-v2', 'B', 'DEMO-boot', 0, 100000, 20000, NULL, 'COMPLETED', 120000, NULL)")
                    db.execSQL("INSERT INTO exam_attempts VALUES ('DEMO-active', 'DEMO-from-v2', 'B', 'DEMO-boot', 0, 100000, 0, 'NO', NULL, NULL, 1)")
                    db.execSQL("INSERT INTO exam_attempt_questions VALUES ('DEMO-history', 0, 'DEMO-existing', 'BASIC', 1, 'YES', 1, 'YES')")
                    db.execSQL("INSERT INTO exam_attempt_questions VALUES ('DEMO-active', 0, 'DEMO-existing', 'BASIC', 1, 'YES', 0, NULL)")
                }
            }
            openDatabase(name).useDatabase { database ->
                val dao = database.questionDao()
                val version = requireNotNull(dao.observeActiveVersion("B", DatasetSource.DEMO).first())
                assertEquals("DEMO-from-v2", version)
                assertEquals("DEMO-existing", dao.observeQuestions(version, "B", DatasetSource.DEMO).first().single().id)
                val study = RoomStudyProgressRepository(database).observeProgress(version).first()
                assertEquals(StudyQuestionProgress(1, 1, true, true), study.getValue("DEMO-existing"))
                val exams = RoomExamRepository(database)
                val saved = exams.observeResults().first().single().session
                assertEquals(ExamMode.WORD, saved.mode)
                assertEquals(1, saved.score)
                val active = requireNotNull(exams.activeSession.first())
                assertEquals(ExamMode.WORD, active.mode)
                assertEquals(AnswerChoice.NO, active.selection)
            }
        } finally {
            appContext.deleteDatabase(name)
        }
    }

    @Test
    fun updateFromPlay10005KeepsVersionFourHistoryAndPersistsMediaWait() = runBlocking {
        val name = "zdajko-update-v10005-${UUID.randomUUID()}.db"
        try {
            withContext(Dispatchers.IO) {
                createLegacyDatabase(name, 4) { db ->
                    db.execSQL("INSERT INTO study_favorites VALUES ('DEMO-from-v2', 'DEMO-existing')")
                    db.execSQL("INSERT INTO study_answers VALUES (1, 'DEMO-study', 'DEMO-from-v2', 'DEMO-existing', 'YES', 1, 150)")
                    db.execSQL("INSERT INTO exam_attempts VALUES ('DEMO-history', 'DEMO-from-v2', 'B', 'DEMO-boot', 0, 100000, 20000, NULL, 'COMPLETED', 120000, NULL, 'QUICK')")
                    db.execSQL("INSERT INTO exam_attempt_questions VALUES ('DEMO-history', 0, 'DEMO-existing', 'BASIC', 1, 'YES', 1, 'YES')")
                    db.execSQL("INSERT INTO exam_attempts VALUES ('DEMO-active', 'DEMO-from-v2', 'B', 'DEMO-boot', 0, 100000, 0, 'NO', NULL, NULL, 1, 'WORD')")
                    db.execSQL("INSERT INTO exam_attempt_questions VALUES ('DEMO-active', 0, 'DEMO-existing', 'BASIC', 1, 'YES', 0, NULL)")
                    db.execSQL("INSERT INTO question_media VALUES ('DEMO-from-v2', 'DEMO-existing', 'QUESTION', 'DEMO.mp4', NULL, 'VIDEO')")
                }
            }
            openDatabase(name).useDatabase { database ->
                val progress = RoomStudyProgressRepository(database).observeProgress("DEMO-from-v2").first()
                assertEquals(StudyQuestionProgress(1, 1, true, true), progress.getValue("DEMO-existing"))
                val exams = RoomExamRepository(database)
                val saved = exams.observeResults().first().single().session
                assertEquals(ExamMode.QUICK, saved.mode)
                assertEquals(1, saved.score)
                val oldActive = requireNotNull(exams.activeSession.first())
                assertEquals(AnswerChoice.NO, oldActive.selection)
                assertTrue(oldActive.questions.single().requiresMedia)
                val clock = ExamClock(1, oldActive.bootId, oldActive.startedAtEpochMs + 1)
                assertTrue(exams.save(oldActive, ExamEngine.interrupt(oldActive, ExamCompletion.ABANDONED, clock)))
                val example = demoSession("DEMO-waiting")
                val waiting = example.copy(
                    questions = example.questions.map { it.copy(requiresMedia = true) },
                    waitingForMediaSinceMs = example.startedAtElapsedMs,
                )
                assertTrue(exams.start(waiting))
                assertEquals(waiting, exams.activeSession.first())
                val ready = waiting.copy(
                    questionStartedAtElapsedMs = example.startedAtElapsedMs + 25,
                    waitingForMediaSinceMs = null,
                    mediaWaitMs = 25L,
                )
                assertTrue(exams.save(waiting, ready))
                assertEquals(ready, exams.activeSession.first())
            }
        } finally {
            appContext.deleteDatabase(name)
        }
    }

    @Test
    fun smartSessionPersistsSelectionAndFeedbackAcrossReopeningAndDaysWithoutAffectingWord() = runBlocking {
        val name = "zdajko-review-${UUID.randomUUID()}.db"
        val firstMoment = 1_800_000_000_000L
        var now = firstMoment
        val question = demoQuestion()
        val version = question.datasetVersion
        val word = demoSession("DEMO-separate-word")

        try {
            val id = openDatabase(name).useDatabase { database ->
                assertTrue(RoomExamRepository(database).start(word))
                val reviews = RoomStudyReviewRepository(database, RoomStudyProgressRepository(database)) { now }
                val sessions = listOf(
                    async { reviews.openToday(listOf(question), ReviewPlanOptions(StudyGoal.LIGHT.questionCount)) },
                    async { reviews.openToday(listOf(question), ReviewPlanOptions(StudyGoal.INTENSIVE.questionCount)) },
                ).awaitAll()
                val original = requireNotNull(sessions.first())
                assertEquals(original, sessions.last())
                val first = requireNotNull(reviews.observeSession(version, original).first()?.current)
                assertEquals(ReviewKind.NEW, first.kind)
                reviews.select(original, first.position, question, AnswerChoice.NO)
                original
            }
            now += 2 * DayMillis
            openDatabase(name).useDatabase { database ->
                val progress = RoomStudyProgressRepository(database)
                val reviews = RoomStudyReviewRepository(database, progress) { now }
                val restored = requireNotNull(reviews.observeSession(version, id).first()?.current)
                assertEquals(AnswerChoice.NO, restored.selection)
                assertNull(restored.correct)
                reviews.check(id, restored.position, question)
                reviews.check(id, restored.position, question)
                assertEquals(1, progress.observeProgress(version).first().getValue(question.id).attempts)
                val plan = reviews.observePlan(version, studyDay(now)).first()
                assertEquals(studyDay(firstMoment), plan.start)
                assertEquals(1, plan.sessions.single().solved)
                assertFalse(plan.sessions.single().completed)
                assertEquals(word, RoomExamRepository(database).activeSession.first())
            }
            openDatabase(name).useDatabase { database ->
                val reviews = RoomStudyReviewRepository(database, RoomStudyProgressRepository(database)) { now }
                val saved = requireNotNull(reviews.observeSession(version, id).first())
                assertEquals(false, saved.current?.correct)
                assertEquals(1, saved.summary.repeatAgain)
                assertEquals(ReviewStatus.DUE, reviews.observeReviews(version).first().getValue(question.id).status(studyDay(now)))
                reviews.advance(id, saved.summary.position)
                assertTrue(requireNotNull(reviews.observeSession(version, id).first()).summary.completed)
                val today = requireNotNull(reviews.openToday(listOf(question), ReviewPlanOptions(StudyGoal.STANDARD.questionCount)))
                assertTrue(id != today)
                assertEquals(ReviewKind.MISTAKE, reviews.observeSession(version, today).first()?.current?.kind)
                assertEquals(word, RoomExamRepository(database).activeSession.first())

                now = firstMoment
                assertEquals(id, reviews.openToday(listOf(question), ReviewPlanOptions(StudyGoal.INTENSIVE.questionCount)))
                assertNull(reviews.observeSession("DEMO-another-catalog", today).first())
            }
        } finally {
            appContext.deleteDatabase(name)
        }
    }

    @Test
    fun migrationFromFiveReplaysReviewStateAndPreservesOriginalHistory() = runBlocking {
        val name = "zdajko-migration-v5-${UUID.randomUUID()}.db"
        val version = "DEMO-from-v2"
        val questionId = "DEMO-existing"
        val begin = 1_800_000_000_000L

        try {
            withContext(Dispatchers.IO) {
                createLegacyDatabase(name, 5) { db ->
                    db.execSQL("INSERT INTO active_question_datasets VALUES ('B', '$version')")
                    db.execSQL("INSERT INTO study_favorites VALUES ('$version', '$questionId')")
                    for (i in 0..5) {
                        val correct = if (i < 2) 0 else 1
                        val choice = if (correct == 0) "NO" else "YES"
                        db.execSQL(
                            "INSERT INTO study_answers (attemptId, datasetVersion, questionId, choice, correct, answeredAtEpochMs) VALUES (?, ?, ?, ?, ?, ?)",
                            arrayOf<Any>("DEMO-legacy-$i", version, questionId, choice, correct, begin + i * DayMillis),
                        )
                    }
                    db.execSQL(
                        """INSERT INTO exam_attempts (id, datasetVersion, category, bootId, startedAtElapsedMs, startedAtEpochMs,
                           questionStartedAtElapsedMs, completion, completedAtEpochMs, mode)
                           VALUES ('DEMO-word', '$version', 'B', 'DEMO-boot', 0, 100000, 20000, 'COMPLETED', 120000, 'WORD')""",
                    )
                    db.execSQL(
                        """INSERT INTO exam_attempt_questions (attemptId, position, questionId, type, points, correctChoice, isAnswered, answerChoice)
                           VALUES ('DEMO-word', 0, '$questionId', 'BASIC', 1, 'YES', 1, 'YES')""",
                    )
                }
            }
            openDatabase(name).useDatabase { database ->
                val progress = RoomStudyProgressRepository(database)
                val work = progress.observeProgress(version).first().getValue(questionId)
                assertEquals(StudyQuestionProgress(6, 4, true, true), work)
                val reviews = RoomStudyReviewRepository(database, progress) { begin }
                val review = reviews.observeReviews(version).first().getValue(questionId)
                assertEquals(4, review.streak)
                assertEquals(2, review.errors)
                assertEquals(studyDay(begin + 5 * DayMillis) + 14, review.dueDay)
                assertEquals(ReviewStatus.MASTERED, review.status(studyDay(begin + 5 * DayMillis)))
                assertEquals(begin, database.studyProgressDao().recordedAnswer("DEMO-legacy-0")?.answeredAtEpochMs)
                assertEquals(AnswerChoice.NO, database.studyProgressDao().recordedAnswer("DEMO-legacy-1")?.choice)
                assertEquals(version, database.questionDao().observeActiveVersion("B", DatasetSource.DEMO).first())
                assertEquals(1, RoomExamRepository(database).observeResults().first().single().session.score)
            }
        } finally {
            appContext.deleteDatabase(name)
        }
    }

    @Test
    fun migratingFromSixKeepsDailySessionsAndSeparatesProTrainingAndPresets() = runBlocking {
        val name = "zdajko-migration-v6-${UUID.randomUUID()}.db"
        val version = "DEMO-from-v2"
        val moment = 1_800_000_000_000L
        val day = studyDay(moment)
        val question = demoQuestion().copy(datasetVersion = version, id = "DEMO-existing")
        val preset = TrainingPreset("DEMO · Powtórka", TrainingOptions(12, QuestionType.BASIC, 3, ReviewStatus.DUE, false))

        try {
            withContext(Dispatchers.IO) {
                createLegacyDatabase(name, 6) { db ->
                    db.execSQL("INSERT INTO study_review_sessions VALUES ('DEMO-daily', '$version', $day, 1, 0)")
                    db.execSQL("INSERT INTO study_review_questions VALUES ('DEMO-daily', 0, '${question.id}', 'NEW', 'NO', 0, 1)")
                    db.execSQL("INSERT INTO study_review_progress VALUES ('$version', '${question.id}', 1, 0, 0, $day, $day)")
                    db.execSQL(
                        """INSERT INTO study_answers (attemptId, datasetVersion, questionId, choice, correct, answeredAtEpochMs)
                           VALUES ('review/DEMO-daily/0', '$version', '${question.id}', 'NO', 0, $moment)""",
                    )
                }
            }

            val practice = openDatabase(name).useDatabase { database ->
                val repository = RoomStudyReviewRepository(database, RoomStudyProgressRepository(database)) { moment }
                assertEquals("DEMO-daily", repository.openToday(listOf(question), ReviewPlanOptions(40)))
                val daily = requireNotNull(repository.observeSession(version, "DEMO-daily").first())
                assertEquals(AnswerChoice.NO, daily.current?.selection)
                assertFalse(daily.requiresPremium)
                assertEquals(1, daily.summary.solved)

                repository.savePreset(version, preset)
                val id = requireNotNull(repository.openTraining(listOf(question), preset.options))
                assertTrue(requireNotNull(repository.observeSession(version, id).first()).requiresPremium)
                repository.select(id, 0, question, AnswerChoice.YES)
                repository.check(id, 0, question)
                repository.advance(id, 0)
                val errors = requireNotNull(repository.openErrors(listOf(question), 10))
                assertTrue(errors != id)
                assertTrue(requireNotNull(repository.observeSession(version, errors).first()).requiresPremium)
                assertEquals("DEMO-daily", repository.observePlan(version, day).first().sessions.single().id)
                id
            }
            openDatabase(name).useDatabase { database ->
                val repository = RoomStudyReviewRepository(database, RoomStudyProgressRepository(database)) { moment }
                assertEquals(listOf(preset), repository.observeTrainingPresets(version).first())
                val data = repository.analytics(listOf(question))
                assertEquals(setOf("DEMO-daily", practice), data.recentSessions.map { it.id }.toSet())
                assertEquals(1, data.mistakes.single().errors)
                val basic = data.accuracy.first { it.type == QuestionType.BASIC }
                assertEquals(2L, basic.attempts)
                assertEquals(1L, basic.correct)
                repository.deletePreset(version, preset.name)
                assertTrue(repository.observeTrainingPresets(version).first().isEmpty())
            }
        } finally {
            appContext.deleteDatabase(name)
        }
    }

    @Test
    fun migrationFromSevenRetainsAllBDataAndIsolatesSharedQuestionAndExamSlots() = runBlocking {
        val name = "zdajko-migration-v7-${UUID.randomUUID()}.db"
        val version = "DEMO-from-v2"
        val id = "DEMO-existing"
        val moment = 1_800_000_000_000L
        val day = studyDay(moment)
        val b = demoQuestion().copy(id = id, datasetVersion = version, categories = setOf("B", "C"))
        val c = b.copy(category = LicenseCategory.C)
        try {
            withContext(Dispatchers.IO) {
                createLegacyDatabase(name, 7) { db ->
                    db.execSQL("INSERT INTO active_question_datasets VALUES ('B', '$version')")
                    db.execSQL("INSERT INTO study_favorites VALUES ('$version', '$id')")
                    db.execSQL("INSERT INTO study_answers VALUES (1, 'DEMO-previous', '$version', '$id', 'YES', 1, $moment)")
                    db.execSQL("INSERT INTO study_review_progress VALUES ('$version', '$id', 1, 1, 1, $day, ${day + 1})")
                    db.execSQL("INSERT INTO study_review_sessions VALUES ('DEMO-B-daily', '$version', $day, 1, 0, $day)")
                    db.execSQL("INSERT INTO study_review_questions VALUES ('DEMO-B-daily', 0, '$id', 'NEW', 'YES', 1, 1)")
                    db.execSQL("INSERT INTO study_training_presets VALUES ('$version', 'DEMO-Saved', 20, NULL, NULL, NULL, 1)")
                    db.execSQL(
                        """INSERT INTO exam_attempts
                           (id, datasetVersion, category, bootId, startedAtElapsedMs, startedAtEpochMs, questionStartedAtElapsedMs, completion, completedAtEpochMs)
                           VALUES ('DEMO-B-ended', '$version', 'B', 'DEMO-boot', 0, 100000, 20000, 'COMPLETED', 120000)""",
                    )
                    db.execSQL(
                        """INSERT INTO exam_attempt_questions (attemptId, position, questionId, type, points, correctChoice, isAnswered, answerChoice)
                           VALUES ('DEMO-B-ended', 0, '$id', 'BASIC', 1, 'YES', 1, 'YES')""",
                    )
                }
            }
            openDatabase(name).useDatabase { database ->
                val answersB = RoomStudyProgressRepository(database)
                val answersC = RoomStudyProgressRepository(database, LicenseCategory.C)
                val planB = RoomStudyReviewRepository(database, answersB) { moment }
                val planC = RoomStudyReviewRepository(database, answersC) { moment }
                assertEquals(StudyQuestionProgress(1, 1, true, true), answersB.observeProgress(version).first().getValue(id))
                assertEquals("DEMO-previous", database.studyProgressDao().recordedAnswer("DEMO-previous")?.attemptId)
                assertEquals("DEMO-Saved", planB.observeTrainingPresets(version).first().single().name)
                assertEquals("DEMO-B-daily", planB.openToday(listOf(b), ReviewPlanOptions(20)))
                assertEquals(AnswerChoice.YES, planB.observeSession(version, "DEMO-B-daily").first()?.current?.selection)
                assertTrue(answersC.observeProgress(version).first().isEmpty())
                assertTrue(planC.observeTrainingPresets(version).first().isEmpty())
                val sessionC = requireNotNull(planC.openToday(listOf(c), ReviewPlanOptions(20)))
                assertTrue(sessionC != "DEMO-B-daily")
                assertNull(planC.observeSession(version, "DEMO-B-daily").first())
                planC.select(sessionC, 0, c, AnswerChoice.NO)
                planC.check(sessionC, 0, c)
                assertEquals(StudyQuestionProgress(1, 0, false, false), answersC.observeProgress(version).first().getValue(id))
                assertEquals(StudyQuestionProgress(1, 1, true, true), answersB.observeProgress(version).first().getValue(id))

                val examB = RoomExamRepository(database)
                val examC = RoomExamRepository(database, LicenseCategory.C)
                val openB = demoSession("DEMO-B-open").copy(datasetVersion = version)
                val openC = openB.copy(id = "DEMO-C-open", category = LicenseCategory.C)
                assertTrue(examB.start(openB))
                assertTrue(examC.start(openC))
                assertEquals(openB, examB.activeSession.first())
                assertEquals(openC, examC.activeSession.first())
                assertEquals(1, examB.observeResults().first().single().session.score)
                assertTrue(examC.observeResults().first().isEmpty())
                assertNull(examC.observeSession("DEMO-B-ended").first())
            }
        } finally {
            appContext.deleteDatabase(name)
        }
    }

    @Test
    fun migrationFromEightAddsOnlySignTablesAndKeepsBothCategoryHistories() = runBlocking {
        val name = "zdajko-signs-migration-${UUID.randomUUID()}.db"
        val version = "DEMO-from-v2"
        val id = "DEMO-existing"
        try {
            withContext(Dispatchers.IO) {
                createLegacyDatabase(name, 8) { db ->
                    db.execSQL("INSERT INTO active_question_datasets VALUES ('B', '$version'), ('C', '$version')")
                    for (category in listOf("B", "C")) {
                        db.execSQL("INSERT INTO study_favorites (datasetVersion, questionId, category) VALUES ('$version', '$id', '$category')")
                        db.execSQL(
                            """INSERT INTO exam_attempts
                               (id, datasetVersion, category, bootId, startedAtElapsedMs, startedAtEpochMs, questionStartedAtElapsedMs, completion, completedAtEpochMs)
                               VALUES ('DEMO-$category-history', '$version', '$category', 'DEMO-boot', 0, 100000, 20000, 'COMPLETED', 120000)""",
                        )
                    }
                }
            }
            openDatabase(name).useDatabase { database ->
                assertEquals(1, database.questionDao().questionCount(version))
                for (category in listOf(LicenseCategory.B, LicenseCategory.C)) {
                    assertTrue(RoomStudyProgressRepository(database, category).observeProgress(version).first().getValue(id).isFavorite)
                    assertEquals("DEMO-${category.name}-history", RoomExamRepository(database, category).observeResults().first().single().session.id)
                }
                assertTrue(database.roadSignsDao().observeProgress().first().isEmpty())
                assertTrue(database.roadSignsDao().observeHistory().first().isEmpty())
            }
        } finally {
            appContext.deleteDatabase(name)
        }
    }

    private fun openDatabase(name: String) =
        Room.databaseBuilder(appContext, PrawkoDatabase::class.java, name)
            .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11)
            .build()

    private inline fun <T> PrawkoDatabase.useDatabase(block: (PrawkoDatabase) -> T): T =
        try {
            block(this)
        } finally {
            close()
        }

    private fun createLegacyDatabase(name: String, version: Int, populate: (SQLiteDatabase) -> Unit = {}) {
        val schema = InstrumentationRegistry.getInstrumentation().context.assets
            .open("pl.prawko.app.data.local.PrawkoDatabase/$version.json")
            .bufferedReader()
            .use { JSONObject(it.readText()).getJSONObject("database") }
        val file = appContext.getDatabasePath(name)
        file.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { database ->
            val entities = schema.getJSONArray("entities")
            for (index in 0 until entities.length()) {
                val entity = entities.getJSONObject(index)
                val table = entity.getString("tableName")
                database.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (item in 0 until indices.length()) {
                    database.execSQL(indices.getJSONObject(item).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setupQueries = schema.getJSONArray("setupQueries")
            for (index in 0 until setupQueries.length()) database.execSQL(setupQueries.getString(index))
            database.execSQL(
                """
                INSERT INTO question_datasets (version, source, sourceReference, selectedCategory)
                VALUES ('DEMO-from-v2', 'DEMO', 'DEMO — test migracji', 'B')
                """.trimIndent(),
            )
            database.execSQL(
                """
                INSERT INTO questions (datasetVersion, id, type, prompt, points, correctAnswer)
                VALUES ('DEMO-from-v2', 'DEMO-existing', 'BASIC', 'DEMO — zachowane pytanie', 1, 'YES')
                """.trimIndent(),
            )
            database.execSQL("INSERT INTO question_categories VALUES ('DEMO-from-v2', 'DEMO-existing', 'B')")
            populate(database)
            database.version = version
        }
    }

    private fun demoQuestion() = Question(
        id = "DEMO-study-01",
        datasetVersion = "DEMO-stage-2",
        category = LicenseCategory.B,
        prompt = "DEMO — treść szkoleniowa",
        points = 3,
        answers = QuestionAnswers.YesNo(correctIsYes = true),
    )

    private fun demoSession(id: String) = ExamSession(
        id = id,
        datasetVersion = "DEMO-stage-2",
        category = LicenseCategory.B,
        bootId = "DEMO-boot",
        startedAtElapsedMs = 1_000,
        startedAtEpochMs = 100_000,
        questionStartedAtElapsedMs = 1_000,
        questions = listOf(
            ExamQuestion("DEMO-question-01", QuestionType.BASIC, 3, AnswerChoice.YES),
            ExamQuestion("DEMO-question-02", QuestionType.SPECIALIST, 2, AnswerChoice.A),
        ),
    )
}
