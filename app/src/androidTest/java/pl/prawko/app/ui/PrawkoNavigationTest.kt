package pl.prawko.app.ui

import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import pl.prawko.app.data.DemoQuestionRepository
import pl.prawko.app.data.drivercenter.DriverCenterService
import pl.prawko.app.data.drivercenter.NoDriverReminders
import pl.prawko.app.data.local.PrawkoDatabase
import pl.prawko.app.data.local.RoomExamRepository
import pl.prawko.app.data.local.RoomStudyProgressRepository
import pl.prawko.app.data.local.RoomStudyReviewRepository
import pl.prawko.app.data.media.LocalMediaRepository
import pl.prawko.app.data.premium.PremiumServices
import pl.prawko.app.data.signs.RoadSignsAssets
import pl.prawko.app.data.signs.RoadSignsRepository
import pl.prawko.app.data.theory.TheoryContent
import pl.prawko.app.data.theory.TheoryFeature
import pl.prawko.app.data.theory.TheoryProgressRepository
import pl.prawko.app.domain.CategorySummary
import pl.prawko.app.domain.premium.BillingRepository
import pl.prawko.app.domain.premium.BillingStatus
import pl.prawko.app.domain.premium.PlayCode
import pl.prawko.app.domain.premium.PremiumPlan
import pl.prawko.app.domain.premium.PremiumEntitlement
import pl.prawko.app.domain.premium.PremiumState
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionAvailability
import pl.prawko.app.domain.QuestionRepository
import pl.prawko.app.domain.StudyQuestionProgress
import pl.prawko.app.domain.UserPreferences
import pl.prawko.app.domain.exam.ExamClock
import pl.prawko.app.domain.exam.ExamDrawResult
import pl.prawko.app.domain.exam.ExamEngine
import pl.prawko.app.domain.exam.ExamMode
import pl.prawko.app.domain.exam.ExamRules
import pl.prawko.app.ui.drivercenter.DriverCenterFeature
import pl.prawko.app.ui.navigation.PrawkoApp
import pl.prawko.app.ui.navigation.PrawkoFeatures
import pl.prawko.app.ui.signs.RoadSignsFeature
import pl.prawko.app.ui.theme.PrawkoTheme

