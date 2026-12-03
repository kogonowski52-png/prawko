package pl.prawko.app.domain.signs

import java.io.File
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test
import pl.prawko.app.data.signs.readRoadSigns
import pl.prawko.app.domain.study.ReviewProgress
import pl.prawko.app.domain.study.ReviewStatus

class RoadSignsTest {
    private val source = "https://eli.gov.pl/eli/DU/2026/133/ogl"
    private val codes = (991..995).map { "ZZ-$it" }

    @Test
    fun officiallyPackagedSignsIncludeAmendmentsAndSupportEveryQuizMode() {
        val catalog = readRoadSigns(File("src/main/assets/road-signs/catalog.json").inputStream())
        assertTrue(catalog.isComplete)
        assertEquals(380, catalog.signs.size)
        assertEquals(380, catalog.signs.map { it.graphic.sha256 }.toSet().size)
        assertEquals(SignGroup.entries.toSet(), catalog.signs.map(RoadSign::group).toSet())
        assertTrue(catalog.signs.all { !it.graphic.visualDescription.isNullOrBlank() })
        assertTrue(catalog.byId.keys.containsAll(listOf("E-1c", "E-20a", "F-23", "F-24", "SB", "STK")))
        assertFalse(catalog.byId.keys.any { it in setOf("E-1b", "E-2c", "E-14a", "E-15e") })
        assertEquals("zły kierunek", catalog.search("F24", SignGroup.SUPPLEMENTARY).single().name)
        assertTrue(catalog.byId.getValue("P-3").meaning.contains("na jezdni dwukierunkowej"))

        val generator = SignQuizGenerator(catalog)
        for (mode in SignQuizMode.entries) {
            val candidates = if (mode == SignQuizMode.REVIEW) catalog.signs.take(40) else catalog.signs
            val questions = generator.generate(mode, candidates, length = 40, random = Random(18))
            assertEquals(40, questions.map(SignQuizQuestion::signId).toSet().size)
            assertTrue(questions.all { it.options.size == if (it.mode == SignQuizMode.CLAIM) 2 else 4 })
        }
    }

    @Test
    fun searchesPolishNamesAndMeaningsAndCombinesGroupFiltersOffline() {
        val catalog = catalog()
        assertEquals(codes[0], catalog.search("zz991").single().id)
        assertEquals(codes, catalog.search("zolc").map(RoadSign::id))
        assertEquals(codes, catalog.search("bledna plansza").map(RoadSign::id))
        assertEquals(codes.take(2), catalog.search("żółć", SignGroup.WARNING).map(RoadSign::id))
        assertEquals(codes.get(1), catalog.search("zolc", SignGroup.WARNING, cyclingOnly = true).single().id)
        assertTrue(catalog.search("nieznana nazwa").isEmpty())
    }

    @Test
    fun buildsFourFormatsWithUniqueQuestionsAndUnambiguousScoring() {
        val catalog = catalog()
        val generator = SignQuizGenerator(catalog)
        for (mode in SignQuizMode.entries) {
            val questions = generator.generate(mode, catalog.signs, codes.size, Random(5))
            assertEquals(codes.toSet(), questions.map(SignQuizQuestion::signId).toSet())
            for (question in questions) {
                assertFalse(question.copy(selection = question.correctIndex).isCorrect)
                assertTrue(question.copy(selection = question.correctIndex, checked = true).isCorrect)
                assertFalse(question.copy(selection = (question.correctIndex + 1) % question.options.size, checked = true).isCorrect)
                assertEquals(question.options.size, question.options.distinct().size)
                assertTrue(question.explanation.startsWith("DEMO"))
                when (question.mode) {
                    SignQuizMode.MEANING -> assertEquals(catalog.byId.getValue(question.signId).exercises?.answerLabel, question.options[question.correctIndex])
                    SignQuizMode.IMAGE -> assertEquals(question.signId, question.options[question.correctIndex])
                    SignQuizMode.CLAIM -> assertEquals(if (question.prompt.contains("poprawne")) "Prawda" else "Fałsz", question.options[question.correctIndex])
                    SignQuizMode.REVIEW -> fail("Review must use a concrete question format")
                }
            }
        }
        assertThrows(IllegalArgumentException::class.java) { generator.generate(SignQuizMode.IMAGE, catalog.signs.take(2), 3) }
        assertEquals(2, generator.eligible(SignQuizMode.IMAGE, catalog.search("", SignGroup.WARNING)).size)
    }

