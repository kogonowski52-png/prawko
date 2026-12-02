package pl.prawko.app.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import pl.prawko.app.domain.Appearance
import pl.prawko.app.domain.QuestionAvailability
import pl.prawko.app.ui.dashboard.DashboardScreen
import pl.prawko.app.ui.settings.OfflineSettingsSummary
import pl.prawko.app.ui.settings.SettingsScreen
import pl.prawko.app.ui.theme.PrawkoTheme

class AdaptiveLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun dashboardReflowsFromCompactPhonesToWideTablets() {
        var widthDp by mutableIntStateOf(360)
        var examClicks = 0
        compose.setContent {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val pixels = with(LocalDensity.current) { maxWidth.toPx() }
                key(widthDp) {
                    CompositionLocalProvider(LocalDensity provides Density(pixels / widthDp, 1.15f)) {
                        PrawkoTheme {
                            DashboardScreen(QuestionAvailability.AVAILABLE, { examClicks++ }, {}, {})
                        }
                    }
                }
            }
        }

        val exam = compose.onNodeWithText("Egzamin próbny")
        val study = compose.onNodeWithText("Nauka i postęp")
        for (width in listOf(360, 600, 960)) {
            compose.runOnIdle { widthDp = width }
            exam.performScrollTo().assertIsDisplayed()
            study.performScrollTo().assertIsDisplayed()
            val examBounds = exam.fetchSemanticsNode().boundsInRoot
            val studyBounds = study.fetchSemanticsNode().boundsInRoot
            val positions = "${width}dp: exam $examBounds, study $studyBounds"
            if (width >= 640) assertTrue(positions, studyBounds.left > examBounds.right)
            else assertTrue(positions, studyBounds.top > examBounds.bottom)
            compose.onNodeWithText("Zobacz egzamin").performScrollTo().performClick()
        }
        assertEquals(3, examClicks)
    }

    @Test
    fun settingsOnTabletsKeepPrivacyAndDownloadsReachableWithLargeFonts() {
        var downloaded = false
        var privacyOpened = false
        compose.setContent {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val pixels = with(LocalDensity.current) { maxWidth.toPx() }
                CompositionLocalProvider(LocalDensity provides Density(pixels / 960, 1.5f)) {
                    PrawkoTheme {
                        SettingsScreen(
                            appearance = Appearance.SYSTEM,
                            onAppearanceChange = {},
                            appVersion = "1.0.0 (10001)",
                            questionCount = 2_128,
                            offlineMedia = OfflineSettingsSummary("Zapisz zdjęcia i filmy.", "Pobierz multimedia"),
                            onDownload = { downloaded = true },
                            onPrivacyPolicy = { privacyOpened = true },
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Pobierz multimedia").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Kategoria B · 2128 pytań").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Polityka prywatności").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Narzędzia testowe").assertDoesNotExist()
        assertTrue(downloaded && privacyOpened)
    }
}
