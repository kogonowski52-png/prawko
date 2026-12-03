package pl.prawko.app.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

internal val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE road_sign_progress (
                signId TEXT NOT NULL PRIMARY KEY, lastSeenAt INTEGER, favorite INTEGER NOT NULL,
                attempts INTEGER NOT NULL, correctAttempts INTEGER NOT NULL, streak INTEGER NOT NULL,
                answeredDay INTEGER NOT NULL, dueDay INTEGER NOT NULL
            )""".trimIndent(),
        )
        db.execSQL(
            """CREATE TABLE road_sign_quizzes (
                id TEXT NOT NULL PRIMARY KEY, version TEXT NOT NULL, mode TEXT NOT NULL, signGroup TEXT,
                startedAt INTEGER NOT NULL, completedAt INTEGER, activeSlot INTEGER, position INTEGER NOT NULL,
                questionCount INTEGER NOT NULL, correct INTEGER NOT NULL
            )""".trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX index_road_sign_quizzes_activeSlot ON road_sign_quizzes (activeSlot)")
        db.execSQL("CREATE INDEX index_road_sign_quizzes_completedAt ON road_sign_quizzes (completedAt)")
        db.execSQL(
            """CREATE TABLE road_sign_quiz_items (
                quizId TEXT NOT NULL, position INTEGER NOT NULL, signId TEXT NOT NULL, mode TEXT NOT NULL,
                prompt TEXT NOT NULL, options TEXT NOT NULL, correctIndex INTEGER NOT NULL, explanation TEXT NOT NULL,
                selection INTEGER, checked INTEGER NOT NULL, PRIMARY KEY (quizId, position),
                FOREIGN KEY (quizId) REFERENCES road_sign_quizzes (id) ON UPDATE NO ACTION ON DELETE CASCADE
            )""".trimIndent(),
        )
    }
}
