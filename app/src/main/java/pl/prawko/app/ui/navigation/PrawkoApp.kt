package pl.prawko.app.ui.navigation

import android.net.Uri
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import pl.prawko.app.BuildConfig
import pl.prawko.app.data.media.MediaFolderImport
import pl.prawko.app.data.media.MediaDownloader
import pl.prawko.app.domain.Appearance
import pl.prawko.app.domain.CategorySummary
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.MediaRepository
import pl.prawko.app.domain.QuestionRepository
import pl.prawko.app.domain.StudyProgressRepository
import pl.prawko.app.data.premium.PremiumServices
import pl.prawko.app.domain.premium.PremiumState
import pl.prawko.app.domain.premium.BillingStatus
import pl.prawko.app.domain.study.PremiumPlanSettings
import pl.prawko.app.domain.study.StudySpeechRate
import pl.prawko.app.domain.study.StudySpeechSettings
import pl.prawko.app.domain.study.ReviewPlanOptions
import pl.prawko.app.domain.study.StudyGoal
import pl.prawko.app.domain.study.StudyReviewRepository
import pl.prawko.app.domain.exam.ExamRepository
import pl.prawko.app.domain.exam.ExamHistoryItem
import pl.prawko.app.domain.exam.ExamMode
import pl.prawko.app.domain.exam.ExamTrialQuota
import pl.prawko.app.ui.PrawkoUiState
import pl.prawko.app.ui.components.ActionTile
import pl.prawko.app.ui.components.CatalogModeBanner
import pl.prawko.app.ui.components.PrawkoIcon
import pl.prawko.app.ui.components.PrawkoSymbol
import pl.prawko.app.ui.category.CategoryDestination
import pl.prawko.app.ui.dashboard.DashboardDestination
import pl.prawko.app.ui.dashboard.TrialDashboard
import pl.prawko.app.ui.drivercenter.DriverCenterDestination
import pl.prawko.app.ui.drivercenter.DriverCenterFeature
import pl.prawko.app.ui.drivercenter.DriverDashboardShortcut
import pl.prawko.app.ui.exam.ExamScreen
import pl.prawko.app.ui.onboarding.OnboardingScreen
import pl.prawko.app.ui.progress.ExamResultScreen
import pl.prawko.app.ui.learning.ExamReadinessScreen
import pl.prawko.app.ui.learning.ReviewSessionScreen
import pl.prawko.app.ui.learning.ReviewSessionViewModel
import pl.prawko.app.ui.learning.StudyPlanScreen
import pl.prawko.app.ui.learning.StudyPlanViewModel
import pl.prawko.app.ui.promo.PremiumAccessDetails
import pl.prawko.app.ui.premium.PremiumAnalyticsScreen
import pl.prawko.app.ui.premium.PremiumDestination
import pl.prawko.app.ui.premium.PremiumPlanScreen
import pl.prawko.app.ui.premium.PremiumLocked
import pl.prawko.app.ui.premium.PremiumViewModel
import pl.prawko.app.ui.premium.TrainingScreen
import pl.prawko.app.ui.progress.ProgressLoad
import pl.prawko.app.ui.progress.ProgressScreen
import pl.prawko.app.ui.progress.ProgressViewModel
import pl.prawko.app.ui.signs.RoadSignsDestination
import pl.prawko.app.ui.signs.RoadSignsFeature
import pl.prawko.app.ui.settings.MediaPackScreen
import pl.prawko.app.ui.settings.MediaFolderScreen
import pl.prawko.app.ui.settings.MediaDownloadScreen
import pl.prawko.app.ui.settings.TestToolsScreen
import pl.prawko.app.ui.study.StudyCollection
import pl.prawko.app.ui.study.StudySpeechControlsConfig
import pl.prawko.app.data.theory.TheoryFeature
import pl.prawko.app.ui.theory.TheoryCourseDestination
import pl.prawko.app.ui.theory.TheoryLessonDestination

internal class PrawkoFeatures(
    val questionRepository: QuestionRepository,
    val studyProgressRepository: StudyProgressRepository,
    val studyReviewRepository: StudyReviewRepository,
    val examRepository: ExamRepository,
    val mediaRepository: MediaRepository,
    val isDemo: Boolean,
    val installMediaPack: suspend (String, InputStream, String) -> Int,
    val driverCenter: DriverCenterFeature? = null,
    val catalogPreviewSettings: (@Composable () -> Unit)? = null,
    val mediaFolderImport: MediaFolderImport? = null,
    val mediaDownloader: MediaDownloader? = null,
    val premium: PremiumServices? = null,
    val categorySummaries: (() -> Flow<List<CategorySummary>>)? = null,
    val roadSigns: RoadSignsFeature? = null,
    val theory: TheoryFeature? = null,
    val isQa: Boolean = false,
    val trialQuota: Flow<ExamTrialQuota>? = null,
    val trialResults: Flow<List<ExamHistoryItem>>? = null,
)

