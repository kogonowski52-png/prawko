package pl.prawko.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toOkioPath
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

    // FileStorage in DataStore 1.2.0 cannot replace an existing file on Windows.
    // Keep real persistent storage and the same assertions, using NIO-backed
    // OkioStorage for Windows JVM tests. Android production storage is unchanged.
    private fun createStore(file: File, scope: CoroutineScope): DataStore<Preferences> =
        if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
            PreferenceDataStoreFactory.create(
                storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file.absoluteFile.toOkioPath() },
                scope = scope,
                migrations = emptyList(),
                corruptionHandler = null,
            )
        } else {
            PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
        }

    @Test
    fun onboardingAppearanceExamModeAndDailyGoalSurviveReopeningPreferences() = runTest {
        val file = File(folder.root, "prawko.preferences_pb")
        val firstStoreJob = Job()
        val firstStore = createStore(file, CoroutineScope(coroutineContext + firstStoreJob))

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

        val reopenedStore = createStore(file, backgroundScope)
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
        val store = createStore(file, backgroundScope)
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
