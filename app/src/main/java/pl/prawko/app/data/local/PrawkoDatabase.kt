package pl.prawko.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        QuestionDatasetEntity::class,
        ActiveQuestionDatasetEntity::class,
        QuestionEntity::class,
        QuestionCategoryEntity::class,
        QuestionTranslationEntity::class,
        QuestionMediaEntity::class,
        StudyAnswerEntity::class,
        StudyFavoriteEntity::class,
        StudyReviewProgressEntity::class,
        StudyReviewSessionEntity::class,
        StudyReviewQuestionEntity::class,
        TrainingPresetEntity::class,
        ExamAttemptEntity::class,
        ExamAttemptQuestionEntity::class,
    ],
    version = 7,
    exportSchema = true,
)
internal abstract class PrawkoDatabase : RoomDatabase() {
    abstract fun questionDao(): QuestionDao
    abstract fun studyProgressDao(): StudyProgressDao
    abstract fun studyReviewDao(): StudyReviewDao
    abstract fun examAttemptDao(): ExamAttemptDao
}
