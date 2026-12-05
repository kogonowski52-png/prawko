package pl.prawko.app.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import pl.prawko.app.domain.MainLearningCategories
import pl.prawko.app.domain.exam.FreeWordExamLimit

internal val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE exam_attempts ADD COLUMN trialUse TEXT NOT NULL DEFAULT 'NONE'")
        // Old releases did not distinguish paid and free exams. Count the first two WORD attempts with a committed choice.
        db.execSQL(
            """
            UPDATE exam_attempts SET trialUse = 'USED' WHERE id IN (
                SELECT a.id FROM exam_attempts a WHERE a.mode = 'WORD' AND EXISTS (
                    SELECT 1 FROM exam_attempt_questions q WHERE q.attemptId = a.id
                        AND q.isAnswered = 1 AND q.answerChoice IS NOT NULL
                )
                ORDER BY a.startedAtEpochMs, a.id LIMIT $FreeWordExamLimit
            )
            """.trimIndent(),
        )
        // Reserve only unspent slots for old active WORD attempts. Any other old attempt keeps its existing session.
        val selectableCategories = MainLearningCategories.joinToString { "'${it.name}'" }
        db.execSQL(
            """
            UPDATE exam_attempts SET trialUse = 'RESERVED' WHERE id IN (
                SELECT a.id FROM exam_attempts a WHERE a.mode = 'WORD' AND a.activeSlot = 1 AND a.trialUse = 'NONE'
                    AND a.category IN ($selectableCategories)
                    AND EXISTS (SELECT 1 FROM active_question_datasets d WHERE d.category = a.category)
                    AND NOT EXISTS (SELECT 1 FROM exam_attempt_questions q WHERE q.attemptId = a.id AND q.answerChoice IS NOT NULL)
                ORDER BY a.startedAtEpochMs, a.id
                LIMIT (SELECT $FreeWordExamLimit - COUNT(*) FROM exam_attempts WHERE trialUse = 'USED')
            )
            """.trimIndent(),
        )
    }
}
