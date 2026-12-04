package pl.prawko.app.domain.study

import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionAnswers
import pl.prawko.app.domain.choices
import pl.prawko.app.domain.textFor

enum class StudySpeechRate(val speed: Float, val label: String) {
    SLOW(0.75f, "0,75×"),
    NORMAL(1f, "1×"),
    FAST(1.25f, "1,25×"),
    VERY_FAST(1.5f, "1,5×"),
}

data class StudySpeechSettings(
    val rate: StudySpeechRate = StudySpeechRate.NORMAL,
    val automatic: Boolean = false,
)

internal fun Question.studySpeechText(): String = buildString {
    append(prompt.trim())
    append("\nWybierz odpowiedź.\n")
    when (val options = answers) {
        is QuestionAnswers.YesNo -> append("Tak. Nie.")
        is QuestionAnswers.MultipleChoice -> options.choices.forEach { choice ->
            append("Odpowiedź ${choice.label}. ${options.textFor(choice)}\n")
        }
    }
}

internal fun splitStudySpeech(text: String, limit: Int): List<String> {
    require(limit >= 2)
    val parts = mutableListOf<String>()
    var start = 0
    while (text.length - start > limit) {
        var end = start + limit
        val space = text.lastIndexOfAny(charArrayOf(' ', '\n', '\t'), end)
        if (space > start) end = space
        if (text[end - 1].isHighSurrogate() && text[end].isLowSurrogate()) end--
        parts += text.substring(start, end).trim()
        start = end
    }
    parts += text.substring(start).trim()
    return parts.filter(String::isNotEmpty)
}
