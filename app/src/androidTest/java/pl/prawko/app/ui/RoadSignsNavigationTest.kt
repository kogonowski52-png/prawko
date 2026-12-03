package pl.prawko.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import pl.prawko.app.data.local.PrawkoDatabase
import pl.prawko.app.data.signs.RoadSignsRepository
import pl.prawko.app.domain.signs.RoadSign
import pl.prawko.app.domain.signs.RoadSignsCatalog
import pl.prawko.app.domain.signs.SignCitation
import pl.prawko.app.domain.signs.SignClaim
import pl.prawko.app.domain.signs.SignExercises
import pl.prawko.app.domain.signs.SignGraphic
import pl.prawko.app.domain.signs.SignGroup
import pl.prawko.app.ui.components.CatalogModeBanner
import pl.prawko.app.ui.signs.RoadSignsDestination
import pl.prawko.app.ui.signs.RoadSignsFeature
import pl.prawko.app.ui.theme.PrawkoTheme

class RoadSignsNavigationTest {
    private val compose = createComposeRule()
    private lateinit var database: PrawkoDatabase
    private val databaseRule = object : ExternalResource() {
        override fun before() { database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PrawkoDatabase::class.java).build() }
        override fun after() { database.close() }
    }

    @get:Rule val rules: RuleChain = RuleChain.outerRule(databaseRule).around(compose)

    @Test
    fun usesLocalImagesAndSearchResumesQuizAndShowsMistakesInHistory() {
        val source = fixture()
        val images = source.signs.associate { it.graphic.path to testIllustration(it.code.substringAfter('-')) }
        val feature = RoadSignsFeature(RoadSignsRepository(database), { source }, { images.getValue(it.path) })
        compose.setContent {
            PrawkoTheme {
                Column(Modifier.fillMaxSize()) {
                    CatalogModeBanner("DEMO · Katalog testowy")
                    Box(Modifier.weight(1f)) { RoadSignsDestination(feature) {} }
                }
            }
        }
        awaitText("Poznane znaki").assertIsDisplayed()
        capture("znaki-start")
        listNode("Ostrzegawcze").performClick()
        awaitText("Ostrzegawcze").assertIsDisplayed()
        compose.onNodeWithText("ZZ-997").assertDoesNotExist()
        compose.onNodeWithText("Szukaj po kodzie, nazwie lub znaczeniu").performTextReplacement("zz992")
        awaitText("ZZ-992").performClick()
        awaitText("DEMO · Plansza 2").assertIsDisplayed()
        compose.waitUntil(30_000) { compose.onAllNodesWithContentDescription("Znak ZZ-992: DEMO · Plansza 2").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Znak ZZ-992: DEMO · Plansza 2").assertIsDisplayed()
        capture("znaki-szczegoly")
        compose.onNodeWithContentDescription("Dodaj do ulubionych").performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithContentDescription("Usuń z ulubionych").fetchSemanticsNodes().isNotEmpty() }
        listNode("Ćwicz ten znak").performClick()
        awaitText("Pytanie 1 z 1").assertIsDisplayed()
        listNode("Sprawdź odpowiedź").assertIsNotEnabled()
        listNode("DEMO · Opis planszy 7").performClick()
        listNode("Sprawdź odpowiedź").assertIsEnabled()
        compose.onNodeWithContentDescription("Wróć").performClick()
        listNode("Wznów quiz").performClick()
        listNode("DEMO · Opis planszy 7").assertIsSelected()
        capture("znaki-quiz")
        listNode("Sprawdź odpowiedź").performClick()
        listNode("Poprawna odpowiedź: DEMO · Opis planszy 2").assertIsDisplayed()
        listNode("Pokaż wynik").performClick()
        awaitText("Wynik quizu").assertIsDisplayed()
        awaitText("Błędy: 1").assertIsDisplayed()
        capture("znaki-wynik")
        compose.onNodeWithContentDescription("Wróć").performClick()
        listNode("Historia quizów").performClick()
        listNode("0/1 poprawnych", substring = true).performClick()
        awaitText("Wynik quizu").assertIsDisplayed()
        listNode("Powtórz błędy").performClick()
        awaitText("Pytanie 1 z 1").assertIsDisplayed()
    }

    private fun listNode(text: String, substring: Boolean = false): SemanticsNodeInteraction {
        compose.onNodeWithTag("signs-list").performScrollToNode(hasText(text, substring))
        return compose.onNodeWithText(text, substring)
    }

    private fun awaitText(text: String): SemanticsNodeInteraction {
        compose.waitUntil(45_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        return compose.onNodeWithText(text)
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("captureRoadSigns") != "true") return
        compose.waitForIdle()
        val device = InstrumentationRegistry.getInstrumentation()
        val picture = requireNotNull(device.uiAutomation.takeScreenshot())
        File(device.targetContext.cacheDir, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun fixture(): RoadSignsCatalog {
        val ids = (991..998).map { "ZZ-$it" }
        val source = "https://eli.gov.pl/eli/DU/2026/133/ogl"
        val signs = ids.mapIndexed { index, id ->
            RoadSign(
                id, id, "DEMO · Plansza ${index + 1}", if (index < 4) SignGroup.WARNING else SignGroup.INFORMATION,
                "Syntetyczna plansza do testów interfejsu.", "DEMO · Wyjaśnienie planszy ${index + 1}.", null, index == 0,
                SignCitation("DEMO · Podstawa testowa", "Fixtura testu", source),
                SignGraphic("test/$id.png", (index + 1).toString().repeat(64), source, "TEST_ONLY", "Fixtura syntetyczna"),
                SignExercises(
                    "DEMO · Opis planszy ${index + 1}", ids.takeLast(3).filterNot { it == id }.let { if (it.size == 3) it else it + ids.first() },
                    SignClaim("DEMO · Twierdzenie prawdziwe", "Wyjaśnienie testowe"), SignClaim("DEMO · Twierdzenie fałszywe", "Wyjaśnienie testowe"),
                ),
            )
        }
        return RoadSignsCatalog("DEMO-ui", "2026-01-01", signs, false)
    }

    private fun testIllustration(number: String): Bitmap = Bitmap.createBitmap(256, 150, Bitmap.Config.ARGB_8888).also { bitmap ->
        val canvas = Canvas(bitmap)
        canvas.drawColor(0xFFE7E0F5.toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF442C72.toInt()
            textSize = 39f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("DEMO", 128f, 65f, paint)
        canvas.drawText(number, 128f, 112f, paint)
    }
}
