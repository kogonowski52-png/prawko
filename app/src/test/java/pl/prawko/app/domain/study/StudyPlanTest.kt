package pl.prawko.app.domain.study

import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.prawko.app.domain.AnswerChoice
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionAnswers
import pl.prawko.app.domain.QuestionType
import pl.prawko.app.domain.exam.ExamAnswer
import pl.prawko.app.domain.exam.ExamCompletion
import pl.prawko.app.domain.exam.ExamHistoryItem
import pl.prawko.app.domain.exam.ExamMode
import pl.prawko.app.domain.exam.ExamQuestion
import pl.prawko.app.domain.exam.ExamSession

class StudyPlanTest {
    @Test
    fun correctAnswersOnDifferentDaysExtendIntervalsUntilMastery() {
        var item = ReviewProgress()
        assertEquals(ReviewStatus.NEW, item.status(10))
        for (interval in listOf(1L, 3L, 7L, 14L, 14L)) {
            val day = maxOf(item.dueDay, 10)
            item = item.answer(true, day)
            assertEquals(day + interval, item.dueDay)
            assertEquals(ReviewStatus.DUE, item.status(item.dueDay))
            val expected = if (interval == 14L) ReviewStatus.MASTERED else ReviewStatus.LEARNING
            assertEquals(expected, item.status(item.dueDay - 1))
        }
        assertEquals(5, item.correctAttempts)
        assertEquals(4, item.streak)
    }

    @Test
    fun repeatedErrorsResetStreakAndTakePriorityWithoutStarvingNewQuestions() {
        val questions = List(8, ::question)
        val day = 25L
        var item = ReviewProgress()
        for (i in 0L..3L) item = item.answer(true, day - 8 + i)
        val twiceWrong = item.answer(false, day - 1).answer(false, day)
        assertEquals(2, twiceWrong.errors)
        assertEquals(0, twiceWrong.streak)
        assertEquals(day, twiceWrong.dueDay)
        val onceWrong = ReviewProgress().answer(false, day - 2)
        val reinforcement = ReviewProgress().answer(true, day - 4)
        val work = mapOf(questions[0].id to onceWrong, questions[1].id to twiceWrong, questions[2].id to reinforcement)
        val first = pickReviews(questions, work, day, 5)
        assertEquals(
            listOf(ReviewKind.REPEATED_MISTAKES, ReviewKind.MISTAKE, ReviewKind.NEW, ReviewKind.CONSOLIDATION, ReviewKind.NEW),
            first.map { it.kind },
        )
        assertEquals(first, pickReviews(questions, work, day, 5))
        assertEquals(first.size, first.map { it.question.id }.distinct().size)
        assertEquals(
            listOf(QuestionType.SPECIALIST, QuestionType.BASIC),
            first.filter { it.kind == ReviewKind.NEW }.map { it.question.type },
        )
    }

    @Test
    fun sameDayAndRolledBackClockDoNotInflateMasteryOrErasePractice() {
        val first = ReviewProgress().answer(true, 100)
        val second = first.answer(true, 100).answer(true, 99)
        assertEquals(3, second.correctAttempts)
        assertEquals(1, second.streak)
        assertEquals(101L, second.dueDay)
        assertEquals(100L, second.answeredDay)
        val failed = second.answer(false, 99)
        assertEquals(ReviewStatus.DUE, failed.status(99))
        assertEquals(101L, failed.answer(true, 99).dueDay)
        assertEquals(2, failed.answer(true, 99).answer(true, 101).streak)
    }

    @Test
    fun localCalendarDayChangesAcrossMidnightAndShortDay() {
        val zone = TimeZone.getTimeZone("Europe/Warsaw")
        // 2026-03-29 00:00 local, the day clocks move forward, and the next midnight.
        val start = 1_774_738_800_000L
        val next = start + 23 * 3_600_000L
        assertEquals(studyDay(start - 1, zone) + 1, studyDay(start, zone))
        assertEquals(studyDay(start, zone), studyDay(next - 1, zone))
        assertEquals(studyDay(start, zone) + 1, studyDay(next, zone))
    }

