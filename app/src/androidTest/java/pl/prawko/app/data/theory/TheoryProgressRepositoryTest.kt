package pl.prawko.app.data.theory

import pl.prawko.app.data.local.MIGRATION_10_11
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.prawko.app.data.createDatabaseFromSchema
import pl.prawko.app.data.local.PrawkoDatabase
import pl.prawko.app.data.signs.RoadSignsAssets
import pl.prawko.app.domain.LicenseCategory

class TheoryProgressRepositoryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets

    @Test
    fun migrationFromNineKeepsHistoryAndCoursePersistsAcrossReopeningAndCategories() = runBlocking {
        val name = "DEMO-theory-${UUID.randomUUID()}.db"
        val file = context.getDatabasePath(name)
        try {
            createDatabaseFromSchema(file, version = 9) { database ->
                database.execSQL("INSERT INTO road_sign_progress VALUES ('DEMO-A-7', NULL, 1, 0, 0, 0, 0, 0)")
            }
            val content = TheoryContent(assets::open, RoadSignsAssets(assets))
            val summary = content.index().topics.single { it.id == "pierwszenstwo" }.lessons.single()
            val lesson = content.lesson(summary)
            fun open() = Room.databaseBuilder(context, PrawkoDatabase::class.java, name).addMigrations(MIGRATION_9_10, MIGRATION_10_11).build()
            val initial = open()
            try {
                val connection = initial.openHelper.readableDatabase
                assertEquals(11, connection.version)
                connection.query("SELECT favorite FROM road_sign_progress WHERE signId = 'DEMO-A-7'").use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals(1, cursor.getInt(0))
                }
                val progress = TheoryProgressRepository({ initial })
                progress.move(LicenseCategory.B, lesson, lesson.quizStep)
                progress.select(LicenseCategory.B, lesson, 0, (lesson.checks[0].answer + 1) % lesson.checks[0].options.size)
            } finally {
                initial.close()
            }
            val reopened = open()
            try {
                val progress = TheoryProgressRepository({ reopened })
                val restored = requireNotNull(progress.observeLesson(LicenseCategory.B, lesson).first().first)
                assertEquals(lesson.quizStep, restored.step)
                assertEquals(listOf(0, -1), restored.answers())
                assertNull(progress.observeLesson(LicenseCategory.C, lesson).first().first)
                progress.select(LicenseCategory.B, lesson, 1, lesson.checks[1].answer)
                progress.submit(LicenseCategory.B, lesson)
                progress.submit(LicenseCategory.B, lesson)
                val failed = progress.observeLesson(LicenseCategory.B, lesson).first().second.single()
                assertFalse(failed.passed)
                progress.restart(LicenseCategory.B, lesson, lesson.checks[0].section + 1)
                assertEquals(lesson.checks[0].section + 1, progress.observeLesson(LicenseCategory.B, lesson).first().first?.step)
                progress.move(LicenseCategory.B, lesson, lesson.quizStep)
                lesson.checks.forEachIndexed { index, check -> progress.select(LicenseCategory.B, lesson, index, check.answer) }
                progress.submit(LicenseCategory.B, lesson)
                assertEquals(2, progress.observeLesson(LicenseCategory.B, lesson).first().second.size)
                assertEquals(lesson.summary.revision, progress.observe(LicenseCategory.B).first().completed[lesson.summary.id])
                assertTrue(progress.observe(LicenseCategory.C).first().completed.isEmpty())
                val revised = lesson.copy(summary = summary.copy(revision = summary.revision + 1))
                assertNull(progress.observeLesson(LicenseCategory.B, revised).first().first)
                assertEquals(2, progress.observeLesson(LicenseCategory.B, revised).first().second.size)
            } finally {
                reopened.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }
}
