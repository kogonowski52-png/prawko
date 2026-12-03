package pl.prawko.app.domain.study

import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionType
import pl.prawko.app.domain.exam.ExamCompletion
import pl.prawko.app.domain.exam.ExamHistoryItem
import pl.prawko.app.domain.exam.ExamMode
import pl.prawko.app.domain.exam.ExamRules

internal data class ReviewTypeTotals(
    val type: QuestionType,
    private val counts: Map<ReviewStatus, Int>,
) {
    val total: Int get() = counts.values.sum()
    val due: Int get() = counts[ReviewStatus.DUE] ?: 0
    val mastered: Int get() = counts[ReviewStatus.MASTERED] ?: 0
    fun count(status: ReviewStatus) = counts[status] ?: 0
}

internal data class ReviewInsights(val byType: List<ReviewTypeTotals>, val attempts: Long, val correct: Long) {
    val total: Int get() = byType.sumOf { it.total }
    val answered: Int get() = total - count(ReviewStatus.NEW)
    val accuracy: Int? get() = if (attempts == 0L) null else (correct * 100 / attempts).toInt()
    fun count(status: ReviewStatus) = byType.sumOf { it.count(status) }
}

internal fun reviewInsights(
    questions: List<Question>,
    progress: Map<String, ReviewProgress>,
    day: Long,
): ReviewInsights {
    val counts = QuestionType.entries.associateWith { IntArray(ReviewStatus.entries.size) }
    var attempts = 0L
    var correct = 0L
    for (question in questions) {
        val work = progress[question.id]
        val status = work?.status(day) ?: ReviewStatus.NEW
        counts.getValue(question.type)[status.ordinal]++
        if (work != null) {
            attempts += work.attempts
            correct += work.correctAttempts
        }
    }
    val types = QuestionType.entries.map { type ->
        ReviewTypeTotals(type, ReviewStatus.entries.associateWith { counts.getValue(type)[it.ordinal] })
    }
    return ReviewInsights(types, attempts, correct)
}

internal data class PlannedDay(
    val day: Long,
    val planned: Int,
    val pendingReviews: Int,
    val session: ReviewSessionSummary? = null,
) {
    val solved: Int get() = session?.solved ?: 0
}

internal data class StudyPlan(
    val today: Long,
    val days: List<PlannedDay>,
    val insights: ReviewInsights,
    val earlierSession: ReviewSessionSummary?,
) {
    val daily: PlannedDay get() = days.first { it.day == today }
}

internal fun makeStudyPlan(
    questions: List<Question>,
    progress: Map<String, ReviewProgress>,
    records: StudyPlanRecords,
    insights: ReviewInsights,
    options: ReviewPlanOptions,
): StudyPlan {
    val sessions = records.sessions.associateBy { it.day }
    val projected = HashSet<String>()
    val days = (records.start..records.start + 6).map { day ->
        val session = sessions[day]
        when {
            session != null -> PlannedDay(day, session.total, session.pendingReviews, session)
            day < records.today -> PlannedDay(day, 0, 0)
            else -> {
                val candidates = pickReviews(questions, progress, day, options.count, projected, options.newPercent)
                candidates.forEach { projected += it.question.id }
                PlannedDay(day, candidates.size, candidates.count { it.kind != ReviewKind.NEW })
            }
        }
    }
    return StudyPlan(records.today, days, insights, records.sessions.firstOrNull { it.day < records.start && !it.completed })
}

internal const val MinimumWordAttempts = 3
internal const val MinimumStudiedQuestions = 20

internal data class ExamReadiness(
    val insights: ReviewInsights,
    val recent: List<ExamHistoryItem>,
    val passed: Int,
    val trendPoints: Int?,
    val learningScore: Int?,
)

internal fun examReadiness(insights: ReviewInsights, results: List<ExamHistoryItem>): ExamReadiness {
    val recent = results.asSequence()
        .filter { it.session.mode == ExamMode.WORD && (
            it.session.completion == ExamCompletion.COMPLETED || it.session.completion == ExamCompletion.TIME_EXPIRED
            ) }
        .take(6).toList().asReversed()
    val passed = recent.count { it.session.passed }
    val trend = if (recent.size >= 2) recent.last().session.score - recent.first().session.score else null
    val mastered = insights.count(ReviewStatus.MASTERED)
    val answered = insights.answered
    val due = insights.count(ReviewStatus.DUE)
    val score = if (recent.size >= MinimumWordAttempts && answered >= MinimumStudiedQuestions && insights.attempts > 0) {
        val examRate = recent.map { it.session.score }.average() / ExamRules.MAX_SCORE
        val studyRate = insights.correct.toDouble() / insights.attempts
        val masteryRate = mastered.toDouble() / insights.total
        val currentRate = (answered - due).toDouble() / answered
        (50 * examRate + 20 * studyRate + 20 * masteryRate + 10 * currentRate).toInt().coerceIn(0, 100)
    } else null
    return ExamReadiness(insights, recent, passed, trend, score)
}
