package pl.prawko.app.domain.theory

import java.security.MessageDigest
import java.time.LocalDate
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionAnswers
import pl.prawko.app.domain.QuestionMediaRole
import pl.prawko.app.domain.correctChoice

internal enum class TheoryReview { VERIFIED, REVIEW_REQUIRED }
internal enum class TheorySectionKind { CONCEPT, RULE, SITUATION }

internal data class TheorySource(val title: String, val url: String)
internal data class TheoryCitation(val source: TheorySource, val provision: String, val checkedOn: LocalDate)
internal data class TheoryFigure(val signId: String, val caption: String)

internal data class TheoryLessonSummary(
    val id: String,
    val title: String,
    val intro: String,
    val revision: Int,
    val review: TheoryReview,
)

internal data class TheoryTopic(
    val id: String,
    val title: String,
    val description: String,
    val categories: Set<LicenseCategory>,
    val lessons: List<TheoryLessonSummary>,
)

internal data class TheoryIndex(val version: String, val sources: Map<String, TheorySource>, val topics: List<TheoryTopic>) {
    fun topicsFor(category: LicenseCategory) = topics.filter { category in it.categories }
}

internal data class TheorySection(val kind: TheorySectionKind, val title: String, val body: String, val figure: TheoryFigure?)
internal data class TheoryCheck(
    val prompt: String,
    val options: List<String>,
    val answer: Int,
    val section: Int,
    val feedback: String,
)

internal data class TheoryLesson(
    val summary: TheoryLessonSummary,
    val citation: TheoryCitation,
    val sections: List<TheorySection>,
    val checks: List<TheoryCheck>,
) {
    val quizStep: Int get() = sections.size + 1
    fun score(selections: List<Int>): Int = checks.zip(selections).count { (check, choice) -> check.answer == choice }
}

internal data class TheoryExplanation(val body: String, val rule: String, val citation: TheoryCitation, val figure: TheoryFigure?)
internal data class ReviewedQuestionMaterial<T>(val digest: String, val review: TheoryReview, val value: T)

internal class TheoryQuestionMaterials(
    private val explanations: Map<String, ReviewedQuestionMaterial<TheoryExplanation>>,
    private val mappings: Map<String, ReviewedQuestionMaterial<Set<String>>>,
) {
    fun explanation(question: Question): TheoryExplanation? = explanations[question.id]?.verifiedFor(question)

    fun questionIds(topic: TheoryTopic, category: LicenseCategory, questions: List<Question>): Set<String> =
        if (category !in topic.categories) emptySet() else questions.asSequence()
            .filter { category.name in it.categories }
            .filter { question -> mappings[question.id]?.verifiedFor(question)?.contains(topic.id) == true }
            .map(Question::id)
            .toSet()
}

private fun <T> ReviewedQuestionMaterial<T>.verifiedFor(question: Question): T? =
    value.takeIf { review == TheoryReview.VERIFIED && digest == question.theoryDigest() }

// The publishing tool uses the same length-prefixed UTF-8 fields, independent of media conversion or catalog version.
internal fun Question.theoryDigest(): String {
    val choices = (answers as? QuestionAnswers.MultipleChoice)?.let { listOf(it.optionA, it.optionB, it.optionC) }
        ?: listOf("", "", "")
    val mediaName = mediaReferences.firstOrNull { it.role == QuestionMediaRole.QUESTION }?.originalName.orEmpty()
    val digest = MessageDigest.getInstance("SHA-256")
    (listOf(id, prompt, type.name, points.toString(), answers.correctChoice.name) + choices + mediaName).forEach { field ->
        val bytes = field.toByteArray(Charsets.UTF_8)
        digest.update("${bytes.size}:".toByteArray(Charsets.US_ASCII))
        digest.update(bytes)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
