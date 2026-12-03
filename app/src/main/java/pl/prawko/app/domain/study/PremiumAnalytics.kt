package pl.prawko.app.domain.study

import java.util.TimeZone
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionType

internal data class PastStudyAnswer(val questionId: String, val correct: Boolean, val answeredAtEpochMs: Long)
internal data class MasteryDay(val day: Long, val mastered: Int)
internal data class AccuracyByType(val type: QuestionType, val attempts: Long, val correct: Long)
internal data class FrequentMistake(val question: Question, val attempts: Int, val errors: Int)

internal data class PremiumAnalytics(
    val mastery: List<MasteryDay>,
    val accuracy: List<AccuracyByType>,
    val mistakes: List<FrequentMistake>,
    val recentSessions: List<ReviewSessionSummary>,
    val due: Int,
)

internal fun buildPremiumAnalytics(
    questions: List<Question>,
    progress: Map<String, ReviewProgress>,
    answers: List<PastStudyAnswer>,
    sessions: List<ReviewSessionSummary>,
    today: Long,
): PremiumAnalytics {
    val byType = QuestionType.entries.associateWith { LongArray(2) }
    var due = 0
    val mistakes = questions.mapNotNull { question ->
        val work = progress[question.id] ?: return@mapNotNull null
        val totals = byType.getValue(question.type)
        totals[0] += work.attempts.toLong()
        totals[1] += work.correctAttempts.toLong()
        if (work.status(today) == ReviewStatus.DUE) due++
        if (work.errors > 0) FrequentMistake(question, work.attempts, work.errors) else null
    }.sortedWith(compareByDescending<FrequentMistake> { it.errors }.thenBy { it.question.id })
    val ids = questions.mapTo(hashSetOf(), Question::id)
    return PremiumAnalytics(
        masteryHistory(answers.filter { it.questionId in ids }, today),
        byType.map { (type, totals) -> AccuracyByType(type, totals[0], totals[1]) },
        mistakes.take(8), sessions, due,
    )
}

/** Replays each question once, using the same clock policy and intervals as the live planner. */
internal fun masteryHistory(answers: List<PastStudyAnswer>, today: Long, zone: TimeZone = TimeZone.getDefault()): List<MasteryDay> {
    if (answers.isEmpty()) return emptyList()
    val first = today - 13
    val changes = IntArray(15)
    var question: String? = null
    var work = ReviewProgress()
    var oldestAnswer = today

    fun addInterval(end: Long) {
        if (work.needsPractice) return
        val from = maxOf(first, work.answeredDay)
        val until = minOf(end, work.dueDay, today + 1)
        if (from >= until) return
        changes[(from - first).toInt()]++
        changes[(until - first).toInt()]--
    }

    for (answer in answers) {
        val day = studyDay(answer.answeredAtEpochMs, zone)
        if (question != answer.questionId) {
            addInterval(today + 1)
            question = answer.questionId
            work = ReviewProgress()
        }
        oldestAnswer = minOf(oldestAnswer, day)
        addInterval(maxOf(day, work.answeredDay))
        work = work.answer(answer.correct, day)
    }
    addInterval(today + 1)

    var count = 0
    return (first..today).mapNotNull { day ->
        count += changes[(day - first).toInt()]
        MasteryDay(day, count).takeIf { day >= oldestAnswer }
    }
}
