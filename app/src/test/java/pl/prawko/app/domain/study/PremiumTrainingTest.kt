package pl.prawko.app.domain.study

import java.util.TimeZone
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionAnswers
import pl.prawko.app.domain.QuestionType

class PremiumTrainingTest {
    @Test
    fun advancedFiltersAndOrderingUseTheCatalogAndCurrentState() {
        val catalog = (1..9).map { question(it, it % 2 == 0) }
        val mastered = ReviewProgress().answer(true, 10).answer(true, 11).answer(true, 12).answer(true, 13)
        val progress = mapOf("2" to mastered, "4" to ReviewProgress().answer(false, 12))
        val options = TrainingOptions(5, QuestionType.BASIC, 3, ReviewStatus.MASTERED, false)
        assertEquals(listOf("2"), trainingQueue(catalog, progress, 14, options).map { it.question.id })
        assertEquals(emptyList<ReviewCandidate>(), trainingQueue(catalog, progress, 30, options))
        assertEquals(listOf("4"), trainingQueue(catalog, progress, 14, options.copy(points = null, status = ReviewStatus.DUE)).map { it.question.id })
        val sequential = trainingQueue(catalog, progress, 14, TrainingOptions(count = 3, randomOrder = false))
        val random = trainingQueue(catalog, progress, 14, TrainingOptions(count = 3), Random(7))
        assertEquals(listOf("1", "2", "3"), sequential.map { it.question.id })
        assertEquals(3, random.map { it.question.id }.distinct().size)
        assertTrue(sequential != random)
    }

    @Test
    fun customShareAppliesWhenBothPoolsHaveEnoughQuestionsAndAllowsDedicatedSessions() {
        val catalog = (1..40).map { question(it, it % 2 == 0) }
        val progress = catalog.take(20).associate { it.id to ReviewProgress().answer(false, 10) }
        assertEquals(5, pickReviews(catalog, progress, 11, 20, newPercent = 25).count { it.kind == ReviewKind.NEW })
        assertEquals(15, pickReviews(catalog, progress, 11, 20, newPercent = 75).count { it.kind == ReviewKind.NEW })
        assertTrue(pickReviews(catalog, progress, 11, 20, newPercent = 0).all { it.kind != ReviewKind.NEW })
        assertTrue(pickReviews(catalog, progress, 11, 20, newPercent = 100).all { it.kind == ReviewKind.NEW })
        assertTrue(pickReviews(catalog, emptyMap(), 11, 60, newPercent = 0).isEmpty())
    }

    @Test
    fun errorsSessionPrioritizesRealRepeatedMistakesAndExcludesUntouchedQuestions() {
        val catalog = (1..4).map { question(it, true) }
        val progress = mapOf(
            "1" to ReviewProgress().answer(false, 9),
            "2" to ReviewProgress().answer(false, 8).answer(false, 9),
            "3" to ReviewProgress().answer(false, 8).answer(true, 9),
        )
        assertEquals(listOf("2", "1", "3"), errorQueue(catalog, progress, 10).map { it.question.id })
    }

    @Test
    fun masteryHistoryReplaysIntervalsAndLapsesByDate() {
        val days = (10L..13L).map { answer("1", it, true) } + answer("1", 15L, false) +
            (14L..17L).map { answer("2", it, true) }
        val trend = masteryHistory(days, 18L, TimeZone.getTimeZone("UTC"))
        assertEquals(listOf(0, 0, 0, 1, 1, 0, 0, 1, 1), trend.map(MasteryDay::mastered))
        val expired = masteryHistory(days, 33L, TimeZone.getTimeZone("UTC"))
        assertEquals(1, expired.first().mastered)
        assertEquals(0, expired.last().mastered)
        assertTrue(masteryHistory(emptyList(), 33L).isEmpty())
    }

    private fun answer(id: String, day: Long, correct: Boolean) = PastStudyAnswer(id, correct, day * DayMillis)

    private fun question(index: Int, basic: Boolean) = Question(
        index.toString(), "DEMO-training", LicenseCategory.B, "DEMO · pytanie $index", index % 3 + 1,
        if (basic) QuestionAnswers.YesNo(true)
        else QuestionAnswers.MultipleChoice("DEMO A", "DEMO B", "DEMO C", QuestionAnswers.Choice.B),
    )
}
