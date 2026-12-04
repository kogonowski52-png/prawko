package pl.prawko.app.ui.theory

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import pl.prawko.app.data.local.PrawkoDatabase
import pl.prawko.app.data.media.LocalMediaRepository
import pl.prawko.app.data.signs.RoadSignsAssets
import pl.prawko.app.data.theory.TheoryContent
import pl.prawko.app.data.theory.TheoryFeature
import pl.prawko.app.data.theory.TheoryProgressRepository
import pl.prawko.app.domain.AnswerChoice
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionAnswers
import pl.prawko.app.domain.theory.theoryDigest
import pl.prawko.app.ui.study.StudyQuestion
import pl.prawko.app.ui.study.StudyQuestionState
import pl.prawko.app.ui.theme.PrawkoTheme

class TheoryLessonUiTest {
    @get:Rule val compose = createComposeRule()
    private val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets

    @Test
    fun opensPackagedLessonAndChecksKnowledgeUsingOnlyLocalAssets() {
        val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PrawkoDatabase::class.java).build()
        try {
            val feature = TheoryFeature(TheoryContent(assets::open, RoadSignsAssets(assets)), TheoryProgressRepository({ database }))
            compose.setContent {
                PrawkoTheme { TheoryLessonDestination(feature, LicenseCategory.B, "pierwszenstwo-01", onBack = {}) }
            }
            click("Rozpocznij lekcję")
            await("Ustąp pierwszeństwa").assertIsDisplayed()
            click("Dalej")
            await("Znak STOP").assertIsDisplayed()
            click("Dalej")
            await("Linia bezwzględnego zatrzymania").assertIsDisplayed()
            click("Przejdź do sprawdzianu")
            await("Sprawdzian wiedzy").assertIsDisplayed()
            reveal("Przed przekroczeniem linii P-12").performClick()
            reveal("Zatrzymać się i sprawdzić drogę").performClick()
            click("Sprawdź wynik")
            await("Lekcja ukończona").assertIsDisplayed()
            await("Poprawne odpowiedzi · 2 z 2").assertIsDisplayed()
        } finally {
            database.close()
        }
    }

    @Test
    fun studyRevealsMatchingExplanationOnlyAfterChecking() {
        val question = Question("42", "DEMO", LicenseCategory.B, "DEMO · Czy można wjechać?", 2, QuestionAnswers.YesNo(false))
        val content = TheoryContent({ path ->
            val data = when (path) {
                "theory/explanations.json" -> """{"schemaVersion":1,"version":"pl-pilot-2026-12-04","entries":[{
                    "questionId":"42","questionDigest":"${question.theoryDigest()}","status":"VERIFIED",
                    "body":"DEMO · uzasadnienie","rule":"DEMO · zasada",
                    "citation":{"source":"znaki-2019-2310","provision":"§ 17 ust. 1","checkedOn":"2026-12-04"}}]}"""
                "theory/topics-questions.json" -> """{"schemaVersion":1,"version":"pl-pilot-2026-12-04","entries":[]}"""
                else -> null
            }
            data?.byteInputStream() ?: assets.open(path)
        }, RoadSignsAssets(assets))
        val media = LocalMediaRepository(ApplicationProvider.getApplicationContext())
        compose.setContent {
            var checked by remember { mutableStateOf(false) }
            var selected by remember { mutableStateOf<AnswerChoice?>(null) }
            PrawkoTheme {
                StudyQuestion(question, StudyQuestionState(0, 1, selected, checked, checked, false, false, false, true, false),
                    media, {}, { selected = it }, { checked = true }, {}, {}, Modifier, theory = content)
            }
        }
        compose.onNodeWithText("Wyjaśnienie odpowiedzi").assertDoesNotExist()
        click("NIE")
        compose.onNodeWithText("Wyjaśnienie odpowiedzi").assertDoesNotExist()
        click("Sprawdź odpowiedź")
        await("Wyjaśnienie odpowiedzi").assertExists()
        await("Poprawna odpowiedź · NIE").assertExists()
        await("DEMO · uzasadnienie").assertExists()
    }

    private fun click(text: String) = await(text).performClick()

    private fun await(text: String) = compose.onNodeWithText(text).also {
        compose.waitUntil(conditionDescription = text, timeoutMillis = 60_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun reveal(text: String): androidx.compose.ui.test.SemanticsNodeInteraction {
        val target = compose.onNodeWithText(text)
        repeat(5) {
            if (target.isDisplayed()) return target
            compose.onNodeWithTag("theory-lesson").performTouchInput { swipeUp(startY = height * 0.74f, endY = height * 0.32f) }
        }
        return target.assertIsDisplayed()
    }
}