class PrawkoNavigationTest {
    private val compose = createComposeRule()
    private lateinit var database: PrawkoDatabase
    private val databaseRule = object : ExternalResource() {
        override fun before() {
            database = Room.inMemoryDatabaseBuilder(
                ApplicationProvider.getApplicationContext(),
                PrawkoDatabase::class.java,
            ).build()
        }

        override fun after() = database.close()
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(databaseRule).around(compose)

    @Test
    fun roadSignsOpenFromStartAndStudyEvenWithoutAnExamCatalog() {
        val roadSigns = RoadSignsFeature(RoadSignsRepository(database), { null }, { error("No sign assets") })
        showApp(UserPreferences(onboardingCompleted = true), roadSigns = roadSigns)
        compose.onNodeWithTag("dashboard").performScrollToNode(hasText("Znaki drogowe"))
        compose.onNodeWithText("Znaki drogowe").performClick()
        awaitText("Katalog znaków w przygotowaniu").assertIsDisplayed()
        compose.onNodeWithContentDescription("Wróć").performClick()
        compose.onNodeWithText("Nauka").performClick()
        compose.onNodeWithText("Znaki drogowe").performScrollTo().performClick()
        awaitText("Katalog znaków w przygotowaniu").assertIsDisplayed()
    }

    @Test
    fun integratedModulesKeepDashboardAndStudyRoutesAvailable() {
        val assets = RoadSignsAssets(InstrumentationRegistry.getInstrumentation().targetContext.assets)
        val catalog = runBlocking { requireNotNull(assets.catalog()) }
        assertEquals(380, catalog.signs.size)
        val signs = RoadSignsFeature(RoadSignsRepository(database), { catalog }, assets::bitmap)
        val driverCenter = DriverCenterFeature(DriverCenterService(TestDriverCenterStore(), NoDriverReminders))
        val premium = PremiumServices(TestBilling(), { _, _, _ -> PlayCode.ERROR })
        showApp(UserPreferences(onboardingCompleted = true), demo = true, premium = premium, driverCenter = driverCenter, roadSigns = signs)

        val dashboard = compose.onNodeWithTag("dashboard")
        dashboard.performScrollToNode(hasText("Znaki drogowe"))
        compose.onNodeWithText("Znaki drogowe").performClick()
        awaitText("0 z 380").assertIsDisplayed()
        awaitText("Aktualność przepisów wymaga potwierdzenia przed wydaniem.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Wróć").performClick()

        dashboard.performScrollToNode(hasText("Centrum kierowcy"))
        compose.onNodeWithText("Centrum kierowcy").performClick()
        awaitText("Sprawy urzędowe i przygotowanie do egzaminu.").assertIsDisplayed()
        compose.onNodeWithText("Nauka").performClick()
        awaitText("Wszystkie pytania").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Znaki drogowe").performScrollTo().performClick()
        awaitText("0 z 380").assertIsDisplayed()
        compose.onNodeWithContentDescription("Wróć").performClick()
        if (compose.onAllNodesWithText("Więcej").fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithText("Więcej").performClick()
        }
        compose.onNodeWithText("Ustawienia").performClick()
        awaitText("Zdajko Premium").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun theoryOpensFromStartAndStudyAlongsideSignsAndDriverCenter() {
        val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
        val signs = RoadSignsFeature(RoadSignsRepository(database), { null }, { error("No sign assets for this route test") })
        val theory = TheoryFeature(TheoryContent(assets::open, RoadSignsAssets(assets)), TheoryProgressRepository({ database }))
        val driverCenter = DriverCenterFeature(DriverCenterService(TestDriverCenterStore(), NoDriverReminders))
        showApp(UserPreferences(onboardingCompleted = true), driverCenter = driverCenter, roadSigns = signs, theory = theory)

        revealBySwiping("Kurs teorii").performClick()
        awaitText("Ukończone lekcje · 0 z 8").assertIsDisplayed()
        compose.onNodeWithContentDescription("Wróć").performClick()
        revealBySwiping("Centrum kierowcy", towardTop = true).performClick()
        awaitText("Sprawy urzędowe i przygotowanie do egzaminu.").assertIsDisplayed()
        compose.onNodeWithText("Nauka").performClick()
        revealBySwiping("Znaki drogowe").performClick()
        awaitText("Katalog znaków w przygotowaniu").assertIsDisplayed()
        compose.onNodeWithContentDescription("Wróć").performClick()
        revealBySwiping("Kurs teorii").performClick()
        awaitText("Ukończone lekcje · 0 z 8").assertIsDisplayed()
        awaitText("Nauka działami").performClick()
        awaitText("Do ćwiczeń potrzebny jest katalog pytań kategorii B.").assertIsDisplayed()
    }

    @Test
    fun selectingAnAvailableCategoryChangesDashboardAndUnavailableCategoryIsDisabled() {
        showApp(
            UserPreferences(onboardingCompleted = true), demo = true,
            categorySummaries = listOf(CategorySummary("A", 42, 0), CategorySummary("B", 48, 0)),
        )
        compose.onNodeWithText("Kategoria B").performClick()
        awaitText("Kategorie prawa jazdy").assertIsDisplayed()
        val list = compose.onNodeWithTag("driving-categories")
        list.performScrollToNode(hasText("Kategoria B"))
        compose.onNodeWithText("Kategoria B").assertIsSelected()
        list.performScrollToNode(hasText("Kategoria C"))
        compose.onNodeWithText("Kategoria C").assertIsNotEnabled()
        list.performScrollToNode(hasText("Kategoria A"))
        compose.onNodeWithText("Kategoria A").performClick()
        compose.onNodeWithText("Start").assertIsSelected()
        compose.onNodeWithText("Kategoria A").performClick()
        list.performScrollToNode(hasText("Kategoria B"))
        compose.onNodeWithText("Kategoria B").performClick()
        compose.onNodeWithText("Start").assertIsSelected()
        compose.onNodeWithText("Kategoria B").assertIsDisplayed()
    }

    @Test
    fun qaPickerOpensTheDashboardForAllFiveMainCategories() {
        val categories = LicenseCategory.entries.map { CategorySummary(it.name, 50, 7) }
        showApp(UserPreferences(onboardingCompleted = true), qa = true, categorySummaries = categories)
        var current = "B"
        for (next in listOf("A", "C", "D", "T", "B")) {
            awaitText("Kategoria $current").performClick()
            awaitText("Kategorie prawa jazdy").assertIsDisplayed()
            val label = "Kategoria $next"
            compose.onNodeWithTag("driving-categories").performScrollToNode(hasText(label))
            compose.onNodeWithText(label).performClick()
            awaitText("Start").assertIsSelected()
            awaitText(label).assertIsDisplayed()
            current = next
        }
    }

    @Test
    fun qaPickerHidesSecondaryAndUnavailableCategories() {
        val hidden = listOf("AM", "A1", "A2", "B1", "C1", "D1")
        val summaries = hidden.map { CategorySummary(it, 23, 0) } +
            listOf(CategorySummary("B", 48, 7), CategorySummary("D", 0, 0))
        showApp(UserPreferences(onboardingCompleted = true), qa = true, categorySummaries = summaries)

        awaitText("Kategoria B").performClick()
        awaitText("Samochody osobowe").assertIsDisplayed()
        awaitText("48 pytań · przerobiono 7").assertIsDisplayed()
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "7 z 48 pytań"), useUnmergedTree = true)
            .assertIsDisplayed()
        for (category in hidden + listOf("A", "C", "D", "T")) compose.onNodeWithText("Kategoria $category").assertDoesNotExist()
        compose.onNodeWithText("Katalog niedostępny").assertDoesNotExist()
    }

