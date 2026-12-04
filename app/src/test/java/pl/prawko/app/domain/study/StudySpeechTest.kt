package pl.prawko.app.domain.study

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionAnswers

class StudySpeechTest {
    @Test
    fun speaksBothOptionsWithoutIdentifyingTheCorrectOne() {
        val question = Question("DEMO-1", "DEMO", LicenseCategory.B, "DEMO · Pytanie próbne?", 1, QuestionAnswers.YesNo(true))
        assertEquals("DEMO · Pytanie próbne?\nWybierz odpowiedź.\nTak. Nie.", question.studySpeechText())
        assertEquals(question.studySpeechText(), question.copy(answers = QuestionAnswers.YesNo(false)).studySpeechText())
    }

    @Test
    fun speaksSpecialistOptionsInOrder() {
        val options = QuestionAnswers.MultipleChoice("Pierwsza.", "Druga.", "Trzecia.", QuestionAnswers.Choice.B)
        val question = Question("DEMO-2", "DEMO", LicenseCategory.C, "DEMO · Pytanie specjalistyczne?", 2, options)
        assertEquals(
            "DEMO · Pytanie specjalistyczne?\nWybierz odpowiedź.\nOdpowiedź A. Pierwsza.\nOdpowiedź B. Druga.\nOdpowiedź C. Trzecia.\n",
            question.studySpeechText(),
        )
    }

    @Test
    fun splitsLongTextAtWordBoundariesWhenPossibleWithoutBreakingUnicode() {
        val text = "Krótkie zdanie. Drugie zdanie."
        assertEquals(listOf("Krótkie zdanie.", "Drugie zdanie."), splitStudySpeech(text, 16))
        val unicode = "ąń🚚🚙🚒źć"
        val parts = splitStudySpeech(unicode, 3)
        assertEquals(unicode, parts.joinToString(""))
        assertTrue(parts.all { it.length <= 3 })
        assertFalse(parts.any { it.last().isHighSurrogate() || it.first().isLowSurrogate() })
    }
}
