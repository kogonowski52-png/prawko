package pl.prawko.app.domain

import kotlinx.coroutines.flow.Flow
import pl.prawko.app.domain.exam.ExamMode
import pl.prawko.app.domain.study.StudyGoal
import pl.prawko.app.domain.study.PremiumPlanSettings

enum class Appearance {
    SYSTEM,
    LIGHT,
    DARK,
}

data class UserPreferences(
    val onboardingCompleted: Boolean = false,
    val appearance: Appearance = Appearance.SYSTEM,
    val examMode: ExamMode = ExamMode.WORD,
    val studyGoal: StudyGoal = StudyGoal.STANDARD,
    val premiumPlan: PremiumPlanSettings = PremiumPlanSettings(),
    val category: LicenseCategory = LicenseCategory.B,
)

interface PreferencesRepository {
    val preferences: Flow<UserPreferences>

    suspend fun setCategory(category: LicenseCategory)

    suspend fun completeOnboarding()

    suspend fun setAppearance(appearance: Appearance)

    suspend fun setExamMode(mode: ExamMode)

    suspend fun setStudyGoal(goal: StudyGoal)

    suspend fun setPremiumPlan(plan: PremiumPlanSettings)
}
