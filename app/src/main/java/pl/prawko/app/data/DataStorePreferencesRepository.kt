package pl.prawko.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import pl.prawko.app.domain.Appearance
import pl.prawko.app.domain.PreferencesRepository
import pl.prawko.app.domain.UserPreferences
import pl.prawko.app.domain.exam.ExamMode
import pl.prawko.app.domain.study.MaxStudyQuestions
import pl.prawko.app.domain.study.PremiumPlanSettings
import pl.prawko.app.domain.study.StudyGoal

internal val Context.prawkoPreferences by preferencesDataStore(name = "prawko_preferences")

internal class DataStorePreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) : PreferencesRepository {
    override val preferences: Flow<UserPreferences> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { stored ->
            UserPreferences(
                onboardingCompleted = stored[OnboardingCompleted] ?: false,
                appearance = Appearance.entries.firstOrNull { it.name == stored[AppearanceMode] }
                    ?: Appearance.SYSTEM,
                examMode = ExamMode.entries.firstOrNull { it.name == stored[LastExamMode] } ?: ExamMode.WORD,
                studyGoal = StudyGoal.entries.firstOrNull { it.questionCount == stored[StudyDailyGoal] } ?: StudyGoal.STANDARD,
                premiumPlan = PremiumPlanSettings(
                    enabled = stored[CustomPlanEnabled] ?: false,
                    count = stored[CustomPlanCount]?.coerceIn(1, MaxStudyQuestions) ?: 40,
                    newPercent = stored[CustomPlanShare]?.coerceIn(0, 100) ?: 50,
                ),
            )
        }

    override suspend fun completeOnboarding() {
        dataStore.edit { stored -> stored[OnboardingCompleted] = true }
    }

    override suspend fun setAppearance(appearance: Appearance) {
        dataStore.edit { stored -> stored[AppearanceMode] = appearance.name }
    }

    override suspend fun setExamMode(mode: ExamMode) {
        dataStore.edit { stored -> stored[LastExamMode] = mode.name }
    }

    override suspend fun setStudyGoal(goal: StudyGoal) {
        dataStore.edit { stored -> stored[StudyDailyGoal] = goal.questionCount }
    }

    override suspend fun setPremiumPlan(plan: PremiumPlanSettings) {
        dataStore.edit { stored ->
            stored[CustomPlanEnabled] = plan.enabled
            stored[CustomPlanCount] = plan.count
            stored[CustomPlanShare] = plan.newPercent
        }
    }

    private companion object {
        val CustomPlanEnabled = booleanPreferencesKey("custom_plan_enabled")
        val CustomPlanCount = intPreferencesKey("custom_plan_count")
        val CustomPlanShare = intPreferencesKey("custom_plan_share")
        val StudyDailyGoal = intPreferencesKey("study_daily_goal")
        val OnboardingCompleted = booleanPreferencesKey("onboarding_completed")
        val AppearanceMode = stringPreferencesKey("appearance")
        val LastExamMode = stringPreferencesKey("exam_mode")
    }
}
