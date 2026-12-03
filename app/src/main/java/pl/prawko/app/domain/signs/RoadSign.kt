package pl.prawko.app.domain.signs

import java.text.Normalizer
import java.util.Locale
import pl.prawko.app.domain.study.ReviewProgress
import pl.prawko.app.domain.study.ReviewStatus

internal enum class SignGroup(val title: String) {
    WARNING("Ostrzegawcze"),
    PROHIBITION("Zakazu"),
    MANDATORY("Nakazu"),
    INFORMATION("Informacyjne"),
    DIRECTION("Kierunku i miejscowości"),
    SUPPLEMENTARY("Uzupełniające"),
    RAILWAY("Przed przejazdami kolejowymi"),
    HORIZONTAL("Poziome"),
    PLATES("Tabliczki do znaków"),
    CYCLING_ADDITIONAL("Dodatkowe znaki dla rowerzystów"),
    TRAM_ADDITIONAL("Dodatkowe znaki dla tramwajów"),
    MILITARY_ADDITIONAL("Dodatkowe znaki dla pojazdów wojskowych"),
    LIGHTS("Sygnały świetlne"),
}

internal data class SignGraphic(
    val path: String,
    val sha256: String,
    val source: String,
    val basis: String,
    val rights: String,
    val visualDescription: String? = null,
)

internal data class SignCitation(val publication: String, val reference: String, val url: String)

internal data class SignClaim(val statement: String, val explanation: String)

internal data class SignExercises(
    val answerLabel: String,
    val distractorIds: List<String>,
    val trueClaim: SignClaim?,
    val falseClaim: SignClaim?,
)

internal data class RoadSign(
    val id: String,
    val code: String,
    val name: String,
    val group: SignGroup,
    val summary: String,
    val meaning: String,
    val conditions: String?,
    val relatedToCycling: Boolean,
    val citation: SignCitation,
    val graphic: SignGraphic,
    val exercises: SignExercises?,
)

internal data class RoadSignsCatalog(
    val version: String,
    val reviewedOn: String,
    val signs: List<RoadSign>,
    val isComplete: Boolean,
) {
    val byId = signs.associateBy(RoadSign::id)
    private val searchIndex = signs.associate { sign ->
        sign.id to normalizedSignText("${sign.code} ${sign.code.replace("-", "")} ${sign.name} ${sign.summary} ${sign.meaning} ${sign.conditions.orEmpty()}")
    }

    fun search(query: String, group: SignGroup? = null, cyclingOnly: Boolean = false): List<RoadSign> {
        val words = normalizedSignText(query.take(160)).split(' ').filter(String::isNotBlank)
        return signs.filter { sign ->
            (group == null || sign.group == group) && (!cyclingOnly || sign.relatedToCycling) &&
                words.all(searchIndex.getValue(sign.id)::contains)
        }
    }
}

internal fun normalizedSignText(text: String): String = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
    .replace("ł", "l")
    .replace(Diacritics, "")
    .replace(Separators, " ")
    .trim()

private val Diacritics = Regex("\\p{M}+")
private val Separators = Regex("[^\\p{L}\\p{N}]+")

internal data class SignProgress(
    val signId: String,
    val lastSeenAt: Long? = null,
    val favorite: Boolean = false,
    val review: ReviewProgress = ReviewProgress(),
) {
    fun status(day: Long): ReviewStatus = when {
        review.attempts == 0 && lastSeenAt != null -> ReviewStatus.LEARNING
        else -> review.status(day)
    }
}