    @Test
    fun completingOnboardingOpensDashboardAndExamExplainsMissingQuestions() {
        showApp(UserPreferences())

        compose.onNodeWithText("Przejdź do pulpitu").performScrollTo().performClick()
        compose.onNodeWithText("Egzamin").performClick()
        awaitText("Brak bazy pytań").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Wróć").performClick()
        compose.onNodeWithText("Start").assertIsSelected()
    }

    @Test
    fun studyExplainsMissingQuestionsAndSettingsApplyAppearance() {
        showApp(UserPreferences(onboardingCompleted = true))

        compose.onNodeWithText("Nauka").performClick()
        compose.onNodeWithText("Brak bazy pytań").assertIsDisplayed()
        compose.onNodeWithText("Wróć").performScrollTo().performClick()
        compose.onNodeWithText("Start").assertIsSelected()
        compose.onNodeWithText("Ustawienia").performClick()
        compose.onNodeWithText("Ciemny").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithText("Wersja ", substring = true).performScrollTo().assertHasNoClickAction()
        compose.onNodeWithText("Wczytaj lokalny katalog (JSON)").assertDoesNotExist()
        compose.onNodeWithText("Narzędzia testowe").assertDoesNotExist()
    }

    @Test
    fun demoStudyPersistsProgressAndExamHistoryOpensMistakeReview() {
        seedDemoExam()
        seedDemoExam(passed = true)
        val version = showApp(UserPreferences(onboardingCompleted = true), demo = true)!!
        compose.onNodeWithText("DEMO · Dane syntetyczne").assertIsDisplayed()
        compose.onNodeWithText("Nauka").performClick()
        awaitText("Rozpocznij naukę").performClick()
        compose.onNodeWithText("NIE").performScrollTo().performClick()
        compose.onNodeWithText("Sprawdź odpowiedź").performClick()
        awaitText("Dobra odpowiedź").performScrollTo().assertIsDisplayed()

        val progress = runBlocking { RoomStudyProgressRepository(database).observeProgress(version).first() }
        assertEquals(StudyQuestionProgress(1, 1, true, false), progress.getValue("DEMO-B-1-0"))

        compose.onNodeWithContentDescription("Wróć").performClick()
        compose.onNodeWithText("Zakończ serię").performClick()
        compose.onNodeWithText("Start").performClick()
        compose.onNodeWithTag("dashboard").performScrollToNode(hasText("Kontynuuj naukę"))
        awaitText("Kontynuuj naukę").assertIsDisplayed().performClick()
        val catalog = DemoQuestionRepository()
        val remaining = runBlocking { catalog.observeQuestions(version).first().size - 1 }
        awaitText("Pytanie 1 z $remaining").assertIsDisplayed()
        compose.onNodeWithText("Postępy").performClick()
        awaitText("Przerobione pytania").assertIsDisplayed()
        compose.onNodeWithText("Historia").performClick()
        awaitText("Wyniki ostatnich prób").assertIsDisplayed()
        awaitText("0 / 74 pkt", substring = true).performClick()
        compose.onNodeWithText("Wynik egzaminu").assertIsDisplayed()
        compose.onNodeWithTag("exam-result").performScrollToNode(hasText("Przejrzyj odpowiedzi"))
        awaitText("Przejrzyj odpowiedzi").assertIsDisplayed().performClick()
        awaitText("Przegląd odpowiedzi").assertIsDisplayed()
        compose.onNodeWithTag("exam-result").performScrollToNode(hasText("Przećwicz błędy"))
        awaitText("Przećwicz błędy").performScrollTo().performClick()
        awaitText("Powtórka błędów").assertIsDisplayed()
    }

