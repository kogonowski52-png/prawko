package pl.prawko.app.domain

import kotlinx.coroutines.flow.Flow
import pl.prawko.app.domain.exam.ExamMode

enum class Appearance {
    SYSTEM,
    LIGHT,
    DARK,
}

data class UserPreferences(
    val onboardingCompleted: Boolean = false,
    val appearance: Appearance = Appearance.SYSTEM,
    val examMode: ExamMode = ExamMode.WORD,
)

interface PreferencesRepository {
    val preferences: Flow<UserPreferences>

    suspend fun completeOnboarding()

    suspend fun setAppearance(appearance: Appearance)

    suspend fun setExamMode(mode: ExamMode)
}
