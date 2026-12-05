package pl.prawko.app.data

import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import pl.prawko.app.BuildConfig
import pl.prawko.app.data.drivercenter.AndroidDriverReminders
import pl.prawko.app.data.drivercenter.DriverCenterService
import pl.prawko.app.data.drivercenter.LocalDriverCenterStore
import pl.prawko.app.data.drivercenter.driverCenterPreferences
import pl.prawko.app.data.premium.PremiumServices
import pl.prawko.app.data.premium.createPremiumServices
import pl.prawko.app.data.importing.installBundledCatalog
import pl.prawko.app.data.local.MIGRATION_10_11
import pl.prawko.app.data.local.MIGRATION_1_2
import pl.prawko.app.data.local.MIGRATION_2_3
import pl.prawko.app.data.local.MIGRATION_3_4
import pl.prawko.app.data.local.MIGRATION_4_5
import pl.prawko.app.data.local.MIGRATION_5_6
import pl.prawko.app.data.local.MIGRATION_6_7
import pl.prawko.app.data.local.MIGRATION_7_8
import pl.prawko.app.data.local.MIGRATION_8_9
import pl.prawko.app.data.local.RoomExamRepository
import pl.prawko.app.data.local.RoomStudyReviewRepository
import pl.prawko.app.data.local.RoomStudyProgressRepository
import pl.prawko.app.data.media.MediaFolderImport
import pl.prawko.app.data.local.PrawkoDatabase
import pl.prawko.app.domain.CategorySummary
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.PreferencesRepository
import pl.prawko.app.domain.QuestionAvailability
import pl.prawko.app.data.local.DatasetSource
import pl.prawko.app.data.signs.RoadSignsAssets
import pl.prawko.app.data.signs.RoadSignsRepository
import pl.prawko.app.data.theory.MIGRATION_9_10
import pl.prawko.app.data.theory.TheoryContent
import pl.prawko.app.data.theory.TheoryFeature
import pl.prawko.app.data.theory.TheoryProgressRepository
import pl.prawko.app.domain.QuestionRepository
import pl.prawko.app.domain.availableQaCategories

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val database by lazy {
        Room.databaseBuilder(appContext, PrawkoDatabase::class.java, "prawko.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11)
            .build()
    }
    private val catalogInitialization by lazy {
        applicationScope.async {
            installBundledCatalog(
                appContext.assets,
                database,
                playCatalogSha = BuildConfig.PLAY_CATALOG_SHA256.ifEmpty { null },
                qaCatalogSha = BuildConfig.QA_CATALOG_SHA256.takeIf { BuildConfig.PRAWKO_QA },
            )
        }
    }
    internal val driverCenter by lazy {
        DriverCenterService(LocalDriverCenterStore(appContext.driverCenterPreferences), AndroidDriverReminders(appContext))
    }
    internal val premium: PremiumServices? by lazy { createPremiumServices(appContext, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) }
    internal val catalogPreview: CatalogPreview? by lazy { createCatalogPreview(appContext) { database } }

    internal fun questions(category: LicenseCategory): QuestionRepository = repositories.getValue(category).value

    private val repositories: Map<LicenseCategory, Lazy<QuestionRepository>> = LicenseCategory.entries.associateWith { category ->
        lazy {
            if (catalogPreview != null) {
                RoomQuestionRepository(database.questionDao(), DatasetSource.DEMO, category)
            } else {
                val local = RoomQuestionRepository(database.questionDao(), category = category)
                val installed = object : QuestionRepository {
                    override val availability = afterCatalogInitialization(local.availability, QuestionAvailability.UNAVAILABLE)
                    override val activeDatasetVersion = afterCatalogInitialization(local.activeDatasetVersion, null)
                    override fun observeQuestions(datasetVersion: String) =
                        afterCatalogInitialization(local.observeQuestions(datasetVersion), emptyList())
                }
                if (category == LicenseCategory.B) selectBuildQuestionRepository(installed) else installed
            }
        }
    }

    internal fun categorySummaries(): Flow<List<CategorySummary>> {
        val dao = database.questionDao()
        val summaries = if (catalogPreview != null) dao.observeCategorySummaries(DatasetSource.DEMO)
        else afterCatalogInitialization(dao.observeCategorySummaries(DatasetSource.VERIFIED_OFFICIAL), emptyList())
        return if (premium != null) summaries.map { it.availableQaCategories() } else summaries
    }

    internal fun studyProgress(category: LicenseCategory) = RoomStudyProgressRepository(database, category)
    internal fun studyReviews(progress: RoomStudyProgressRepository) = RoomStudyReviewRepository(database, progress)
    internal fun exams(category: LicenseCategory) = RoomExamRepository(database, category, premium?.billing?.let { it::hasAccess })
    internal fun trialQuota() = database.examAttemptDao().observeTrialQuota()
    internal val mediaRepository by lazy { createMediaRepository(appContext) }
    internal val mediaFolderImport by lazy { MediaFolderImport(appContext, mediaRepository) }
    internal val mediaDownloader by lazy { createMediaDownloader(appContext, mediaRepository) }
    internal val roadSigns by lazy { RoadSignsRepository(database) }
    internal val roadSignAssets by lazy { RoadSignsAssets(appContext.assets) }

    internal val theory by lazy {
        TheoryFeature(TheoryContent(appContext.assets::open, roadSignAssets), TheoryProgressRepository({ database }))
    }

    val preferencesRepository: PreferencesRepository by lazy {
        DataStorePreferencesRepository(
            appContext.prawkoPreferences,
            availableCategories = if (premium != null) ::selectableCategories else null,
        )
    }

    private suspend fun selectableCategories(): Set<LicenseCategory> =
        categorySummaries().first().mapTo(mutableSetOf()) { LicenseCategory.valueOf(it.category) }

    private fun <T> afterCatalogInitialization(query: Flow<T>, unavailable: T): Flow<T> = flow {
        val installed = catalogInitialization.await()
        if (BuildConfig.PRAWKO_QA && !installed) emit(unavailable) else emitAll(query)
    }
}