    @Test
    fun speechPreferencesUpdateThroughTheStudyDestination() {
        showApp(UserPreferences(onboardingCompleted = true), demo = true)
        compose.onNodeWithText("Nauka").performClick()
        awaitText("Rozpocznij naukę").performClick()
        awaitText("Ustawienia lektora").performScrollTo().performClick()
        compose.onNodeWithText("1,5×").performClick().assertIsSelected()
        val automatic = "Automatycznie czytaj następne pytanie"
        compose.onNodeWithContentDescription(automatic).performClick().assertIsOn()
        compose.onNodeWithText("Gotowe").performClick()
        awaitText("Ustawienia lektora").performScrollTo().performClick()
        compose.onNodeWithText("1,5×").assertIsSelected()
        compose.onNodeWithContentDescription(automatic).assertIsOn()
    }

    @Test
    fun selectedQuickModeIsRememberedAndStartsWithAvailableAnswers() {
        showApp(UserPreferences(onboardingCompleted = true), demo = true)
        compose.onNodeWithText("Egzamin").performClick()
        awaitText("Egzamin jak w WORD").performScrollTo().assertIsSelected()
        awaitText("Szybki egzamin").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithContentDescription("Wróć").performScrollTo().performClick()
        compose.onNodeWithText("Egzamin").performClick()
        awaitText("Szybki egzamin").performScrollTo().assertIsSelected()
        awaitText("Rozpocznij egzamin").performScrollTo().performClick()
        awaitText("Pytanie 1 z 32").assertIsDisplayed()
        compose.onNodeWithText("Postępy").assertDoesNotExist()
        compose.onNodeWithText("TAK").assertIsEnabled()
        compose.onNodeWithText("Następne pytanie").assertIsEnabled().performClick()
        awaitText("Pytanie 2 z 32").assertIsDisplayed()
        compose.onNodeWithContentDescription("Opuść egzamin").performClick()
        compose.onNodeWithText("Opuść ekran").performClick()
        compose.onNodeWithText("Start").assertIsSelected()
        compose.onNodeWithText("Egzamin").performClick()
        awaitText("Pytanie 2 z 32").assertIsDisplayed()
    }

    @Test
    fun studyKeepsFiltersAcrossTabsAndDashboardCanOpenAFavoriteCollection() {
        showApp(UserPreferences(onboardingCompleted = true), demo = true)
        compose.onNodeWithText("Nauka").performClick()
        awaitText("Nierozwiązane").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithText("Losowo").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithText("Ustawienia").performClick()
        compose.onNodeWithText("Nauka").performClick()
        awaitText("Nierozwiązane").performScrollTo().assertIsSelected()
        compose.onNodeWithText("Losowo").performScrollTo().assertIsSelected()
        compose.onNodeWithText("Start").performClick()
        compose.onNodeWithTag("dashboard").performScrollToNode(hasText("Ulubione pytania"))
        compose.onNodeWithText("Ulubione pytania").performClick()
        awaitText("Ulubione").performScrollTo().assertIsSelected()
        compose.onNodeWithText("Dotknij gwiazdki przy pytaniu, żeby je tu zapisać.").assertIsDisplayed()
    }

