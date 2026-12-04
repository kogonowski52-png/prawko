package pl.prawko.app.ui

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.printToString
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.net.URI
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import pl.prawko.app.data.drivercenter.DriverCenterService
import pl.prawko.app.data.drivercenter.DriverCenterStore
import pl.prawko.app.data.drivercenter.NoDriverReminders
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.drivercenter.DriverCategory
import pl.prawko.app.domain.drivercenter.DriverCenterState
import pl.prawko.app.domain.drivercenter.DriverGuideStep
import pl.prawko.app.domain.drivercenter.OfficialDriverSource
import pl.prawko.app.ui.drivercenter.DriverCenterDestination
import pl.prawko.app.ui.drivercenter.DriverCenterFeature
import pl.prawko.app.ui.drivercenter.OfficialDriverPortal
import pl.prawko.app.ui.theme.PrawkoTheme

class DriverCenterNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val clock = Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), ZoneOffset.UTC)
    private val store = TestDriverCenterStore()

    @Test
    fun opensTheOfficialPortalOnlyAfterConfirmationAndRecoversFromOfflineOrMissingBrowser() {
        val online = AtomicBoolean(false)
        val browser = AtomicBoolean(true)
        val opened = CopyOnWriteArrayList<URI>()
        show(portal = OfficialDriverPortal(online::get) { uri ->
            if (!browser.get()) throw ActivityNotFoundException()
            opened += uri
        })
        awaitText("Centrum kierowcy").assertIsDisplayed()
        capture("centrum-start")
        listNode("PKK").performClick()
        awaitText("Przejdź do spraw PKK").assertIsDisplayed()
        capture("centrum-pkk")
        listNode("Przejdź do spraw PKK").performClick()
        awaitText("Otworzyć serwis zewnętrzny?").assertIsDisplayed()
        assertTrue(opened.isEmpty())
        awaitText("Otwórz w przeglądarce").performClick()
        awaitText("Brak połączenia z internetem. Połącz się i spróbuj ponownie.").assertIsDisplayed()
        assertTrue(opened.isEmpty())
        online.set(true)
        listNode("Przejdź do spraw PKK").performClick()
        awaitText("Otwórz w przeglądarce").performClick()
        compose.waitUntil(30_000) { opened.size == 1 }
        assertEquals(OfficialDriverSource.INFO_KIEROWCA.uri, opened.single())
        browser.set(false)
        listNode("Przejdź do spraw PKK").performClick()
        awaitText("Otwórz w przeglądarce").performClick()
        awaitText("Telefon nie ma aplikacji do otwierania stron HTTPS.").assertIsDisplayed()
        assertEquals(1, opened.size)
    }

    @Test
    fun showsProfessionalProfileBookingAndDocumentServices() {
        val opened = CopyOnWriteArrayList<URI>()
        show(portal = OfficialDriverPortal({ true }, opened::add), dark = true)
        for ((section, action, screenshot) in listOf(
            Triple("PKZ", "Przejdź do spraw PKZ", "centrum-pkz"),
            Triple("Zapisz się na egzamin", "Otwórz rezerwacje w Info‑Kierowcy", "centrum-word"),
            Triple("Moje prawo jazdy", "Sprawdź status sprawy", "centrum-dokument"),
        )) {
            listNode(section).performClick()
            listNode(action).assertIsDisplayed()
            capture(screenshot)
            listNode(action).performClick()
            awaitText("Otwórz w przeglądarce").performClick()
            awaitCondition("Otwarcie Info‑Kierowcy") { opened.size == 1 }
            assertEquals(OfficialDriverSource.INFO_KIEROWCA.uri, opened.removeAt(0))
            if (section == "Moje prawo jazdy") {
                listNode(OfficialDriverSource.DRIVER_RIGHTS.label).performClick()
                awaitText("Otwórz w przeglądarce").performClick()
                awaitCondition("Otwarcie mObywatela") { opened.size == 1 }
                assertEquals(OfficialDriverSource.DRIVER_RIGHTS.uri, opened.removeAt(0))
            }
            goBack()
        }
    }

    @Test
    fun savesAndEditsAnExamAndUpdatesLocalChecklistAndCategoryGuide() {
        val studied = CopyOnWriteArrayList<LicenseCategory>()
        show(onStudy = { studied += it })
        listNode("Mój egzamin").performClick()
        listNode("Dodaj termin").performClick()
        listNode("Data egzaminu").performTextReplacement("21.12.2026")
        listNode("Godzina egzaminu").performTextReplacement("10:30")
        listNode("WORD lub miejscowość").performTextReplacement("WORD Poznań")
        awaitText("Zapisz termin").performClick()
        assertSavedDate(21)
        capture("centrum-egzamin")
        listNode("Rozpocznij naukę").performClick()
        compose.waitUntil(30_000) { studied.size == 1 }
        assertEquals(LicenseCategory.B, studied.single())
        listNode("Edytuj termin").performClick()
        listNode("Data egzaminu").performTextReplacement("22.12.2026")
        awaitText("Zapisz termin").performClick()
        assertSavedDate(22)
        listNode("Dodaj zadanie").performClick()
        awaitText("Treść zadania").performTextReplacement("Sprawdź tramwaj do WORD")
        awaitText("Zapisz zadanie").performClick()
        listNode("Sprawdź tramwaj do WORD").assertIsDisplayed()
        compose.onNodeWithContentDescription("Sprawdź tramwaj do WORD").performClick()
        compose.waitUntil(30_000) { store.state.value.checklist.last().checked }
        goBack()
        listNode("Jak zdobyć prawo jazdy").performClick()
        listNode("Uzyskaj PKK").performClick()
        compose.waitUntil(30_000) { DriverGuideStep.PROFILE in store.state.value.guideProgress[DriverCategory.B].orEmpty() }
        listNode("Kategoria B").performClick()
        awaitText("B+E").performScrollTo().performClick()
        listNode("Wykonane etapy · 0 z 4").assertIsDisplayed()
        capture("centrum-przewodnik")
        listNode("Kategoria B+E").performClick()
        awaitText("B").performScrollTo().performClick()
        listNode("Wykonane etapy · 1 z 6").assertIsDisplayed()
        assertFalse(DriverCategory.B_E in store.state.value.guideProgress)
    }

    private fun show(portal: OfficialDriverPortal? = null, onStudy: ((LicenseCategory) -> Unit)? = null, dark: Boolean = false) {
        compose.activityRule.scenario.onActivity { it.enableEdgeToEdge() }
        val feature = DriverCenterFeature(DriverCenterService(store, NoDriverReminders, clock), portal)
        compose.setContent {
            PrawkoTheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.safeDrawingPadding()) { DriverCenterDestination(feature, LicenseCategory.B, onStudy = onStudy) }
                }
            }
        }
        awaitText("Centrum kierowcy")
    }

    private fun awaitText(text: String): SemanticsNodeInteraction {
        awaitCondition("Tekst: $text") { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        return compose.onNodeWithText(text)
    }

    private fun assertSavedDate(day: Int) {
        awaitCondition("Zapisany termin na $day grudnia") { store.state.value.exam?.details?.date?.dayOfMonth == day }
        val saved = requireNotNull(store.state.value.exam)
        assertEquals("2026-12-$day", saved.details.date.toString())
        assertEquals("10:30", saved.details.time.toString())
        assertEquals("WORD Poznań", saved.details.location)
        awaitText("$day grudnia 2026, 10:30 · czas polski").assertIsDisplayed()
    }

    private fun awaitCondition(description: String, condition: () -> Boolean) {
        try {
            compose.waitUntil(45_000, condition = condition)
        } catch (_: ComposeTimeoutException) {
            throw AssertionError("$description\n${compose.onRoot().printToString(10)}")
        }
    }

    private fun listNode(text: String): SemanticsNodeInteraction {
        compose.onNodeWithTag("driver-center-list").performScrollToNode(hasText(text))
        return compose.onNodeWithText(text)
    }

    private fun goBack() {
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        awaitText("Centrum kierowcy").assertIsDisplayed()
    }

    private fun capture(fileName: String) {
        if (InstrumentationRegistry.getArguments().getString("captureDriverCenter") != "true") return
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val image = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(instrumentation.targetContext.cacheDir, "$fileName.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

internal class TestDriverCenterStore : DriverCenterStore {
    override val state = MutableStateFlow(DriverCenterState())
    override suspend fun update(change: (DriverCenterState) -> DriverCenterState): DriverCenterState = change(state.value).also { state.value = it }
}