private const val PremiumOfferRoute = "premium"
private const val PremiumTrainingRoute = "premium/training"
private const val PremiumStatisticsRoute = "premium/statistics"
private const val PremiumPlanRoute = "premium/plan"
private const val CategoriesRoute = "categories"
private const val RoadSignsRoute = "road-signs"
private const val TheoryCourseRoute = "theory?topics={topics}"
private const val TheoryLessonRoute = "theory/lesson/{lessonId}"
private const val TheoryTopicRoute = "theory/topic/{topicId}"
private const val PlanRoute = "study/plan"
private const val ReadinessRoute = "progress/readiness"
private const val SmartSessionRoute = "study/session/{sessionId}"
private const val ReviewRoute = "study/review/{version}?ids={ids}"
private const val ResultRoute = "result/{attemptId}"
private const val HistoryRoute = "history"
private const val MediaPacksRoute = "media-packs"
private const val MediaFolderRoute = "media-packs/folder"
private const val MediaDownloadRoute = "media-packs/download"
private const val TestToolsRoute = "test-tools"

private const val ExamModeRequest = "requestedExamMode"
private const val StudyCollectionRequest = "requestedStudyCollection"
private const val ResumeStudy = "resume"

private enum class AppTab(val route: String, val label: String, val icon: PrawkoSymbol) {
    DASHBOARD("dashboard", "Start", PrawkoSymbol.DASHBOARD),
    STUDY("study", "Nauka", PrawkoSymbol.BOOK),
    EXAM("exam", "Egzamin", PrawkoSymbol.EXAM),
    PROGRESS("progress", "Postępy", PrawkoSymbol.PROGRESS),
    DRIVER("driver-center", "Kierowca", PrawkoSymbol.ARCHIVE),
    SETTINGS("settings", "Ustawienia", PrawkoSymbol.SETTINGS),
}

