package pl.prawko.app.ui.study

import android.content.Intent
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import pl.prawko.app.data.media.LocalMediaRepository
import pl.prawko.app.domain.AnswerChoice
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionAnswers
import pl.prawko.app.domain.study.StudySpeechSettings
import pl.prawko.app.ui.components.CatalogModeBanner
import pl.prawko.app.ui.theme.PrawkoTheme

class StudyLearningToolsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    @Suppress("DEPRECATION")
    fun setsSpeechRateAndAutomaticReadingFromTheQuestion() {
        showQuestion()
        compose.onNodeWithText("Odczytaj pytanie").assertIsDisplayed()
        compose.captureStudyScreenshot("nauka")
        compose.onNodeWithText("Ustawienia lektora").performClick()
        compose.onNodeWithText("1,25×").performClick().assertIsSelected()
        compose.onNodeWithContentDescription("Automatycznie czytaj następne pytanie").performClick().assertIsOn()
        compose.captureStudyScreenshot("lektor")
        compose.onNodeWithText("Gotowe").performClick()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        if (context.packageManager.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0).isEmpty()) {
            compose.onNodeWithText("Odczytaj pytanie").performClick()
            val unavailable = "Lektor jest chwilowo niedostępny. Spróbuj ponownie."
            compose.waitUntil(30_000) { compose.onAllNodesWithText(unavailable).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(unavailable).assertIsDisplayed()
        }
    }

    @Test
    fun showsReportReasonsOnASmallScreenWithLargeText() {
        showQuestion(largeFont = true)
        compose.onNodeWithText("Zgłoś problem").performScrollTo().performClick()
        compose.onNodeWithText("Udostępnij").assertIsNotEnabled()
        compose.onNodeWithText("Pytanie DEMO-18 · Kategoria B").assertIsDisplayed()
        compose.onNodeWithText("Błędne zdjęcie lub film").performScrollTo().performClick()
        compose.onNodeWithText("Udostępnij").assertIsEnabled()
        compose.captureStudyScreenshot("zgloszenie")
        compose.onNodeWithText("Anuluj").performClick()
        compose.onNodeWithText("Sprawdź odpowiedź").assertIsDisplayed()
    }

    private fun showQuestion(largeFont: Boolean = false) {
        val media = LocalMediaRepository(ApplicationProvider.getApplicationContext())
        val question = Question(
            "DEMO-18", "DEMO", LicenseCategory.B, "Który sygnał oznacza zakaz wjazdu za sygnalizator?", 3,
            QuestionAnswers.MultipleChoice("Migający czerwony.", "Zielony.", "Ciągły biały.", QuestionAnswers.Choice.A),
        )
        compose.setContent {
            val density = LocalDensity.current
            var settings by remember { mutableStateOf(StudySpeechSettings()) }
            var selected by remember { mutableStateOf<AnswerChoice?>(null) }
            val player = rememberStudySpeechPlayer()
            CompositionLocalProvider(LocalDensity provides Density(density.density, if (largeFont) 1.5f else 1f)) {
                PrawkoTheme {
                    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                        CatalogModeBanner("ZDAJKO QA · Pytanie DEMO")
                        StudyQuestion(
                            question, StudyQuestionState(1, 10, selected, false, false, false, false, false, true, false),
                            media, {}, { selected = it }, {}, {}, {}, Modifier.weight(1f),
                            speech = StudySpeechControlsConfig(settings, { settings = settings.copy(rate = it) },
                                { settings = settings.copy(automatic = it) }),
                            speechPlayer = player,
                        )
                    }
                }
            }
        }
    }
}
