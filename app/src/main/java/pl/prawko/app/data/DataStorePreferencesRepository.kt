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
import kotlinx.coroutines.flow.onStart
import pl.prawko.app.domain.Appearance
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.PreferencesRepository
import pl.prawko.app.domain.UserPreferences
import pl.prawko.app.domain.exam.ExamMode
import pl.prawko.app.domain.study.MaxStudyQuestions
import pl.prawko.app.domain.study.PremiumPlanSettings
import pl.prawko.app.domain.study.StudyGoal
import pl.prawko.app.domain.study.StudySpeechRate
import pl.prawko.app.domain.study.StudySpeechSettings

internal val Context.prawkoPreferences by preferencesDataStore(name = "prawko_preferences")

internal class DataStorePreferencesRepository(
    private val dataStore: DataStore<Preferences>,
    private val availableCategories: (suspend () -> Set<LicenseCategory>)? = null,
) : PreferencesRepository {
    override val preferences: Flow<UserPreferences> = dataStore.data
        .onStart {
            if (availableCategories != null) {
                val available = availableCategories()
                dataStore.edit { stored ->
                    val saved = stored.activeCategory()
                    if (saved != LicenseCategory.B && saved !in available) {
                        stored[ActiveCategory] = LicenseCategory.B.name
                    }
                }
            }
        }
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { stored ->
            val category = stored.activeCategory()
            UserPreferences(
                category = category,
                onboardingCompleted = stored[OnboardingCompleted] ?: false,
                appearance = Appearance.entries.firstOrNull { it.name == stored[AppearanceMode] }
                    ?: Appearance.SYSTEM,
                examMode = ExamMode.entries.firstOrNull { it.name == stored[category.examMode()] } ?: ExamMode.WORD,
                studyGoal = StudyGoal.entries.firstOrNull { it.questionCount == stored[category.dailyGoal()] } ?: StudyGoal.STANDARD,
                premiumPlan = PremiumPlanSettings(
                    enabled = stored[category.customEnabled()] ?: false,
                    count = stored[category.customCount()]?.coerceIn(1, MaxStudyQuestions) ?: 40,
                    newPercent = stored[category.customShare()]?.coerceIn(0, 100) ?: 50,
                ),
                studySpeech = StudySpeechSettings(
                    StudySpeechRate.entries.firstOrNull { it.name == stored[SpeechRate] } ?: StudySpeechRate.NORMAL,
                    stored[AutomaticSpeech] ?: false,
                ),
            )
        }

    override suspend fun setCategory(category: LicenseCategory) {
        if (availableCategories != null && category !in availableCategories()) return
        dataStore.edit { stored -> stored[ActiveCategory] = category.name }
    }

    override suspend fun completeOnboarding() {
        dataStore.edit { stored -> stored[OnboardingCompleted] = true }
    }

    override suspend fun setAppearance(appearance: Appearance) {
        dataStore.edit { stored -> stored[AppearanceMode] = appearance.name }
    }

    override suspend fun setExamMode(mode: ExamMode) {
        dataStore.edit { stored -> stored[stored.activeCategory().examMode()] = mode.name }
    }

    override suspend fun setStudyGoal(goal: StudyGoal) {
        dataStore.edit { stored -> stored[stored.activeCategory().dailyGoal()] = goal.questionCount }
    }

    override suspend fun setPremiumPlan(plan: PremiumPlanSettings) {
        dataStore.edit { stored ->
            val category = stored.activeCategory()
            stored[category.customEnabled()] = plan.enabled
            stored[category.customCount()] = plan.count
            stored[category.customShare()] = plan.newPercent
        }
    }

    override suspend fun setStudySpeechRate(rate: StudySpeechRate) {
        dataStore.edit { it[SpeechRate] = rate.name }
    }

    override suspend fun setAutomaticStudySpeech(enabled: Boolean) {
        dataStore.edit { it[AutomaticSpeech] = enabled }
    }

    private fun Preferences.activeCategory() = LicenseCategory.entries.firstOrNull { it.name == this[ActiveCategory] }
        ?: LicenseCategory.B

    private fun LicenseCategory.key(name: String): String = if (this == LicenseCategory.B) name else "$name.${this.name}"
    private fun LicenseCategory.examMode() = stringPreferencesKey(key("exam_mode"))
    private fun LicenseCategory.dailyGoal() = intPreferencesKey(key("study_daily_goal"))
    private fun LicenseCategory.customEnabled() = booleanPreferencesKey(key("custom_plan_enabled"))
    private fun LicenseCategory.customCount() = intPreferencesKey(key("custom_plan_count"))
    private fun LicenseCategory.customShare() = intPreferencesKey(key("custom_plan_share"))

    private companion object {
        val ActiveCategory = stringPreferencesKey("active_category")
        val OnboardingCompleted = booleanPreferencesKey("onboarding_completed")
        val AppearanceMode = stringPreferencesKey("appearance")
        val SpeechRate = stringPreferencesKey("study_speech_rate")
        val AutomaticSpeech = booleanPreferencesKey("study_speech_automatic")
    }
}
