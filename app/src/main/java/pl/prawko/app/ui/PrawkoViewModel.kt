package pl.prawko.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pl.prawko.app.domain.Appearance
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.PreferencesRepository
import pl.prawko.app.domain.QuestionAvailability
import pl.prawko.app.domain.QuestionRepository
import pl.prawko.app.domain.UserPreferences
import pl.prawko.app.domain.exam.ExamMode
import pl.prawko.app.domain.study.StudyGoal
import pl.prawko.app.domain.study.PremiumPlanSettings
import pl.prawko.app.domain.study.StudySpeechRate

data class PrawkoUiState(
    val preferences: UserPreferences? = null,
    val questionAvailability: QuestionAvailability = QuestionAvailability.UNAVAILABLE,
    val datasetVersion: String? = null,
    val preferenceWriteFailed: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class PrawkoViewModel(
    private val preferencesRepository: PreferencesRepository,
    questions: (LicenseCategory) -> QuestionRepository,
) : ViewModel() {
    private val preferenceWriteFailed = MutableStateFlow(false)

    val uiState: StateFlow<PrawkoUiState> = combine(
        preferencesRepository.preferences.flatMapLatest { preferences ->
            questions(preferences.category).activeDatasetVersion.map { version ->
                PrawkoUiState(
                    preferences = preferences,
                    questionAvailability = if (version == null) QuestionAvailability.UNAVAILABLE else QuestionAvailability.AVAILABLE,
                    datasetVersion = version,
                )
            }
        },
        preferenceWriteFailed,
    ) { state, writeFailed ->
        state.copy(preferenceWriteFailed = writeFailed)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PrawkoUiState(),
    )

    fun setCategory(category: LicenseCategory) = savePreference { preferencesRepository.setCategory(category) }

    fun completeOnboarding() = savePreference { preferencesRepository.completeOnboarding() }

    fun setAppearance(appearance: Appearance) =
        savePreference { preferencesRepository.setAppearance(appearance) }

    fun setExamMode(mode: ExamMode) = savePreference { preferencesRepository.setExamMode(mode) }

    fun setStudyGoal(goal: StudyGoal) = savePreference { preferencesRepository.setStudyGoal(goal) }

    fun setPremiumPlan(plan: PremiumPlanSettings) = savePreference { preferencesRepository.setPremiumPlan(plan) }

    fun setStudySpeechRate(rate: StudySpeechRate) = savePreference { preferencesRepository.setStudySpeechRate(rate) }

    fun setAutomaticStudySpeech(enabled: Boolean) = savePreference { preferencesRepository.setAutomaticStudySpeech(enabled) }

    fun clearError() {
        preferenceWriteFailed.value = false
    }

    private fun savePreference(write: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                write()
            } catch (_: IOException) {
                preferenceWriteFailed.value = true
            }
        }
    }
}
