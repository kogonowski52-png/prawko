package pl.prawko.app.data.theory

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

internal val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE theory_progress (
                category TEXT NOT NULL, lessonId TEXT NOT NULL, revision INTEGER NOT NULL,
                step INTEGER NOT NULL, selections TEXT NOT NULL, resultId INTEGER, updatedAt INTEGER NOT NULL,
                PRIMARY KEY (category, lessonId)
            )""".trimIndent(),
        )
        db.execSQL(
            """CREATE TABLE theory_attempts (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, category TEXT NOT NULL, lessonId TEXT NOT NULL,
                revision INTEGER NOT NULL, submittedAt INTEGER NOT NULL, correct INTEGER NOT NULL,
                total INTEGER NOT NULL, selections TEXT NOT NULL
            )""".trimIndent(),
        )
        db.execSQL("CREATE INDEX index_theory_attempts_category_lessonId_submittedAt ON theory_attempts (category, lessonId, submittedAt)")
    }
}
