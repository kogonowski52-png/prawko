package pl.prawko.app.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.TimeZone
import pl.prawko.app.domain.study.ReviewProgress
import pl.prawko.app.domain.study.studyDay

internal val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE study_review_progress (
                datasetVersion TEXT NOT NULL, questionId TEXT NOT NULL, attempts INTEGER NOT NULL,
                correctAttempts INTEGER NOT NULL, streak INTEGER NOT NULL, answeredDay INTEGER NOT NULL,
                dueDay INTEGER NOT NULL, PRIMARY KEY (datasetVersion, questionId)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE study_review_sessions (
                id TEXT NOT NULL PRIMARY KEY, datasetVersion TEXT NOT NULL, day INTEGER NOT NULL,
                questionCount INTEGER NOT NULL, position INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX index_study_review_sessions_datasetVersion_day ON study_review_sessions(datasetVersion, day)")
        db.execSQL(
            """
            CREATE TABLE study_review_questions (
                sessionId TEXT NOT NULL, position INTEGER NOT NULL, questionId TEXT NOT NULL, kind TEXT NOT NULL,
                selection TEXT, correct INTEGER, repeatAgain INTEGER NOT NULL, PRIMARY KEY (sessionId, position),
                FOREIGN KEY (sessionId) REFERENCES study_review_sessions(id) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        backfillReviewProgress(db)
    }
}

private fun backfillReviewProgress(db: SupportSQLiteDatabase) {
    val zone = TimeZone.getDefault()
    val query = """
        SELECT datasetVersion, questionId, correct, answeredAtEpochMs FROM study_answers
        ORDER BY datasetVersion, questionId, sequence
    """.trimIndent()
    db.compileStatement("INSERT INTO study_review_progress VALUES (?, ?, ?, ?, ?, ?, ?)").use { insert ->
        var version = ""
        var id = ""
        var progress = ReviewProgress()

        fun saveQuestion() {
            if (progress.attempts == 0) return
            insert.bindString(1, version)
            insert.bindString(2, id)
            insert.bindLong(3, progress.attempts.toLong())
            insert.bindLong(4, progress.correctAttempts.toLong())
            insert.bindLong(5, progress.streak.toLong())
            insert.bindLong(6, progress.answeredDay)
            insert.bindLong(7, progress.dueDay)
            insert.executeInsert()
        }

        db.query(query).use { rows ->
            while (rows.moveToNext()) {
                val rowVersion = rows.getString(0)
                val questionId = rows.getString(1)
                if (version != rowVersion || id != questionId) {
                    saveQuestion()
                    version = rowVersion
                    id = questionId
                    progress = ReviewProgress()
                }
                progress = progress.answer(rows.getInt(2) != 0, studyDay(rows.getLong(3), zone))
            }
        }
        saveQuestion()
    }
}


internal val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE study_review_sessions ADD COLUMN dailySlot INTEGER")
        db.execSQL("UPDATE study_review_sessions SET dailySlot = day")
        db.execSQL("DROP INDEX index_study_review_sessions_datasetVersion_day")
        db.execSQL("CREATE INDEX index_study_review_sessions_datasetVersion_day ON study_review_sessions(datasetVersion, day)")
        db.execSQL("CREATE UNIQUE INDEX index_study_review_sessions_datasetVersion_dailySlot ON study_review_sessions(datasetVersion, dailySlot)")
        db.execSQL(
            """
            CREATE TABLE study_training_presets (
                datasetVersion TEXT NOT NULL, name TEXT NOT NULL, questionCount INTEGER NOT NULL,
                type TEXT, points INTEGER, status TEXT, randomOrder INTEGER NOT NULL,
                PRIMARY KEY (datasetVersion, name)
            )
            """.trimIndent(),
        )
    }
}