    @Test
    fun selectsRecentMistakesAndSharesReviewIntervalsViaStudyProgress() {
        val seen = SignProgress(codes[0], 1L)
        val missed = SignProgress(codes[1], review = ReviewProgress().answer(false, 10))
        val practiced = SignProgress(codes[2], review = ReviewProgress().answer(true, 10))
        val records = listOf(seen, missed, practiced).associateBy(SignProgress::signId)
        assertEquals(ReviewStatus.NEW, SignProgress(codes[4]).status(10))
        assertEquals(ReviewStatus.LEARNING, seen.status(10))
        assertEquals(ReviewStatus.DUE, missed.status(10))
        assertEquals(ReviewStatus.LEARNING, practiced.status(10))
        assertEquals(listOf(codes[1]), catalog().signsToReview(records, day = 12, mistakesOnly = true).map(RoadSign::id))
        assertEquals(listOf(codes[1], codes[2]), catalog().signsToReview(records, day = 12, mistakesOnly = false).map(RoadSign::id))
        var known = ReviewProgress()
        for (day in listOf(10L, 11L, 14L, 21L)) known = known.answer(true, day)
        assertEquals(ReviewStatus.MASTERED, SignProgress(codes[3], review = known).status(22))
        assertEquals(ReviewStatus.DUE, SignProgress(codes[3], review = known.answer(false, 23)).status(23))
    }

    @Test
    fun refusesDuplicatesUnreviewedEntriesUntrustedOriginsAndBrokenDistractors() {
        val raw = fixture()
        assertFalse(readRoadSigns(raw.byteInputStream()).isComplete)
        for (broken in listOf(
            raw.replace(codes[4], codes[0]), raw.replace("VERIFIED", "DRAFT"), raw.replace(source, "https://example.test/znaki"),
            raw.replace("\"${codes[4]}\"]", "\"ZZ-999\"]"), raw.replace("\"complete\":false", "\"complete\":true"),
        )) assertThrows(RuntimeException::class.java) { readRoadSigns(broken.byteInputStream()) }
    }

    private fun catalog() = readRoadSigns(fixture().byteInputStream())

    private fun fixture(): String = """{"schemaVersion":1,"version":"fixture","reviewedOn":"2026-01-01","complete":false,"signs":[
        ${codes.mapIndexed { index, code ->
            val hash = ('1' + index).toString().repeat(64)
            val alternatives = codes.filter { it != code }.joinToString(",") { "\"$it\"" }
            """{"id":"$code","code":"$code","verification":"VERIFIED","group":"${if (index < 2) "WARNING" else "INFORMATION"}",
            "name":"DEMO Żółć $index","summary":"DEMO skrót","meaning":"DEMO błędna plansza $index","conditions":null,"relatedToCycling":${index % 2 == 1},
            "graphic":{"path":"images/$hash.png","sha256":"$hash","source":"$source","basis":"PL_ART_4_OFFICIAL_SIGN","rights":"DEMO fixtura"},
            "citation":{"publication":"DEMO fixtura","reference":"Test","url":"$source"},
            "exercises":{"answerLabel":"DEMO opis $index","distractors":[$alternatives],
            "trueClaim":{"statement":"DEMO poprawne $index","explanation":"DEMO wyjaśnienie"},
            "falseClaim":{"statement":"DEMO niezgodne $index","explanation":"DEMO wyjaśnienie"}}}"""
        }.joinToString(",")}] }"""
}
