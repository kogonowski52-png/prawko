package pl.prawko.app.domain.study

import kotlin.random.Random
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionType

const val MaxStudyQuestions = 120

data class PremiumPlanSettings(
    val enabled: Boolean = false,
    val count: Int = 40,
    val newPercent: Int = 50,
) {
    init {
        require(count in 1..MaxStudyQuestions)
        require(newPercent in 0..100)
    }
}

internal data class ReviewPlanOptions(val count: Int, val newPercent: Int? = null)

internal data class TrainingOptions(
    val count: Int = 20,
    val type: QuestionType? = null,
    val points: Int? = null,
    val status: ReviewStatus? = null,
    val randomOrder: Boolean = true,
) {
    init {
        require(count in 1..MaxStudyQuestions)
        require(points == null || points in 1..3)
    }

    fun matches(question: Question, work: ReviewProgress?, day: Long): Boolean =
        (type == null || question.type == type) &&
            (points == null || question.points == points) &&
            (status == null || (work?.status(day) ?: ReviewStatus.NEW) == status)
}

internal data class TrainingPreset(val name: String, val options: TrainingOptions)

internal fun trainingQueue(
    questions: List<Question>,
    progress: Map<String, ReviewProgress>,
    day: Long,
    options: TrainingOptions,
    random: Random = Random.Default,
): List<ReviewCandidate> {
    val matches = questions.filter { options.matches(it, progress[it.id], day) }
    val ordered = if (options.randomOrder) matches.shuffled(random) else matches
    return ordered.take(options.count).map { ReviewCandidate(it, reviewKind(progress[it.id])) }
}

internal fun errorQueue(
    questions: List<Question>,
    progress: Map<String, ReviewProgress>,
    count: Int,
): List<ReviewCandidate> = questions.asSequence()
    .filter { (progress[it.id]?.errors ?: 0) > 0 }
    .sortedWith(compareByDescending<Question> { progress.getValue(it.id).streak == 0 }
        .thenByDescending { progress.getValue(it.id).errors }.thenBy { it.id })
    .take(count)
    .map { question ->
        ReviewCandidate(question, if (progress.getValue(question.id).errors > 1) ReviewKind.REPEATED_MISTAKES else ReviewKind.MISTAKE)
    }.toList()

internal fun reviewKind(progress: ReviewProgress?): ReviewKind = when {
    progress == null || progress.attempts == 0 -> ReviewKind.NEW
    progress.streak == 0 && progress.errors > 1 -> ReviewKind.REPEATED_MISTAKES
    progress.streak == 0 -> ReviewKind.MISTAKE
    else -> ReviewKind.CONSOLIDATION
}
