package pl.prawko.app.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pl.prawko.app.domain.Appearance
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.UserPreferences
import pl.prawko.app.domain.exam.ExamMode
import pl.prawko.app.domain.study.StudyGoal
import pl.prawko.app.domain.study.PremiumPlanSettings
import pl.prawko.app.domain.study.StudySpeechRate
import pl.prawko.app.domain.study.StudySpeechSettings

class DataStorePreferencesRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun onboardingAppearanceExamModeAndDailyGoalSurviveReopeningPreferences() = runTest {
        val file = File(folder.root, "prawko.preferences_pb")
        val firstStoreJob = Job()
        val firstStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(coroutineContext + firstStoreJob),
            produceFile = { file },
        )

        try {
            val repository = DataStorePreferencesRepository(firstStore)
            assertEquals(UserPreferences(), repository.preferences.first())
            repository.completeOnboarding()
            repository.setAppearance(Appearance.DARK)
            repository.setExamMode(ExamMode.QUICK)
            repository.setStudyGoal(StudyGoal.INTENSIVE)
            repository.setPremiumPlan(PremiumPlanSettings(true, 36, 75))
            repository.setStudySpeechRate(StudySpeechRate.FAST)
            repository.setCategory(LicenseCategory.C)
            assertEquals(StudyGoal.STANDARD, repository.preferences.first().studyGoal)
            assertEquals(PremiumPlanSettings(), repository.preferences.first().premiumPlan)
            repository.setStudyGoal(StudyGoal.LIGHT)
            repository.setAutomaticStudySpeech(true)
        } finally {
            firstStoreJob.cancelAndJoin()
        }

        val reopenedStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { file },
        )
        val reopenedRepository = DataStorePreferencesRepository(reopenedStore)
        assertEquals(LicenseCategory.C, reopenedRepository.preferences.first().category)
        assertEquals(StudyGoal.LIGHT, reopenedRepository.preferences.first().studyGoal)
        assertEquals(StudySpeechSettings(StudySpeechRate.FAST, true), reopenedRepository.preferences.first().studySpeech)
        reopenedRepository.setCategory(LicenseCategory.B)
        assertEquals(
            UserPreferences(onboardingCompleted = true, appearance = Appearance.DARK, examMode = ExamMode.QUICK, studyGoal = StudyGoal.INTENSIVE,
                premiumPlan = PremiumPlanSettings(true, 36, 75),
                studySpeech = StudySpeechSettings(StudySpeechRate.FAST, true),
            ),
            reopenedRepository.preferences.first(),
        )
    }

    @Test
    fun qaFallsBackToBForHiddenOrUnavailableChoicesAndKeepsCategoryPreferences() = runTest {
        val file = File(folder.root, "qa.preferences_pb")
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
        val legacy = DataStorePreferencesRepository(store)
        legacy.setStudyGoal(StudyGoal.INTENSIVE)
        legacy.setCategory(LicenseCategory.A1)
        legacy.setStudyGoal(StudyGoal.LIGHT)
        legacy.setExamMode(ExamMode.QUICK)
        val qa = DataStorePreferencesRepository(store, availableCategories = { setOf(LicenseCategory.B, LicenseCategory.C) })

        val fallback = qa.preferences.first()
        assertEquals(LicenseCategory.B, fallback.category)
        assertEquals(LicenseCategory.B, legacy.preferences.first().category)
        assertEquals(StudyGoal.INTENSIVE, fallback.studyGoal)
        assertEquals(ExamMode.WORD, fallback.examMode)

        legacy.setCategory(LicenseCategory.T)
        assertEquals(LicenseCategory.B, qa.preferences.first().category)
        qa.setCategory(LicenseCategory.C)
        qa.setCategory(LicenseCategory.A1)
        qa.setCategory(LicenseCategory.T)
        assertEquals(LicenseCategory.C, qa.preferences.first().category)

        legacy.setCategory(LicenseCategory.A1)
        val previous = legacy.preferences.first()
        assertEquals(StudyGoal.LIGHT, previous.studyGoal)
        assertEquals(ExamMode.QUICK, previous.examMode)
    }
}
