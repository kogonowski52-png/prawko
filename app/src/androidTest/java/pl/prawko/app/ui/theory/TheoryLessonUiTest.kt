package pl.prawko.app.ui.theory

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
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
import pl.prawko.app.domain.theory.TheoryFigure
import pl.prawko.app.domain.theory.theoryDigest
import pl.prawko.app.ui.components.CatalogModeBanner
import pl.prawko.app.ui.study.StudyQuestion
import pl.prawko.app.ui.study.StudyQuestionState
import pl.prawko.app.ui.study.captureStudyScreenshot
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
        val question = Question("42", "DEMO", LicenseCategory.B,
            "Na przejeździe kolejowym miga czerwone światło. Czy możesz wjechać za sygnalizator?", 3, QuestionAnswers.YesNo(false))
        val content = TheoryContent({ path ->
            val data = when (path) {
                "theory/explanations.json" -> """{"schemaVersion":1,"version":"pl-pilot-2026-12-04-2","entries":[{
                    "questionId":"42","questionDigest":"${question.theoryDigest()}","status":"VERIFIED",
                    "body":"Migające czerwone światło zakazuje wjazdu za sygnalizator. Krzyż św. Andrzeja wskazuje miejsce zatrzymania na przejeździe bez zapór i półzapór w związku z ruchem pojazdów szynowych.",
                    "rule":"Migające czerwone światło oznacza zakaz wjazdu za sygnalizator.",
                    "figure":{"signId":"G-3","caption":"Krzyż św. Andrzeja przy przejeździe jednotorowym"},
                    "citation":{"source":"znaki-2019-2310","provision":"§ 78 ust. 5 i § 98 ust. 5","checkedOn":"2026-12-04"}}]}"""
                "theory/topics-questions.json" -> """{"schemaVersion":1,"version":"pl-pilot-2026-12-04-2","entries":[]}"""
                else -> null
            }
            data?.byteInputStream() ?: assets.open(path)
        }, RoadSignsAssets(assets))
        val figure = runBlocking { content.illustration(TheoryFigure("G-3", "Krzyż św. Andrzeja przy przejeździe jednotorowym")) }
        assertTrue(figure.width > 0)
        val media = LocalMediaRepository(ApplicationProvider.getApplicationContext())
        compose.setContent {
            var checked by remember { mutableStateOf(false) }
            var selected by remember { mutableStateOf<AnswerChoice?>(null) }
            PrawkoTheme {
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    CatalogModeBanner("ZDAJKO QA · Pytanie DEMO")
                    StudyQuestion(question, StudyQuestionState(0, 1, selected, checked, checked, false, false, false, true, false),
                        media, {}, { selected = it }, { checked = true }, {}, {}, Modifier.weight(1f), theory = content)
                }
            }
        }
        compose.onNodeWithText("Dlaczego taka odpowiedź?").assertDoesNotExist()
        click("NIE")
        compose.onNodeWithText("Dlaczego taka odpowiedź?").assertDoesNotExist()
        click("Sprawdź odpowiedź")
        compose.onNodeWithText("Wyjaśnienie odpowiedzi").assertDoesNotExist()
        await("Dlaczego taka odpowiedź?").performScrollTo().performClick()
        await("Wyjaśnienie odpowiedzi").assertExists()
        await("Poprawna odpowiedź · NIE").assertExists()
        await("Migające czerwone światło zakazuje wjazdu za sygnalizator.", substring = true).assertExists()
        await("Krzyż św. Andrzeja przy przejeździe jednotorowym").performScrollTo().assertIsDisplayed()
        await("Podstawa prawna").performScrollTo().assertIsDisplayed()
        compose.captureStudyScreenshot("wyjasnienie")
    }

    @Test
    fun uncheckedEditorialContentIsNotShownAsAdvice() {
        val question = Question("DEMO-18", "DEMO", LicenseCategory.B, "DEMO · Czy można wjechać?", 2, QuestionAnswers.YesNo(false))
        val content = TheoryContent(assets::open, RoadSignsAssets(assets))
        val media = LocalMediaRepository(ApplicationProvider.getApplicationContext())
        compose.setContent {
            PrawkoTheme {
                StudyQuestion(question, StudyQuestionState(0, 1, AnswerChoice.NO, true, true, false, false, false, true, false),
                    media, {}, {}, {}, {}, {}, Modifier, theory = content)
            }
        }
        await("Dlaczego taka odpowiedź?").performScrollTo().performClick()
        await("Do tego pytania nie ma jeszcze zweryfikowanego wyjaśnienia.").assertExists()
        compose.onNodeWithText("Podstawa prawna").assertDoesNotExist()
    }

    private fun click(text: String) = await(text).performClick()

    private fun await(text: String, substring: Boolean = false) = compose.onNodeWithText(text, substring = substring).also {
        compose.waitUntil(conditionDescription = text, timeoutMillis = 60_000) {
            compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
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
