package pl.prawko.app.domain.signs

import kotlin.random.Random
import pl.prawko.app.domain.study.ReviewStatus

internal enum class SignQuizMode(val title: String, val description: String) {
    MEANING("Co oznacza ten znak?", "Rozpoznaj znaczenie na podstawie grafiki."),
    IMAGE("Wybierz właściwy znak", "Dopasuj grafikę do podanego znaczenia."),
    CLAIM("Prawda czy fałsz", "Oceń jedno twierdzenie o wyświetlonym znaku."),
    REVIEW("Powtórka błędów", "Przećwicz znaki, które sprawiły Ci trudność."),
}

internal data class SignQuizQuestion(
    val signId: String,
    val mode: SignQuizMode,
    val prompt: String,
    val options: List<String>,
    val correctIndex: Int,
    val explanation: String,
    val selection: Int? = null,
    val checked: Boolean = false,
) {
    val isCorrect get() = checked && selection == correctIndex
}

internal data class SignQuiz(
    val id: String,
    val version: String,
    val mode: SignQuizMode,
    val group: SignGroup?,
    val startedAt: Long,
    val completedAt: Long?,
    val position: Int,
    val questions: List<SignQuizQuestion>,
) {
    val current get() = questions.getOrNull(position)
    val correct get() = questions.count(SignQuizQuestion::isCorrect)
    val mistakes get() = questions.filter { it.checked && !it.isCorrect }.map { it.signId }
}

internal data class SignQuizSummary(
    val id: String,
    val mode: SignQuizMode,
    val completedAt: Long,
    val questionCount: Int,
    val correct: Int,
)

internal class SignQuizGenerator(private val catalog: RoadSignsCatalog) {
    private val byId = catalog.byId

    fun eligible(mode: SignQuizMode, candidates: List<RoadSign>): List<RoadSign> = candidates.filter { sign ->
        when (mode) {
            SignQuizMode.MEANING, SignQuizMode.IMAGE -> alternatives(sign).size >= 3
            SignQuizMode.CLAIM -> sign.exercises?.trueClaim != null && sign.exercises.falseClaim != null
            SignQuizMode.REVIEW -> alternatives(sign).size >= 3 || sign.exercises?.let { it.trueClaim != null && it.falseClaim != null } == true
        }
    }

    fun generate(
        mode: SignQuizMode,
        candidates: List<RoadSign>,
        length: Int,
        random: Random = Random.Default,
    ): List<SignQuizQuestion> {
        val available = eligible(mode, candidates.distinctBy(RoadSign::id))
        require(length in 1..available.size) { "Too few verified sign exercises" }
        return available.shuffled(random).take(length).map { sign ->
            val concrete = when (mode) {
                SignQuizMode.REVIEW -> if (alternatives(sign).size >= 3) SignQuizMode.MEANING else SignQuizMode.CLAIM
                else -> mode
            }
            if (concrete == SignQuizMode.CLAIM) claimQuestion(sign, random) else matchingQuestion(sign, concrete, random)
        }
    }

    private fun alternatives(sign: RoadSign): List<RoadSign> = sign.exercises?.distractorIds.orEmpty().mapNotNull(byId::get)

    private fun matchingQuestion(sign: RoadSign, mode: SignQuizMode, random: Random): SignQuizQuestion {
        val choices = (alternatives(sign).shuffled(random).take(3) + sign).shuffled(random)
        val labels = if (mode == SignQuizMode.IMAGE) choices.map(RoadSign::id)
        else choices.map { requireNotNull(it.exercises).answerLabel }
        return SignQuizQuestion(
            sign.id, mode,
            if (mode == SignQuizMode.IMAGE) requireNotNull(sign.exercises).answerLabel else SignQuizMode.MEANING.title,
            labels, choices.indexOf(sign), sign.meaning,
        )
    }

    private fun claimQuestion(sign: RoadSign, random: Random): SignQuizQuestion {
        val exercises = requireNotNull(sign.exercises)
        val isTrue = random.nextBoolean()
        val claim = requireNotNull(if (isTrue) exercises.trueClaim else exercises.falseClaim)
        return SignQuizQuestion(sign.id, SignQuizMode.CLAIM, claim.statement, listOf("Prawda", "Fałsz"), if (isTrue) 0 else 1, claim.explanation)
    }
}

internal fun RoadSignsCatalog.signsToReview(
    progress: Map<String, SignProgress>, day: Long, mistakesOnly: Boolean,
): List<RoadSign> = signs.filter { sign ->
    val record = progress[sign.id] ?: return@filter false
    val due = record.review.status(day) == ReviewStatus.DUE
    if (mistakesOnly) record.review.errors > 0 && (due || record.review.needsPractice) else due
}