    @Test
    fun intelligentReviewResumesSelectionShowsSummaryAndFeedsThePlanAndReadiness() {
        val version = showApp(UserPreferences(onboardingCompleted = true), demo = true, reviewQuestionLimit = 2)!!
        awaitText("Twoja nauka na dziś").assertIsDisplayed()
        revealBySwiping("Mój plan nauki").performClick()
        awaitText("Mój plan nauki").assertIsDisplayed()
        revealBySwiping("20 pytań").performClick().assertIsSelected()
        revealBySwiping("Rozpocznij naukę", towardTop = true).performClick()
        awaitText("Pytanie 1 z 2").assertIsDisplayed()
        awaitText("Nowe pytanie").assertIsDisplayed()
        revealBySwiping("NIE").performClick().assertIsSelected()
        compose.onNodeWithContentDescription("Wróć").performClick()
        revealBySwiping("Wznów dzisiejszą naukę").performClick()
        awaitText("NIE").assertIsSelected()
        awaitText("Sprawdź odpowiedź").performClick()
        awaitText("Dobra odpowiedź")
        revealBySwiping("Dobra odpowiedź").assertIsDisplayed()
        awaitText("Następne pytanie").performClick()
        awaitText("Pytanie 2 z 2").assertIsDisplayed()
        revealBySwiping("NIE").performClick()
        awaitText("Sprawdź odpowiedź").performClick()
        awaitText("Niepoprawna odpowiedź")
        revealBySwiping("Niepoprawna odpowiedź").assertIsDisplayed()
        awaitText("Zakończ serię").performClick()
        awaitText("Podsumowanie sesji").assertIsDisplayed()
        revealBySwiping("Poprawne odpowiedzi · 1").assertIsDisplayed()
        revealBySwiping("Błędy · 1").assertIsDisplayed()
        revealBySwiping("Do ponownego utrwalenia · 2").assertIsDisplayed()

        val progress = runBlocking { RoomStudyProgressRepository(database).observeProgress(version).first() }
        assertEquals(2, progress.values.count { it.attempts == 1 })
        revealBySwiping("Wróć do planu dnia").performClick()
        awaitText("Zobacz podsumowanie").assertIsDisplayed()
        compose.onNodeWithContentDescription("Wróć").performClick()
        revealBySwiping("Gotowość do egzaminu").performClick()
        awaitText("Za mało danych do oceny").assertIsDisplayed()
        revealBySwiping("Pytania do powtórki").assertIsDisplayed()
    }

    @Test
    fun freeDriverCenterOpensFromDashboardAndMainNavigation() {
        val driverCenter = DriverCenterFeature(DriverCenterService(TestDriverCenterStore(), NoDriverReminders))
        showApp(UserPreferences(onboardingCompleted = true), driverCenter = driverCenter)
        compose.onNodeWithTag("dashboard").performScrollToNode(hasText("Centrum kierowcy"))
        compose.onNodeWithText("Centrum kierowcy").performClick()
        awaitText("Sprawy urzędowe i przygotowanie do egzaminu.").assertIsDisplayed()
        compose.onNodeWithText("Start").performClick()
        if (compose.onAllNodesWithText("Kierowca").fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithText("Kierowca").performClick()
        } else {
            compose.onNodeWithText("Więcej").performClick()
            compose.onNodeWithTag("driver-center-more").performClick()
        }
        awaitText("Sprawy urzędowe i przygotowanie do egzaminu.").assertIsDisplayed()
    }

    @Test
    fun premiumRoutesRefreshAccessAndKeepFreeSettingsAvailable() {
        val billing = TestBilling()
        showApp(UserPreferences(onboardingCompleted = true), demo = true, premium = PremiumServices(billing, { _, _, _ -> PlayCode.ERROR }))
        compose.onNodeWithText("Ustawienia").performClick()
        awaitText("Zdajko Premium").performScrollTo().performClick()
        compose.onNodeWithTag("premium-offer").performScrollToNode(hasText("Kup dostęp na 1 miesiąc"))
        awaitText("Kup dostęp na 1 miesiąc").assertIsNotEnabled()
        compose.onNodeWithTag("premium-offer").performScrollToNode(hasText("Brak dostępnych pakietów Google Play dla tego konta."))
        awaitText("Brak dostępnych pakietów Google Play dla tego konta.").assertIsDisplayed()
        compose.onNodeWithTag("premium-offer").performScrollToNode(hasText("Przywróć zakup"))
        awaitText("Przywróć zakup").performScrollTo().performClick()
        compose.onNodeWithTag("premium-offer").performScrollToNode(hasText("Premium aktywne"))
        awaitText("Premium aktywne").assertIsDisplayed()
        compose.onNodeWithText("Kup dostęp na 1 miesiąc").assertDoesNotExist()
        compose.onNodeWithContentDescription("Wróć").performClick()
        compose.onNodeWithText("Nauka").performClick()
        awaitText("Trening PRO").performScrollTo().performClick()
        compose.onNodeWithTag("training-pro").assertIsDisplayed()
        awaitText("Własny zestaw").assertIsDisplayed()
        compose.runOnIdle { billing.state.value = PremiumState(status = BillingStatus.REVOKED) }
        awaitText("Ta funkcja jest dostępna z aktywnym Premium.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Wróć").performClick()
        awaitText("Wszystkie pytania").performScrollTo().assertIsDisplayed()
        awaitText("Rozpocznij naukę").assertIsEnabled()
    }

