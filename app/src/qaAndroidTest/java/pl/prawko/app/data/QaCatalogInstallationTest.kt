package pl.prawko.app.data

import android.Manifest
import android.content.pm.PackageManager
import android.security.NetworkSecurityPolicy
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import pl.prawko.app.BuildConfig
import pl.prawko.app.data.importing.CatalogAssetPath
import pl.prawko.app.data.importing.installBundledCatalog
import pl.prawko.app.data.importing.readQaCatalog
import pl.prawko.app.data.local.DatasetSource
import pl.prawko.app.data.local.MIGRATION_10_11
import pl.prawko.app.data.local.PrawkoDatabase
import pl.prawko.app.data.local.RoomStudyProgressRepository
import pl.prawko.app.data.theory.MIGRATION_9_10
import pl.prawko.app.domain.LicenseCategory

@RunWith(AndroidJUnit4::class)
class QaCatalogInstallationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    @Suppress("DEPRECATION")
    fun qaPackageAllowsHttpsMediaWithoutPlayBilling() {
        assertTrue(BuildConfig.PRAWKO_QA)
        assertFalse(BuildConfig.PRAWKO_DEMO)
        assertEquals("pl.prawko.app.qa", context.packageName)
        val manager = context.packageManager
        assertEquals("Zdajko QA", manager.getApplicationLabel(context.applicationInfo).toString())
        val info = manager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        assertTrue(info.versionCode > 1)
        assertTrue(info.versionName.orEmpty().endsWith("-QA"))
        val permissions = info.requestedPermissions.orEmpty().toSet()
        assertTrue(Manifest.permission.INTERNET in permissions)
        assertFalse("com.android.vending.BILLING" in permissions)
        assertFalse(NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted)
    }

    @Test
    fun importsTheActualBundledCatalogAndKeepsExistingProgressAcrossRoomMigration() = runBlocking {
        val checksum = BuildConfig.QA_CATALOG_SHA256
        val expected = withContext(Dispatchers.IO) { readQaCatalog(context.assets.open(CatalogAssetPath), checksum).bundle }
        val version = expected.datasetVersion
        val name = "qa-migration-${UUID.randomUUID()}.db"
        val category = LicenseCategory.valueOf(expected.enabledCategories.first())
        val questionId = expected.questions.first { category.name in it.categories }.id
        val databaseFile = context.getDatabasePath(name)
        try {
            withContext(Dispatchers.IO) {
                createDatabaseFromSchema(databaseFile, version = 9) { database ->
                    database.execSQL(
                        "INSERT INTO study_favorites (datasetVersion, questionId, category) VALUES (?, ?, ?)",
                        arrayOf(version, questionId, category.name),
                    )
                    database.execSQL("INSERT INTO road_sign_progress VALUES ('DEMO-QA', NULL, 1, 0, 0, 0, 0, 0)")
                }
            }
            val database = Room.databaseBuilder(context, PrawkoDatabase::class.java, name).addMigrations(MIGRATION_9_10, MIGRATION_10_11).build()
            try {
                assertTrue(installBundledCatalog(context.assets, database, qaCatalogSha = checksum))
                val dao = database.questionDao()
                val dataset = requireNotNull(dao.dataset(version))
                assertEquals(DatasetSource.VERIFIED_OFFICIAL, dataset.source)
                assertEquals(checksum, dataset.payloadSha256)
                assertEquals(expected.questions.size, dao.questionCount(version))
                assertEquals(expected.enabledCategories, dao.activeCategories(version).toSet())
                val summaries = dao.observeCategorySummaries(DatasetSource.VERIFIED_OFFICIAL).first().associateBy { it.category }
                assertEquals(expected.enabledCategories, summaries.keys)
                for (entry in LicenseCategory.entries) {
                    val repository = RoomQuestionRepository(dao, category = entry)
                    val enabled = entry.name in expected.enabledCategories
                    assertEquals(version.takeIf { enabled }, repository.activeDatasetVersion.first())
                    if (enabled) {
                        val count = expected.questions.count { entry.name in it.categories }
                        assertEquals(count, summaries.getValue(entry.name).questionCount)
                    }
                }
                val progress = RoomStudyProgressRepository(database, category)
                assertTrue(progress.observeProgress(version).first().getValue(questionId).isFavorite)
                val connection = database.openHelper.readableDatabase
                assertEquals(11, connection.version)
                connection.query("SELECT favorite FROM road_sign_progress WHERE signId = 'DEMO-QA'").use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals(1, cursor.getInt(0))
                }
                assertTrue(installBundledCatalog(context.assets, database, qaCatalogSha = checksum))
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }
}