    @Test
    fun planShowsSevenDaysWithCompletedAndMissedDaysAndKeepsExistingSession() {
        val questions = List(100, ::question)
        val today = 53L
        val insights = reviewInsights(questions, emptyMap(), today)
        val done = ReviewSessionSummary("DEMO-done", 51, 20, 20, 20, 18, 12, 0)
        val current = ReviewSessionSummary("DEMO-active", today, 40, 4, 5, 3, 4, 8)
        val previous = ReviewSessionSummary("DEMO-earlier", 43, 20, 12, 12, 11, 12, 2)
        val records = StudyPlanRecords(50, today, listOf(previous, done, current))
        val plan = makeStudyPlan(questions, emptyMap(), records, insights, ReviewPlanOptions(StudyGoal.LIGHT.questionCount))

        assertEquals(50L..56L, plan.days.first().day..plan.days.last().day)
        assertEquals(7, plan.days.size)
        assertEquals(done, plan.days[1].session)
        assertEquals(0, plan.days[2].planned)
        assertEquals(40, plan.daily.planned)
        assertEquals(5, plan.daily.solved)
        assertEquals(previous, plan.earlierSession)
        assertEquals(listOf(20, 20, 20), plan.days.takeLast(3).map(PlannedDay::planned))
        assertEquals(57L, planStart(59, 50))
        assertEquals(49L, planStart(49, 50))
    }

    @Test
    fun planForecastsWhenAnUntouchedReviewBecomesDueAndAvoidsDoubleCountingNewQuestions() {
        val questions = List(3, ::question)
        val progress = mapOf(questions.first().id to ReviewProgress().answer(true, 100))
        val records = StudyPlanRecords(100, 100, emptyList())
        val insights = reviewInsights(questions, progress, 100)
        val plan = makeStudyPlan(questions, progress, records, insights, ReviewPlanOptions(StudyGoal.STANDARD.questionCount))
        assertEquals(listOf(2, 1, 0, 0, 0, 0, 0), plan.days.map(PlannedDay::planned))
        assertEquals(listOf(0, 1, 0, 0, 0, 0, 0), plan.days.map(PlannedDay::pendingReviews))
        assertEquals(2, insights.count(ReviewStatus.NEW))
        assertEquals(1, insights.count(ReviewStatus.LEARNING))
        assertEquals(0, insights.count(ReviewStatus.DUE))
    }

    @Test
    fun readinessRequiresStudyAndScoredWordHistoryAndReportsTrendFromRealScores() {
        val questions = List(28, ::question)
        val work = questions.take(20).associate { it.id to ReviewProgress().answer(true, 5) }
        val insights = reviewInsights(questions, work, 5)
        val results = listOf(
            result("DEMO-quick", 72, ExamMode.QUICK),
            result("DEMO-new", 72),
            result("DEMO-abandoned", 10, completion = ExamCompletion.ABANDONED),
            result("DEMO-middle", 69, completion = ExamCompletion.TIME_EXPIRED),
            result("DEMO-old", 60),
        )
        assertNull(examReadiness(insights, results.take(4)).learningScore)
        assertNull(examReadiness(reviewInsights(questions, emptyMap(), 5), results).learningScore)
        val ready = examReadiness(insights, results)
        assertEquals(listOf(60, 69, 72), ready.recent.map { it.session.score })
        assertEquals(2, ready.passed)
        assertEquals(12, ready.trendPoints)
        assertEquals(75, ready.learningScore)
        assertTrue(insights.answered >= MinimumStudiedQuestions)
    }

    private fun question(index: Int) = Question(
        id = "DEMO-$index",
        datasetVersion = "DEMO-studies",
        category = LicenseCategory.B,
        prompt = "DEMO — ćwiczenie nr $index",
        points = 1,
        answers = if (index % 2 == 0) QuestionAnswers.YesNo(true)
        else QuestionAnswers.MultipleChoice("DEMO A", "DEMO B", "DEMO C", QuestionAnswers.Choice.B),
    )

    private fun result(
        id: String,
        score: Int,
        mode: ExamMode = ExamMode.WORD,
        completion: ExamCompletion = ExamCompletion.COMPLETED,
    ): ExamHistoryItem {
        val questions = List(74) { ExamQuestion("DEMO-exam-$it", QuestionType.BASIC, 1, AnswerChoice.YES) }
        return ExamHistoryItem(
            ExamSession(
                id, "DEMO-studies", LicenseCategory.B, "DEMO-boot", 0, 0, 0, questions,
                answers = questions.take(score).map { ExamAnswer(it.questionId, AnswerChoice.YES) },
                mode = mode, completion = completion, completedAtEpochMs = 1,
            ),
            1,
        )
    }
}
