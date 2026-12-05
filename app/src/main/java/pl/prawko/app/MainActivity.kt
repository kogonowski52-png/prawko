package pl.prawko.app

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import pl.prawko.app.data.drivercenter.OpenDriverExamExtra
import pl.prawko.app.domain.Appearance
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.ui.PrawkoViewModel
import pl.prawko.app.ui.drivercenter.DriverCenterFeature
import pl.prawko.app.ui.navigation.PrawkoApp
import pl.prawko.app.ui.navigation.PrawkoFeatures
import pl.prawko.app.ui.signs.RoadSignsFeature
import pl.prawko.app.ui.theme.PrawkoTheme

class MainActivity : ComponentActivity() {
    private val container get() = (application as PrawkoApplication).container
    private val openDriverExam = MutableStateFlow(false)

    private val viewModel by viewModels<PrawkoViewModel> {
        viewModelFactory {
            initializer {
                PrawkoViewModel(container.preferencesRepository, container::questions)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleDriverIntent(intent)

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val driverExamRequested by openDriverExam.collectAsStateWithLifecycle()
            var studyCategory by rememberSaveable { mutableStateOf<LicenseCategory?>(null) }
            val category = state.preferences?.category ?: LicenseCategory.B
            val features = remember(category) {
                val progress = container.studyProgress(category)
                val exams = container.exams(category)
                val premium = container.premium
                PrawkoFeatures(
                    questionRepository = container.questions(category),
                    studyProgressRepository = progress,
                    studyReviewRepository = container.studyReviews(progress),
                    examRepository = exams,
                    mediaRepository = container.mediaRepository,
                    isDemo = BuildConfig.PRAWKO_DEMO,
                    isQa = BuildConfig.PRAWKO_QA,
                    installMediaPack = { version, input, checksum ->
                        container.mediaRepository.installPack(version, input, checksum).fileCount
                    },
                    driverCenter = DriverCenterFeature(container.driverCenter),
                    catalogPreviewSettings = container.catalogPreview?.settings,
                    mediaFolderImport = if (container.catalogPreview != null) container.mediaFolderImport else null,
                    mediaDownloader = container.mediaDownloader.takeIf { category == LicenseCategory.B },
                    premium = premium,
                    trialQuota = premium?.let { container.trialQuota() },
                    trialResults = premium?.let { exams.observeResults(onlyTrials = true) },
                    categorySummaries = if (BuildConfig.PRAWKO_DEMO) null else container::categorySummaries,
                    theory = container.theory,
                    roadSigns = RoadSignsFeature(container.roadSigns, container.roadSignAssets::catalog, container.roadSignAssets::bitmap),
                )
            }
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (state.preferences?.appearance) {
                Appearance.LIGHT -> false
                Appearance.DARK -> true
                Appearance.SYSTEM, null -> systemDark
            }

            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }

            PrawkoTheme(darkTheme = darkTheme) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    key(category) {
                        PrawkoApp(
                            state = state,
                            features = features,
                            onCompleteOnboarding = viewModel::completeOnboarding,
                            onAppearanceChange = viewModel::setAppearance,
                            onExamModeChange = viewModel::setExamMode,
                            onStudyGoalChange = viewModel::setStudyGoal,
                            onPremiumPlanChange = viewModel::setPremiumPlan,
                            onStudySpeechRateChange = viewModel::setStudySpeechRate,
                            onAutomaticStudySpeechChange = viewModel::setAutomaticStudySpeech,
                            onErrorShown = {
                                studyCategory = null
                                viewModel.clearError()
                            },
                            onCategoryChange = viewModel::setCategory,
                            openDriverExam = driverExamRequested,
                            onDriverExamOpened = { openDriverExam.value = false },
                            openStudy = studyCategory == category,
                            onStudyOpened = { studyCategory = null },
                            onDriverStudyCategory = { chosen ->
                                studyCategory = chosen
                                viewModel.setCategory(chosen)
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDriverIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                container.driverCenter.refreshReminders()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("DriverExamReminder", "Could not refresh exam reminders", error)
            }
        }
    }

    private fun handleDriverIntent(intent: Intent) {
        if (intent.getBooleanExtra(OpenDriverExamExtra, false)) {
            intent.removeExtra(OpenDriverExamExtra)
            openDriverExam.value = true
        }
    }
}