    @Test
    fun freeNavigationKeepsExamAndSettingsAndRestoresLearningAfterActivation() {
        val billing = TestBilling()
        showApp(
            UserPreferences(onboardingCompleted = true, examMode = ExamMode.QUICK),
            demo = true,
            premium = PremiumServices(billing, { _, _, _ -> PlayCode.ERROR }),
            monetized = true,
        )
        awaitText("Masz 2 darmowe egzaminy próbne").assertIsDisplayed()
        compose.onNodeWithText("Nauka").assertDoesNotExist()
        compose.onNodeWithText("Postępy").assertDoesNotExist()
        compose.onNodeWithText("Przejdź do egzaminu").performClick()
        awaitText("Darmowe próby · 2 z 2").assertIsDisplayed()
        compose.onNodeWithText("Szybki egzamin").assertDoesNotExist()
        compose.onNodeWithText("Ustawienia").performClick()
        awaitText("Zdajko Premium").performScrollTo().performClick()
        compose.onNodeWithTag("premium-offer").performScrollToNode(hasText("Przywróć zakup"))
        awaitText("Przywróć zakup").performClick()
        compose.onNodeWithTag("premium-offer").performScrollToNode(hasText("Premium aktywne"))
        awaitText("Premium aktywne").assertIsDisplayed()
        compose.onNodeWithContentDescription("Wróć").performClick()
        awaitText("Nauka").performClick()
        awaitText("Rozpocznij naukę").assertIsEnabled()
        compose.runOnIdle { billing.state.value = PremiumState(status = BillingStatus.EXPIRED) }
        awaitText("Masz 2 darmowe egzaminy próbne").assertIsDisplayed()
        compose.onNodeWithText("Nauka").assertDoesNotExist()
    }

    private class TestBilling : BillingRepository {
        override val state = MutableStateFlow(PremiumState(status = BillingStatus.NO_PRODUCT))

        override fun refresh(showOffer: Boolean, restore: Boolean) {
            if (restore) state.value = PremiumState(
                entitlement = PremiumEntitlement("TEST", 1, Long.MAX_VALUE),
                status = BillingStatus.RESTORED,
            )
        }

        override fun buy(plan: PremiumPlan, launch: (String?) -> PlayCode) = error("Instrumentation uses a test billing repository")
    }

