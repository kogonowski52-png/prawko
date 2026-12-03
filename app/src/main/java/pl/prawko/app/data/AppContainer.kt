package pl.prawko.app.data

import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import pl.prawko.app.BuildConfig
import pl.prawko.app.data.premium.createPremiumServices
import pl.prawko.app.data.importing.installBundledCatalog
import pl.prawko.app.data.local.MIGRATION_1_2
import pl.prawko.app.data.local.MIGRATION_2_3
import pl.prawko.app.data.local.MIGRATION_3_4
import pl.prawko.app.data.local.MIGRATION_4_5
import pl.prawko.app.data.local.MIGRATION_5_6
import pl.prawko.app.data.local.MIGRATION_6_7
import pl.prawko.app.data.local.RoomExamRepository
import pl.prawko.app.data.local.RoomStudyReviewRepository
import pl.prawko.app.data.local.RoomStudyProgressRepository
import pl.prawko.app.data.media.MediaFolderImport
import pl.prawko.app.data.local.PrawkoDatabase
import pl.prawko.app.domain.PreferencesRepository
import pl.prawko.app.domain.QuestionRepository
import pl.prawko.app.domain.exam.ExamRepository

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val database by lazy {
        Room.databaseBuilder(appContext, PrawkoDatabase::class.java, "prawko.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
            .build()
    }
    private val catalogInitialization by lazy {
        applicationScope.async {
            installBundledCatalog(appContext.assets, database, BuildConfig.PLAY_CATALOG_SHA256.ifEmpty { null })
        }
    }
    internal val premium by lazy { createPremiumServices(appContext, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) }
    internal val catalogPreview: CatalogPreview? by lazy { createCatalogPreview(appContext) { database } }

    val questionRepository: QuestionRepository by lazy {
        catalogPreview?.let { return@lazy it.questions }
        val local = RoomQuestionRepository(database.questionDao())
        selectBuildQuestionRepository(object : QuestionRepository {
            override val availability = afterCatalogInitialization(local.availability)

            override val activeDatasetVersion = afterCatalogInitialization(local.activeDatasetVersion)

            override fun observeQuestions(datasetVersion: String) =
                afterCatalogInitialization(local.observeQuestions(datasetVersion))
        })
    }

    internal val studyProgressRepository by lazy { RoomStudyProgressRepository(database) }
    internal val studyReviewRepository by lazy { RoomStudyReviewRepository(database, studyProgressRepository) }
    val examRepository: ExamRepository by lazy { RoomExamRepository(database) }
    internal val mediaRepository by lazy { createMediaRepository(appContext) }
    internal val mediaFolderImport by lazy { MediaFolderImport(appContext, mediaRepository) }
    internal val mediaDownloader by lazy { createMediaDownloader(appContext, mediaRepository) }

    val preferencesRepository: PreferencesRepository by lazy {
        DataStorePreferencesRepository(appContext.prawkoPreferences)
    }

    private fun <T> afterCatalogInitialization(query: Flow<T>): Flow<T> = flow {
        catalogInitialization.await()
        emitAll(query)
    }
}
