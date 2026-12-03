package pl.prawko.app.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

internal val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE study_answers ADD COLUMN category TEXT NOT NULL DEFAULT 'B'")
        db.execSQL("DROP INDEX index_study_answers_datasetVersion_questionId")
        db.execSQL("CREATE INDEX index_study_answers_datasetVersion_category_questionId ON study_answers (datasetVersion, category, questionId)")
        db.execSQL("ALTER TABLE study_review_sessions ADD COLUMN category TEXT NOT NULL DEFAULT 'B'")
        db.execSQL("DROP INDEX index_study_review_sessions_datasetVersion_day")
        db.execSQL("DROP INDEX index_study_review_sessions_datasetVersion_dailySlot")
        db.execSQL("CREATE INDEX index_study_review_sessions_datasetVersion_category_day ON study_review_sessions (datasetVersion, category, day)")
        db.execSQL("CREATE UNIQUE INDEX index_study_review_sessions_datasetVersion_category_dailySlot ON study_review_sessions (datasetVersion, category, dailySlot)")
        db.execSQL("DROP INDEX index_exam_attempts_activeSlot")
        db.execSQL("DROP INDEX index_exam_attempts_completedAtEpochMs")
        db.execSQL("CREATE UNIQUE INDEX index_exam_attempts_category_activeSlot ON exam_attempts (category, activeSlot)")
        db.execSQL("CREATE INDEX index_exam_attempts_category_completedAtEpochMs ON exam_attempts (category, completedAtEpochMs)")

        db.execSQL(
            """
            CREATE TABLE study_review_progress_new (
                datasetVersion TEXT NOT NULL, questionId TEXT NOT NULL, attempts INTEGER NOT NULL,
                correctAttempts INTEGER NOT NULL, streak INTEGER NOT NULL, answeredDay INTEGER NOT NULL,
                dueDay INTEGER NOT NULL, category TEXT NOT NULL, PRIMARY KEY (datasetVersion, category, questionId)
            )
            """.trimIndent(),
        )
        db.execSQL("INSERT INTO study_review_progress_new SELECT p.*, 'B' FROM study_review_progress p")
        db.execSQL("DROP TABLE study_review_progress")
        db.execSQL("ALTER TABLE study_review_progress_new RENAME TO study_review_progress")

        db.execSQL(
            """
            CREATE TABLE study_favorites_new (
                datasetVersion TEXT NOT NULL, questionId TEXT NOT NULL, category TEXT NOT NULL,
                PRIMARY KEY (datasetVersion, category, questionId)
            )
            """.trimIndent(),
        )
        db.execSQL("INSERT INTO study_favorites_new SELECT f.*, 'B' FROM study_favorites f")
        db.execSQL("DROP TABLE study_favorites")
        db.execSQL("ALTER TABLE study_favorites_new RENAME TO study_favorites")

        db.execSQL(
            """
            CREATE TABLE study_training_presets_new (
                datasetVersion TEXT NOT NULL, name TEXT NOT NULL, questionCount INTEGER NOT NULL,
                type TEXT, points INTEGER, status TEXT, randomOrder INTEGER NOT NULL, category TEXT NOT NULL,
                PRIMARY KEY (datasetVersion, category, name)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            INSERT INTO study_training_presets_new
            SELECT datasetVersion, name, questionCount, type, points, status, randomOrder, 'B'
            FROM study_training_presets
            """.trimIndent(),
        )
        db.execSQL("DROP TABLE study_training_presets")
        db.execSQL("ALTER TABLE study_training_presets_new RENAME TO study_training_presets")
    }
}
