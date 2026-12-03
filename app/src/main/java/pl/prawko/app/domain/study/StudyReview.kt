package pl.prawko.app.domain.study

import java.util.TimeZone
import kotlinx.coroutines.flow.Flow
import pl.prawko.app.domain.AnswerChoice
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionType

internal const val DayMillis = 86_400_000L

/** Calendar day relative to 1970-01-01. DST days count as one day. */
internal fun studyDay(epochMillis: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): Long =
    Math.floorDiv(epochMillis + zone.getOffset(epochMillis), DayMillis)

internal fun planStart(today: Long, firstSessionDay: Long?): Long =
    if (firstSessionDay == null || today < firstSessionDay) today
    else today - Math.floorMod(today - firstSessionDay, 7L)

enum class StudyGoal(val questionCount: Int) {
    LIGHT(20),
    STANDARD(40),
    INTENSIVE(60),
}

internal enum class ReviewStatus {
    NEW, LEARNING, DUE, MASTERED,
}

internal data class ReviewProgress(
    val attempts: Int = 0,
    val correctAttempts: Int = 0,
    val streak: Int = 0,
    val answeredDay: Long = 0,
    val dueDay: Long = 0,
) {
    val errors: Int get() = attempts - correctAttempts
    val needsPractice: Boolean get() = streak < Intervals.size

    fun answer(correct: Boolean, day: Long): ReviewProgress {
        val effectiveDay = if (attempts == 0) day else maxOf(day, answeredDay)
        val nextStreak = when {
            !correct -> 0
            streak == 0 -> 1
            effectiveDay == answeredDay -> streak
            else -> (streak + 1).coerceAtMost(Intervals.size)
        }
        return ReviewProgress(
            attempts + 1, correctAttempts + if (correct) 1 else 0,
            nextStreak, effectiveDay, effectiveDay + if (correct) Intervals[nextStreak - 1] else 0,
        )
    }

    fun status(day: Long): ReviewStatus = when {
        attempts == 0 -> ReviewStatus.NEW
        streak == 0 || dueDay <= day -> ReviewStatus.DUE
        needsPractice -> ReviewStatus.LEARNING
        else -> ReviewStatus.MASTERED
    }
}

private val Intervals = longArrayOf(1, 3, 7, 14)
private val NewReview = ReviewProgress()

internal enum class ReviewKind {
    NEW, MISTAKE, REPEATED_MISTAKES, CONSOLIDATION,
}

internal data class ReviewCandidate(val question: Question, val kind: ReviewKind)

internal fun pickReviews(
    questions: List<Question>,
    progress: Map<String, ReviewProgress>,
    day: Long,
    limit: Int,
    excluded: Set<String> = emptySet(),
    newPercent: Int? = null,
): List<ReviewCandidate> {
    val newQuestions = QuestionType.entries.associateWith { ArrayDeque<Question>() }
    val due = ArrayList<ReviewCandidate>()
    for (question in questions) {
        if (question.id in excluded) continue
        val work = progress[question.id] ?: NewReview
        when (work.status(day)) {
            ReviewStatus.NEW -> if (newPercent != 0) newQuestions.getValue(question.type).addLast(question)
            ReviewStatus.DUE -> if (newPercent != 100) due += ReviewCandidate(question, reviewKind(work))
            ReviewStatus.LEARNING, ReviewStatus.MASTERED -> Unit
        }
    }
    val reviews = ArrayDeque(due.sortedWith(compareBy<ReviewCandidate> {
        when (it.kind) {
            ReviewKind.REPEATED_MISTAKES -> 0
            ReviewKind.MISTAKE -> 1
            else -> 2
        }
    }.thenBy { progress.getValue(it.question.id).dueDay }
        .thenByDescending { progress.getValue(it.question.id).errors }
        .thenBy { it.question.id }))
    var newType = if (Math.floorMod(day, 2L) == 0L) QuestionType.BASIC else QuestionType.SPECIALIST
    return buildList {
        repeat(limit) {
            val preferNew = if (newPercent == null) it % 3 == 2
            else (it + 1) * newPercent / 100 > it * newPercent / 100
            if (!preferNew) {
                val review = reviews.removeFirstOrNull()
                if (review != null) {
                    add(review)
                    return@repeat
                }
            }
            val other = if (newType == QuestionType.BASIC) QuestionType.SPECIALIST else QuestionType.BASIC
            val new = newQuestions.getValue(newType).removeFirstOrNull()
                ?: newQuestions.getValue(other).removeFirstOrNull()
            if (new != null) {
                add(ReviewCandidate(new, ReviewKind.NEW))
                newType = if (new.type == QuestionType.BASIC) QuestionType.SPECIALIST else QuestionType.BASIC
            } else {
                add(reviews.removeFirstOrNull() ?: return@buildList)
            }
        }
    }
}

internal data class ReviewSessionSummary(
    val id: String,
    val day: Long,
    val total: Int,
    val position: Int,
    val solved: Int,
    val correct: Int,
    val repeatAgain: Int,
    val pendingReviews: Int,
) {
    val completed: Boolean get() = position == total
}

internal data class ReviewSessionQuestion(
    val position: Int,
    val questionId: String,
    val kind: ReviewKind,
    val selection: AnswerChoice?,
    val correct: Boolean?,
)

internal data class ReviewSession(
    val summary: ReviewSessionSummary,
    val current: ReviewSessionQuestion?,
    val requiresPremium: Boolean,
)

internal data class StudyPlanRecords(val start: Long, val today: Long, val sessions: List<ReviewSessionSummary>)

internal interface StudyReviewRepository {
    fun observeReviews(datasetVersion: String): Flow<Map<String, ReviewProgress>>
    fun observePlan(datasetVersion: String, today: Long): Flow<StudyPlanRecords>
    fun observeSession(datasetVersion: String, sessionId: String): Flow<ReviewSession?>
    fun observeFavorite(datasetVersion: String, questionId: String): Flow<Boolean>
    suspend fun openToday(questions: List<Question>, options: ReviewPlanOptions): String?
    suspend fun openTraining(questions: List<Question>, options: TrainingOptions): String?
    suspend fun openErrors(questions: List<Question>, count: Int): String?
    fun observeTrainingPresets(datasetVersion: String): Flow<List<TrainingPreset>>
    suspend fun savePreset(datasetVersion: String, preset: TrainingPreset)
    suspend fun deletePreset(datasetVersion: String, name: String)
    suspend fun analytics(questions: List<Question>): PremiumAnalytics
    suspend fun select(sessionId: String, position: Int, question: Question, choice: AnswerChoice)
    suspend fun check(sessionId: String, position: Int, question: Question)
    suspend fun advance(sessionId: String, position: Int)
}