    private fun awaitText(text: String, substring: Boolean = false): SemanticsNodeInteraction {
        compose.waitUntil(conditionDescription = "tekst „$text”", timeoutMillis = 45_000) {
            compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
        return compose.onNodeWithText(text, substring = substring)
    }

    private fun revealBySwiping(text: String, towardTop: Boolean = false): SemanticsNodeInteraction {
        val target = compose.onNodeWithText(text)
        // A gesture lets Compose update lazy semantics on the UI thread after each scroll.
        repeat(8) {
            if (target.isDisplayed()) return target
            compose.onRoot().performTouchInput {
                val upper = height * 0.32f
                val lower = height * 0.72f
                if (towardTop) swipeDown(startY = upper, endY = lower)
                else swipeUp(startY = lower, endY = upper)
            }
        }
        return target.assertIsDisplayed()
    }

    private fun seedDemoExam(passed: Boolean = false) = runBlocking {
        val catalog = DemoQuestionRepository()
        val version = catalog.activeDatasetVersion.first()
        val selected = ExamEngine.draw(
            catalog.observeQuestions(version).first(), version, LicenseCategory.B, { true },
        ) as ExamDrawResult.Ready
        val clock = ExamClock(0, "DEMO-boot", if (passed) 1_700_001_700_000 else 1_700_000_000_000)
        val started = ExamEngine.start(
            if (passed) "DEMO-history-passed" else "DEMO-history", version, LicenseCategory.B, selected.questions, clock,
            if (passed) ExamMode.QUICK else ExamMode.WORD,
        )
        val result = if (passed) started.questions.fold(started) { session, question ->
            val chosen = ExamEngine.choose(session, question.questionId, question.correctChoice, clock)
            ExamEngine.submit(chosen, question.questionId, clock)
        } else ExamEngine.reconcile(started, clock.copy(elapsedRealtimeMs = ExamRules.TOTAL_TIME_MS))
        val exams = RoomExamRepository(database)
        assertTrue(exams.start(started))
        assertTrue(exams.save(started, result))
    }

    private fun showApp(
        initialPreferences: UserPreferences,
        demo: Boolean = false,
        reviewQuestionLimit: Int? = null,
        premium: PremiumServices? = null,
        driverCenter: DriverCenterFeature? = null,
        categorySummaries: List<CategorySummary>? = null,
        roadSigns: RoadSignsFeature? = null,
        theory: TheoryFeature? = null,
        qa: Boolean = false,
        monetized: Boolean = false,
    ): String? {
        val full = DemoQuestionRepository()
        val repository = when {
            !demo -> EmptyQuestionRepository
            reviewQuestionLimit == null -> full
            else -> object : QuestionRepository by full {
                override fun observeQuestions(datasetVersion: String) =
                    full.observeQuestions(datasetVersion).map { it.take(reviewQuestionLimit) }
            }
        }
        val version = runBlocking { repository.activeDatasetVersion.first() }
        val availability = runBlocking { repository.availability.first() }
        val features = PrawkoFeatures(
            questionRepository = repository,
            studyProgressRepository = RoomStudyProgressRepository(database),
            studyReviewRepository = RoomStudyReviewRepository(database, RoomStudyProgressRepository(database)),
            examRepository = RoomExamRepository(database),
            mediaRepository = LocalMediaRepository(ApplicationProvider.getApplicationContext()),
            isDemo = demo,
            installMediaPack = { _, _, _ -> error("No pack is selected in this test") },
            driverCenter = driverCenter,
            premium = premium,
            categorySummaries = categorySummaries?.let { values -> { flowOf(values) } },
            roadSigns = roadSigns,
            theory = theory,
            isQa = qa,
            trialQuota = database.examAttemptDao().observeTrialQuota().takeIf { monetized },
            trialResults = RoomExamRepository(database).observeResults(onlyTrials = true).takeIf { monetized },
        )
        val preferences = mutableStateOf(initialPreferences)
        compose.setContent {
            PrawkoTheme {
                key(preferences.value.category) {
                    PrawkoApp(
                        state = PrawkoUiState(
                            preferences = preferences.value,
                            questionAvailability = availability,
                            datasetVersion = version,
                        ),
                        features = features,
                        onCompleteOnboarding = {
                            preferences.value = preferences.value.copy(onboardingCompleted = true)
                        },
                        onAppearanceChange = {
                            preferences.value = preferences.value.copy(appearance = it)
                        },
                        onExamModeChange = {
                            preferences.value = preferences.value.copy(examMode = it)
                        },
                        onErrorShown = {},
                        onStudyGoalChange = { preferences.value = preferences.value.copy(studyGoal = it) },
                        onPremiumPlanChange = { preferences.value = preferences.value.copy(premiumPlan = it) },
                        onStudySpeechRateChange = {
                            preferences.value = preferences.value.copy(studySpeech = preferences.value.studySpeech.copy(rate = it))
                        },
                        onAutomaticStudySpeechChange = {
                            preferences.value = preferences.value.copy(studySpeech = preferences.value.studySpeech.copy(automatic = it))
                        },
                        onCategoryChange = { preferences.value = preferences.value.copy(category = it) },
                    )
                }
            }
        }
        return version
    }

    private object EmptyQuestionRepository : QuestionRepository {
        override val activeDatasetVersion = flowOf<String?>(null)
        override val availability = flowOf(QuestionAvailability.UNAVAILABLE)
        override fun observeQuestions(datasetVersion: String) = flowOf(emptyList<Question>())
    }
}