@Composable
internal fun PrawkoApp(
    state: PrawkoUiState,
    features: PrawkoFeatures,
    onCompleteOnboarding: () -> Unit,
    onAppearanceChange: (Appearance) -> Unit,
    onErrorShown: () -> Unit,
    modifier: Modifier = Modifier,
    onExamModeChange: (ExamMode) -> Unit = {},
    onStudyGoalChange: (StudyGoal) -> Unit = {},
    onPremiumPlanChange: (PremiumPlanSettings) -> Unit = {},
    onStudySpeechRateChange: (StudySpeechRate) -> Unit = {},
    onAutomaticStudySpeechChange: (Boolean) -> Unit = {},
    onCategoryChange: (LicenseCategory) -> Unit = {},
    openDriverExam: Boolean = false,
    onDriverExamOpened: () -> Unit = {},
    openStudy: Boolean = false,
    onStudyOpened: () -> Unit = {},
    onDriverStudyCategory: ((LicenseCategory) -> Unit)? = null,
) {
    val snackbar = remember { SnackbarHostState() }
    val navController = rememberNavController()
    val currentEntry by navController.currentBackStackEntryAsState()
    var focusedExam by remember { mutableStateOf<String?>(null) }
    val tab = AppTab.entries.firstOrNull { it.route == currentEntry?.destination?.route }
        ?.takeUnless { it == AppTab.EXAM && focusedExam == currentEntry?.id }
    val preferences = state.preferences
    val speech by rememberUpdatedState(
        StudySpeechControlsConfig(
            preferences?.studySpeech ?: StudySpeechSettings(), onStudySpeechRateChange, onAutomaticStudySpeechChange,
        ),
    )
    val category = preferences?.category ?: LicenseCategory.B
    val progressModel: ProgressViewModel = viewModel(
        key = "main-progress:${category.name}:${state.datasetVersion.orEmpty()}",
        factory = remember(features, state.datasetVersion) {
            viewModelFactory {
                initializer {
                    ProgressViewModel(features.studyProgressRepository, features.examRepository, features.questionRepository, state.datasetVersion)
                }
            }
        },
    )
    val premium = features.premium
    val defaultBilling = remember { kotlinx.coroutines.flow.MutableStateFlow(PremiumState(status = BillingStatus.DISABLED)) }
    val billing by (premium?.billing?.state ?: defaultBilling).collectAsStateWithLifecycle()
    val promo = premium?.promo
    val promoState = promo?.state?.collectAsStateWithLifecycle()?.value
    if (premium != null) {
        LifecycleResumeEffect(premium) {
            premium.billing.refresh()
            promo?.refresh()
            onPauseOrDispose {}
        }
    }
    val activePremium by rememberUpdatedState(
        (billing.entitlement != null && premium?.billing?.hasAccess() == true) ||
            (promoState?.term != null && promo?.hasAccess() == true),
    )
    val currentBilling by rememberUpdatedState(billing.entitlement)
    val currentPromo by rememberUpdatedState(promoState)
    val monetized = features.trialQuota != null
    val fullAccess by rememberUpdatedState(!monetized || activePremium)
    val currentQuota = features.trialQuota?.collectAsStateWithLifecycle(initialValue = null)?.value
    val quota by rememberUpdatedState(currentQuota)
    var justCompleted by rememberSaveable { mutableStateOf<String?>(null) }
    val customPlan = preferences?.premiumPlan ?: PremiumPlanSettings()
    val studyGoal = preferences?.studyGoal ?: StudyGoal.STANDARD
    val planOptions = if (activePremium && customPlan.enabled) ReviewPlanOptions(customPlan.count, customPlan.newPercent)
    else ReviewPlanOptions(studyGoal.questionCount)
    val planModel: StudyPlanViewModel = viewModel(
        key = "study-plan:${category.name}:${state.datasetVersion.orEmpty()}",
        factory = remember(features, state.datasetVersion, progressModel) {
            viewModelFactory {
                initializer {
                    StudyPlanViewModel(
                        state.datasetVersion, features.questionRepository, features.studyReviewRepository, progressModel, planOptions,
                    )
                }
            }
        },
    )
    LaunchedEffect(planModel, planOptions) { planModel.setGoal(planOptions) }
    // Navigation must resume on Android's UI thread after a repository call suspends.
    val screenScope = rememberCoroutineScope { Dispatchers.Main.immediate }
    val driver = features.driverCenter
    val tabs = if (fullAccess) AppTab.entries.filter { it != AppTab.DRIVER || driver != null }
    else listOf(AppTab.DASHBOARD, AppTab.EXAM, AppTab.SETTINGS)
    var dashboardExamRequested by rememberSaveable { mutableStateOf(false) }
    val openDriverCenter = { navController.selectTab(AppTab.DRIVER) }
    val openDriverAssistant = {
        dashboardExamRequested = true
        openDriverCenter()
    }
    val startDriverStudy: (LicenseCategory) -> Unit = { target ->
        if (target == category && !features.isQa) navController.selectTab(AppTab.STUDY)
        else screenScope.launch {
            try {
                val available = features.categorySummaries?.invoke()?.first().orEmpty()
                    .any { it.category == target.name && it.questionCount > 0 }
                when {
                    available && target == category -> navController.selectTab(AppTab.STUDY)
                    available && onDriverStudyCategory != null -> onDriverStudyCategory(target)
                    else -> snackbar.showSnackbar("Pytania do nauki kategorii ${target.name} są jeszcze niedostępne.")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                snackbar.showSnackbar("Nie udało się otworzyć nauki. Spróbuj ponownie.")
            }
        }
    }
    var openingStudy by remember(planModel) { mutableStateOf(false) }
    val openCategories: (() -> Unit)? = features.categorySummaries?.let {
        { navController.navigate(CategoriesRoute) { launchSingleTop = true } }
    }
    val openSigns: (() -> Unit)? = features.roadSigns?.let {
        { navController.navigate(RoadSignsRoute) { launchSingleTop = true } }
    }
    val openTheory: (() -> Unit)? = features.theory?.let {
        { navController.navigate("theory") { launchSingleTop = true } }
    }
    val openTheoryTopics: (() -> Unit)? = features.theory?.let {
        { navController.navigate("theory?topics=true") { launchSingleTop = true } }
    }
    val openPlan: () -> Unit = { navController.navigate(PlanRoute) { launchSingleTop = true } }
    val openReadiness: () -> Unit = { navController.navigate(ReadinessRoute) { launchSingleTop = true } }
    val openSession: (String) -> Unit = { id ->
        navController.navigate("study/session/${Uri.encode(id)}") { launchSingleTop = true }
    }
    val openPremium: () -> Unit = { navController.navigate(PremiumOfferRoute) { launchSingleTop = true } }
    fun openPremiumScreen(route: String) {
        val destination = if (activePremium) route else PremiumOfferRoute
        navController.navigate(destination) { launchSingleTop = true }
    }
    fun startSession(emptyMessage: String, load: suspend () -> String?) {
        if (!openingStudy) {
            openingStudy = true
            val source = navController.currentBackStackEntry?.id
            screenScope.launch {
                try {
                    val session = load()
                    if (source == navController.currentBackStackEntry?.id) {
                        if (session != null) openSession(session)
                        else snackbar.showSnackbar(emptyMessage)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    snackbar.showSnackbar("Nie udało się otworzyć sesji. Spróbuj ponownie.")
                } finally {
                    openingStudy = false
                }
            }
        }
    }
    val openToday = {
        startSession("Nie ma teraz pytań do zaplanowania.") { planModel.openToday(planOptions) }
    }
    val openErrors = {
        if (activePremium) {
            startSession("Brak błędnych odpowiedzi do powtórki.") {
                val questions = (planModel.catalog.value as? ProgressLoad.Ready)?.data.orEmpty()
                features.studyReviewRepository.openErrors(questions, planOptions.count)
            }
        }
    }
    val density = LocalDensity.current
    val windowWidth = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
    val railTab = tab?.takeIf {
        windowWidth >= 840.dp && density.fontScale <= 1.3f && preferences?.onboardingCompleted == true
    }

    LaunchedEffect(openDriverExam, preferences?.onboardingCompleted, driver, fullAccess) {
        if (openDriverExam && preferences?.onboardingCompleted == true && driver != null) {
            if (fullAccess) openDriverCenter()
            else {
                openPremium()
                onDriverExamOpened()
            }
        }
    }
    LaunchedEffect(openStudy, preferences?.onboardingCompleted, fullAccess) {
        if (openStudy && preferences?.onboardingCompleted == true) {
            if (fullAccess) navController.selectTab(AppTab.STUDY) else openPremium()
            onStudyOpened()
        }
    }

    LaunchedEffect(fullAccess, tab) {
        if (!fullAccess && tab != null && tab !in tabs) navController.selectTab(AppTab.DASHBOARD)
    }

    LaunchedEffect(state.preferenceWriteFailed) {
        if (state.preferenceWriteFailed) {
            snackbar.showSnackbar("Nie udało się zapisać ustawień. Spróbuj ponownie.")
            onErrorShown()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            when {
                features.isQa -> CatalogModeBanner("Zdajko QA · Wersja testowa")
                features.isDemo -> CatalogModeBanner("DEMO · Dane syntetyczne")
            }
        },
        bottomBar = {
            if (railTab == null && preferences?.onboardingCompleted == true && tab != null) {
                AppNavigationBar(tab, tabs, navController::selectTab, compactDriver = fullAccess && driver != null && (windowWidth < 390.dp || density.fontScale > 1.3f))
            }
        },
    ) { padding ->
        if (railTab != null) {
            AppNavigationRail(railTab, tabs, navController::selectTab, Modifier.fillMaxHeight().padding(padding))
        }
        val content = Modifier
            .fillMaxSize()
            .padding(padding)
            .consumeWindowInsets(padding)
            .padding(start = if (railTab != null) 80.dp else 0.dp)

        when {
            preferences == null -> Box(content, contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.semantics { stateDescription = "Wczytywanie ustawień" },
                )
            }
            !preferences.onboardingCompleted -> OnboardingScreen(
                onComplete = onCompleteOnboarding,
                modifier = content,
                trial = monetized,
            )
            else -> NavHost(
                navController = navController,
                startDestination = AppTab.DASHBOARD.route,
                modifier = content,
                enterTransition = { fadeIn(tween(180)) },
                exitTransition = { fadeOut(tween(180)) },
            ) {
                composable(AppTab.DASHBOARD.route) {
                    if (!fullAccess) {
                        val results = features.trialResults?.collectAsStateWithLifecycle(emptyList())?.value.orEmpty()
                        TrialDashboard(
                            category, quota, results, openCategories,
                            onExam = { navController.openExam(ExamMode.WORD) },
                            onPremium = openPremium,
                            onResult = { navController.openResult(it) },
                        )
                    } else DashboardDestination(
                        model = progressModel,
                        planModel = planModel,
                        openingStudy = openingStudy,
                        onToday = openToday,
                        onPlan = openPlan,
                        driverCenter = driver?.let { center ->
                            { DriverDashboardShortcut(center.service, openDriverCenter, openDriverAssistant, startDriverStudy) }
                        },
                        onReadiness = openReadiness,
                        availability = state.questionAvailability,
                        category = category,
                        onCategories = openCategories,
                        onSigns = openSigns,
                        onTheory = openTheory,
                        onExam = { navController.openExam(it) },
                        onStudy = { resume ->
                            navController.selectTab(AppTab.STUDY)
                            if (resume) navController.currentBackStackEntry?.savedStateHandle?.set(StudyCollectionRequest, ResumeStudy)
                        },
                        onCollection = { collection ->
                            navController.selectTab(AppTab.STUDY)
                            navController.currentBackStackEntry?.savedStateHandle?.set(StudyCollectionRequest, collection.name)
                        },
                        onProgress = { navController.selectTab(AppTab.PROGRESS) },
                        onSettings = { navController.selectTab(AppTab.SETTINGS) },
                        onResult = { navController.openResult(it) },
                    )
                }
                features.theory?.let { theory ->
                    composable(TheoryCourseRoute, arguments = listOf(navArgument("topics") { type = NavType.BoolType; defaultValue = false })) { entry ->
                        PremiumGate(fullAccess, "Kurs teorii", openPremium, { navController.popBackStack() }) {
                            TheoryCourseDestination(theory, category, features.questionRepository, state.datasetVersion,
                                entry.arguments?.getBoolean("topics") == true,
                                onLesson = { navController.navigate("theory/lesson/${Uri.encode(it)}") { launchSingleTop = true } },
                                onTopic = { navController.navigate("theory/topic/${Uri.encode(it)}") { launchSingleTop = true } },
                                onBack = { navController.popBackStack() },
                            )
                        }
                    }
                    composable(TheoryLessonRoute, arguments = listOf(navArgument("lessonId") { type = NavType.StringType })) { entry ->
                        PremiumGate(fullAccess, "Lekcja teorii", openPremium, { navController.popBackStack() }) {
                            TheoryLessonDestination(theory, category, requireNotNull(entry.arguments?.getString("lessonId"))) {
                                navController.popBackStack()
                            }
                        }
                    }
                    composable(TheoryTopicRoute, arguments = listOf(navArgument("topicId") { type = NavType.StringType })) { entry ->
                        PremiumGate(fullAccess, "Nauka teorii", openPremium, { navController.popBackStack() }) {
                            TopicStudyDestination(state.datasetVersion, features, category, requireNotNull(entry.arguments?.getString("topicId")),
                                onBack = { navController.popBackStack() }, onStats = { navController.selectTab(AppTab.PROGRESS) }, speech = speech)
                        }
                    }
                }
                features.roadSigns?.let { roadSigns ->
                    composable(RoadSignsRoute) {
                        PremiumGate(fullAccess, "Znaki drogowe", openPremium, { navController.popBackStack() }) {
                            RoadSignsDestination(roadSigns) { navController.popBackStack() }
                        }
                    }
                }
                features.categorySummaries?.let { summaries ->
                    composable(CategoriesRoute) {
                        CategoryDestination(
                            active = category,
                            observeSummaries = summaries,
                            qaPicker = features.isQa || monetized,
                            onSelect = { chosen ->
                                if (category == chosen) navController.selectTab(AppTab.DASHBOARD)
                                else onCategoryChange(chosen)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }
                }
                composable("modes") {
                    LaunchedEffect(Unit) {
                        navController.popBackStack()
                        navController.selectTab(AppTab.EXAM)
                    }
                }
                if (driver != null) composable(AppTab.DRIVER.route) {
                    PremiumGate(fullAccess, "Centrum kierowcy", openPremium, { navController.popBackStack() }) {
                        DriverCenterDestination(
                            driver, category,
                            openExam = openDriverExam || dashboardExamRequested,
                            examOpened = { dashboardExamRequested = false; onDriverExamOpened() },
                            onStudy = startDriverStudy,
                        )
                    }
                }
                composable(AppTab.SETTINGS.route) {
                    val versionName = if (features.isQa) BuildConfig.VERSION_NAME else BuildConfig.VERSION_NAME.substringBefore('-')
                    SettingsDestination(
                        appearance = preferences.appearance,
                        onAppearanceChange = onAppearanceChange,
                        version = state.datasetVersion,
                        features = features,
                        appVersion = "$versionName (${BuildConfig.VERSION_CODE})" +
                            if (features.catalogPreviewSettings != null) " · TEST" else "",
                        privacyUrl = BuildConfig.PLAY_PRIVACY_URL.ifEmpty { null },
                        onDownload = { navController.navigate(MediaDownloadRoute) },
                        onPremium = openPremium.takeIf { premium != null },
                        premiumActive = activePremium,
                        premiumDetails = if (premium == null) null else {
                            { PremiumAccessDetails(currentBilling, currentPromo, openPremium) }
                        },
                        showOffline = fullAccess,
                        category = category,
                        onCategories = openCategories,
                        onTestTools = features.catalogPreviewSettings?.let { { navController.navigate(TestToolsRoute) } },
                    )
                }
                composable(AppTab.PROGRESS.route) {
                    PremiumGate(fullAccess, "Postępy", openPremium, { navController.popBackStack() }) {
                        val readiness by planModel.readiness.collectAsStateWithLifecycle()
                        ProgressScreen(
                            model = progressModel,
                            isDemo = features.isDemo,
                            onBack = null,
                            onAttemptClick = { navController.openResult(it) },
                            onStudy = { navController.selectTab(AppTab.STUDY) },
                            insights = (readiness as? ProgressLoad.Ready)?.data?.insights,
                            onReadiness = openReadiness,
                            onPremiumStats = if (premium == null) null else { { openPremiumScreen(PremiumStatisticsRoute) } },
                        )
                    }
                }
                composable(HistoryRoute) {
                    PremiumGate(fullAccess, "Historia egzaminów", openPremium, { navController.popBackStack() }) {
                        ProgressScreen(
                            model = progressModel,
                            isDemo = features.isDemo,
                            onBack = { navController.popBackStack() },
                            onAttemptClick = { navController.openResult(it) },
                            onStudy = { navController.selectTab(AppTab.STUDY) },
                            showHistoryInitially = true,
                        )
                    }
                }
                composable(AppTab.STUDY.route) { entry ->
                    PremiumGate(fullAccess, "Nauka", openPremium, { navController.popBackStack() }) {
                        val requested by entry.savedStateHandle.getStateFlow<String?>(StudyCollectionRequest, null).collectAsStateWithLifecycle()
                        StudyDestination(
                            datasetVersion = state.datasetVersion,
                            features = features,
                            category = category,
                            onBack = { navController.popBackStack() },
                            onStats = { navController.selectTab(AppTab.PROGRESS) },
                            requestedCollection = StudyCollection.entries.firstOrNull { it.name == requested },
                            resumeStudy = requested == ResumeStudy,
                            onCollectionHandled = { entry.savedStateHandle.set<String?>(StudyCollectionRequest, null) },
                            onPlan = openPlan,
                            onTraining = if (premium == null) null else { { openPremiumScreen(PremiumTrainingRoute) } },
                            onSigns = openSigns,
                            onTheory = openTheory,
                            onTheoryTopics = openTheoryTopics,
                            speech = speech,
                        )
                    }
                }
                composable(
                    route = ReviewRoute,
                    arguments = listOf(
                        navArgument("version") { type = NavType.StringType },
                        navArgument("ids") { type = NavType.StringType },
                    ),
                ) { entry ->
                    PremiumGate(fullAccess, "Powtórka błędów", openPremium, { navController.popBackStack() }) {
                        val version = requireNotNull(entry.arguments?.getString("version"))
                        val ids = JSONArray(requireNotNull(entry.arguments?.getString("ids")))
                        StudyDestination(
                            datasetVersion = version,
                            features = features,
                            category = category,
                            initialMistakeIds = List(ids.length(), ids::getString).toSet(),
                            onBack = { navController.popBackStack() },
                            onStats = { navController.selectTab(AppTab.PROGRESS) },
                            speech = speech,
                        )
                    }
                }
                composable(PlanRoute) {
                    PremiumGate(fullAccess, "Plan nauki", openPremium, { navController.popBackStack() }) {
                        val plan by planModel.plan.collectAsStateWithLifecycle()
                        StudyPlanScreen(
                            plan, studyGoal, onStudyGoalChange, openToday, openSession,
                            onBack = { navController.popBackStack() },
                            onRetry = planModel::reload,
                            opening = openingStudy,
                            customGoal = planOptions.count.takeIf { planOptions.newPercent != null },
                            onPersonalize = if (premium == null) null else { { openPremiumScreen(PremiumPlanRoute) } },
                        )
                    }
                }
                composable(ReadinessRoute) {
                    PremiumGate(fullAccess, "Gotowość do egzaminu", openPremium, { navController.popBackStack() }) {
                        val readiness by planModel.readiness.collectAsStateWithLifecycle()
                        ExamReadinessScreen(
                            readiness, onBack = { navController.popBackStack() }, onRetry = planModel::reload,
                            onPlan = openPlan, onExam = { navController.openExam(ExamMode.WORD) },
                        )
                    }
                }
                composable(SmartSessionRoute, arguments = listOf(navArgument("sessionId") { type = NavType.StringType })) { entry ->
                    PremiumGate(fullAccess, "Sesja nauki", openPremium, { navController.popBackStack() }) {
                        val id = requireNotNull(entry.arguments?.getString("sessionId"))
                        val sessionModel: ReviewSessionViewModel = viewModel(
                            key = "review-session:$id:${state.datasetVersion.orEmpty()}",
                            factory = remember(id, planModel, features) {
                                viewModelFactory {
                                    initializer {
                                        ReviewSessionViewModel(
                                            id, state.datasetVersion.orEmpty(), planModel.catalog, features.studyReviewRepository,
                                            features.studyProgressRepository,
                                        )
                                    }
                                }
                            },
                        )
                        ReviewSessionScreen(
                            model = sessionModel,
                            media = features.mediaRepository,
                            onBack = { navController.popBackStack() },
                            onReloadCatalog = planModel::reload,
                            premiumActive = activePremium,
                            theory = features.theory?.content,
                            speech = speech,
                            onPremium = openPremium,
                            onPlan = {
                                navController.popBackStack()
                                if (navController.currentDestination?.route != PlanRoute) openPlan()
                            },
                        )
                    }
                }
                if (premium != null) {
                    composable(PremiumOfferRoute) {
                        val model: PremiumViewModel = viewModel(factory = remember(premium) {
                            viewModelFactory { initializer { PremiumViewModel(premium) } }
                        })
                        PremiumDestination(model, BuildConfig.PLAY_PRIVACY_URL) { navController.popBackStack() }
                    }
                    composable(PremiumTrainingRoute) {
                        if (activePremium) {
                            val catalog by planModel.catalog.collectAsStateWithLifecycle()
                            TrainingScreen(catalog, features.studyReviewRepository, openSession, planModel::reload) {
                                navController.popBackStack()
                            }
                        } else PremiumLocked("Trening PRO", openPremium) { navController.popBackStack() }
                    }
                    composable(PremiumStatisticsRoute) {
                        if (activePremium) {
                            val history by progressModel.history.collectAsStateWithLifecycle()
                            val catalog by planModel.catalog.collectAsStateWithLifecycle()
                            PremiumAnalyticsScreen(
                                catalog, history, features.studyReviewRepository,
                                onBack = { navController.popBackStack() }, onReload = planModel::reload,
                                onPlan = openPlan, onErrors = openErrors, errorSessionOpening = openingStudy,
                            )
                        } else PremiumLocked("Statystyki Premium", openPremium) { navController.popBackStack() }
                    }
                    composable(PremiumPlanRoute) {
                        if (activePremium) {
                            // The catalog subscription is also used when starting a session from this screen directly.
                            val catalog by planModel.catalog.collectAsStateWithLifecycle()
                            PremiumPlanScreen(
                                customPlan, onPremiumPlanChange, openErrors, openingStudy,
                                onBack = { navController.popBackStack() },
                                errorsAvailable = (catalog as? ProgressLoad.Ready)?.data?.isNotEmpty() == true,
                            )
                        } else PremiumLocked("Własny plan nauki", openPremium) { navController.popBackStack() }
                    }
                }
                composable(AppTab.EXAM.route) { entry ->
                    val requested by entry.savedStateHandle.getStateFlow<String?>(ExamModeRequest, null).collectAsStateWithLifecycle()
                    ExamScreen(
                        questionRepository = features.questionRepository,
                        examRepository = features.examRepository,
                        mediaRepository = features.mediaRepository,
                        isDemo = features.isDemo,
                        preferredMode = preferences.examMode,
                        category = category,
                        allowQuick = fullAccess,
                        quota = quota,
                        onPremium = openPremium.takeUnless { fullAccess },
                        requestedMode = ExamMode.entries.firstOrNull { it.name == requested },
                        onModeRequestHandled = { entry.savedStateHandle.set<String?>(ExamModeRequest, null) },
                        onRunningChanged = { running ->
                            if (running) focusedExam = entry.id
                            else if (focusedExam == entry.id) focusedExam = null
                        },
                        onModeSelected = onExamModeChange,
                        onBack = { navController.popBackStack() },
                        onResult = { id ->
                            justCompleted = id
                            navController.navigate("result/${Uri.encode(id)}") {
                                popUpTo(AppTab.EXAM.route) { inclusive = true }
                                launchSingleTop = true
                            }
                        },
                    )
                }
                composable(
                    route = ResultRoute,
                    arguments = listOf(navArgument("attemptId") { type = NavType.StringType }),
                ) { entry ->
                    val id = requireNotNull(entry.arguments?.getString("attemptId"))
                    val trialResults = if (fullAccess || id == justCompleted) emptyList()
                    else features.trialResults?.collectAsStateWithLifecycle(initialValue = null)?.value
                    if (trialResults == null) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    } else if (fullAccess || id == justCompleted || trialResults.any { it.session.id == id }) {
                        ExamResultScreen(
                            attemptId = id,
                            trialReview = !fullAccess,
                            examRepository = features.examRepository,
                            questionRepository = features.questionRepository,
                            isDemo = features.isDemo,
                            onBack = { navController.popBackStack() },
                            onNewExam = { navController.openExam(it) },
                            onStudy = { navController.selectTab(AppTab.STUDY) },
                            onHistory = {
                                val previous = navController.previousBackStackEntry?.destination?.route
                                if (previous == HistoryRoute || previous == AppTab.PROGRESS.route) {
                                    navController.popBackStack()
                                } else {
                                    navController.navigate(HistoryRoute) {
                                        popUpTo(AppTab.DASHBOARD.route)
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onPracticeMistakes = { version, ids ->
                                val encodedIds = Uri.encode(JSONArray(ids.toList().sorted()).toString())
                                navController.navigate("study/review/${Uri.encode(version)}?ids=$encodedIds")
                            },
                        )
                    } else PremiumLocked("Wynik egzaminu", openPremium) { navController.popBackStack() }
                }
                features.catalogPreviewSettings?.let { catalogSettings ->
                    composable(TestToolsRoute) {
                        TestToolsScreen(
                            catalogSettings = catalogSettings,
                            downloader = features.mediaDownloader?.takeIf { it.version == state.datasetVersion },
                            onMediaPacks = { navController.navigate(MediaPacksRoute) },
                            onBack = { navController.popBackStack() },
                        )
                    }
                    composable(MediaPacksRoute) {
                        MediaPackScreen(
                            datasetVersion = state.datasetVersion,
                            installMediaPack = features.installMediaPack,
                            onBack = { navController.popBackStack() },
                            onBulkImport = features.mediaFolderImport?.let { { navController.navigate(MediaFolderRoute) } },
                        )
                    }
                    features.mediaFolderImport?.let { importer ->
                        composable(MediaFolderRoute) {
                            val version = state.datasetVersion
                            if (version == null) {
                                MediaPackScreen(null, features.installMediaPack, { navController.popBackStack() })
                            } else {
                                MediaFolderScreen(version, importer) { navController.popBackStack() }
                            }
                        }
                    }
                }
                features.mediaDownloader?.let { downloader ->
                    composable(MediaDownloadRoute) {
                        PremiumGate(fullAccess, "Multimedia offline", openPremium, { navController.popBackStack() }) {
                            if (state.datasetVersion == downloader.version) {
                                MediaDownloadScreen(downloader, showTestSetup = features.catalogPreviewSettings != null) {
                                    navController.popBackStack()
                                }
                            } else {
                                LaunchedEffect(Unit) { navController.popBackStack() }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PremiumGate(available: Boolean, title: String, onPremium: () -> Unit, onBack: () -> Unit, content: @Composable () -> Unit) {
    if (available) content() else PremiumLocked(title, onPremium, onBack)
}

@Composable
private fun AppNavigationRail(selectedTab: AppTab, tabs: List<AppTab>, onSelect: (AppTab) -> Unit, modifier: Modifier) {
    NavigationRail(modifier.width(80.dp), windowInsets = WindowInsets(0, 0, 0, 0)) {
        tabs.forEach { tab ->
            NavigationRailItem(
                selected = tab == selectedTab,
                onClick = { onSelect(tab) },
                icon = { PrawkoIcon(symbol = tab.icon) },
                label = { Text(tab.label) },
            )
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun AppNavigationBar(selectedTab: AppTab, tabs: List<AppTab>, onSelect: (AppTab) -> Unit, compactDriver: Boolean) {
    var showMore by rememberSaveable { mutableStateOf(false) }
    val moreTabs = listOf(AppTab.DRIVER, AppTab.SETTINGS)
    if (showMore && compactDriver) {
        ModalBottomSheet(onDismissRequest = { showMore = false }) {
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 22.dp)) {
                ActionTile("Centrum kierowcy", PrawkoSymbol.ARCHIVE, { showMore = false; onSelect(AppTab.DRIVER) }, Modifier.fillMaxWidth().testTag("driver-center-more"))
                ActionTile("Ustawienia", PrawkoSymbol.SETTINGS, { showMore = false; onSelect(AppTab.SETTINGS) }, Modifier.fillMaxWidth())
            }
        }
    }
    Column {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
            val fontScale = LocalDensity.current.fontScale
            tabs.filterNot { compactDriver && it in moreTabs }.forEach { tab ->
                NavigationBarItem(
                    selected = tab == selectedTab,
                    onClick = { onSelect(tab) },
                    modifier = if (fontScale > 1.3f && tab != selectedTab) Modifier.semantics {
                        contentDescription = tab.label
                    } else Modifier,
                    icon = { PrawkoIcon(symbol = tab.icon, modifier = Modifier.size(22.dp)) },
                    label = {
                        Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                    },
                    alwaysShowLabel = fontScale <= 1.3f,
                    colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.secondaryContainer),
                )
            }
            if (compactDriver) NavigationBarItem(
                selected = selectedTab in moreTabs,
                onClick = { showMore = true },
                icon = { PrawkoIcon(PrawkoSymbol.LIST, Modifier.size(22.dp)) },
                label = { Text("Więcej", style = MaterialTheme.typography.labelSmall) },
                colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.secondaryContainer),
            )
        }
    }
}

private fun NavHostController.selectTab(tab: AppTab) {
    if (currentDestination?.route == tab.route) return

    navigate(tab.route) {
        popUpTo(AppTab.DASHBOARD.route) { saveState = AppTab.entries.any { it.route == currentDestination?.route } }
        restoreState = true
        launchSingleTop = true
    }
}

private fun NavHostController.openExam(mode: ExamMode) {
    selectTab(AppTab.EXAM)
    currentBackStackEntry?.savedStateHandle?.set(ExamModeRequest, mode.name)
}

private fun NavHostController.openResult(id: String) = navigate("result/${Uri.encode(id)}") { launchSingleTop = true }
