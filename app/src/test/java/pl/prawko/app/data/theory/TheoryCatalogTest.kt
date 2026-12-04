package pl.prawko.app.data.theory

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionAnswers
import pl.prawko.app.domain.QuestionMediaReference
import pl.prawko.app.domain.QuestionMediaRole
import pl.prawko.app.domain.theory.TheoryReview
import pl.prawko.app.domain.theory.theoryDigest

class TheoryCatalogTest {
    private val directory = File("src/main/assets/theory")
    private val manifest = File(directory, "lessons.json").readText()
    private val index = readTheoryIndex(manifest.reader())

    @Test
    fun loadsPilotLessonsAndKeepsUnverifiedTopicsAndCategoriesSeparate() {
        assertEquals(16, index.topics.size)
        val entries = index.topics.flatMap { it.lessons }
        val verified = entries.filter { it.review == TheoryReview.VERIFIED }
        assertEquals(8, verified.size)
        assertEquals(8, entries.size - verified.size)
        assertTrue(index.topicsFor(LicenseCategory.C1).any { it.id == "ciezarowe" })
        assertFalse(index.topicsFor(LicenseCategory.B).any { it.id == "ciezarowe" })
        assertTrue(index.topicsFor(LicenseCategory.T).any { it.id == "ciagniki" })
        verified.forEach { summary ->
            val lesson = readTheoryLesson(File(directory, "lessons/${summary.id}.json").reader(), index, summary)
            assertEquals(lesson.checks.size, lesson.score(lesson.checks.map { it.answer }))
            assertEquals(0, lesson.score(List(lesson.checks.size) { -1 }))
        }
    }

    @Test
    fun rejectsInvalidSourceCitationAndPackVersion() {
        assertThrows(IllegalArgumentException::class.java) {
            readTheoryIndex(manifest.replace("https://eli.gov.pl/", "https://example.test/").reader())
        }
        val summary = index.topics.first().lessons.first()
        val body = File(directory, "lessons/${summary.id}.json").readText()
        assertThrows(IllegalArgumentException::class.java) {
            readTheoryLesson(body.replace("§ 17", "Strona 17").reader(), index, summary)
        }
        assertThrows(IllegalArgumentException::class.java) {
            readTheoryQuestionMaterials(envelope("[]", "inna-wersja").reader(), envelope("[]").reader(), index)
        }
    }

    @Test
    fun materialNeedsAnApprovedMatchingQuestionAndMappingUsesBothTopicAndCategory() {
        val question = Question("42", "DEMO", LicenseCategory.B, "DEMO · Czy można wjechać?", 2, QuestionAnswers.YesNo(false),
            mediaReferences = listOf(QuestionMediaReference(QuestionMediaRole.QUESTION, "DEMO-żółty.jpg", null, null)),
            categories = setOf("B", "C"))
        val digest = question.theoryDigest()
        assertEquals("f81613a3b28f33d2f35e045894396cdfb7bc49e47e1decfaeaf0d72ab88dc2db", digest)
        assertNotEquals(digest, question.copy(answers = QuestionAnswers.YesNo(true)).theoryDigest())
        val entry = """{"questionId":"42","questionDigest":"$digest","status":"VERIFIED",
            "citation":{"source":"znaki-2019-2310","provision":"§ 17 ust. 1","checkedOn":"2026-12-04"},
            "body":"DEMO · przykładowe uzasadnienie","rule":"DEMO · reguła","topics":["podstawy","znaki"]}"""
        val materials = readTheoryQuestionMaterials(envelope("[$entry]").reader(), envelope("[$entry]").reader(), index)
        assertEquals("DEMO · reguła", materials.explanation(question)?.rule)
        assertNull(materials.explanation(question.copy(prompt = "DEMO · inna treść")))
        assertNull(materials.explanation(question.copy(id = "43")))
        val basics = index.topics.single { it.id == "podstawy" }
        val signs = index.topics.single { it.id == "znaki" }
        assertEquals(setOf("42"), materials.questionIds(basics, LicenseCategory.B, listOf(question)))
        assertEquals(setOf("42"), materials.questionIds(signs, LicenseCategory.C, listOf(question)))
        assertTrue(materials.questionIds(signs, LicenseCategory.T, listOf(question)).isEmpty())
        assertTrue(materials.questionIds(index.topics.single { it.id == "skrzyzowania" }, LicenseCategory.B, listOf(question)).isEmpty())

        val pending = envelope("[$entry]").replace("VERIFIED", "REVIEW_REQUIRED")
        val withheld = readTheoryQuestionMaterials(pending.reader(), pending.reader(), index)
        assertNull(withheld.explanation(question))
        assertTrue(withheld.questionIds(basics, LicenseCategory.B, listOf(question)).isEmpty())
    }

    private fun envelope(entries: String, version: String = index.version) =
        """{"schemaVersion":1,"version":"$version","entries":$entries}"""
}
