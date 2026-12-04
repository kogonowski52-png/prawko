package pl.prawko.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import pl.prawko.app.data.signs.RoadSignProgressEntity
import pl.prawko.app.data.signs.RoadSignQuizEntity
import pl.prawko.app.data.signs.RoadSignQuizItemEntity
import pl.prawko.app.data.signs.RoadSignsDao
import pl.prawko.app.data.theory.TheoryAttempt
import pl.prawko.app.data.theory.TheoryProgress
import pl.prawko.app.data.theory.TheoryProgressDao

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
        RoadSignProgressEntity::class,
        RoadSignQuizEntity::class,
        RoadSignQuizItemEntity::class,
        TheoryProgress::class,
        TheoryAttempt::class,
    ],
    version = 10,
    exportSchema = true,
)
internal abstract class PrawkoDatabase : RoomDatabase() {
    abstract fun questionDao(): QuestionDao
    abstract fun studyProgressDao(): StudyProgressDao
    abstract fun studyReviewDao(): StudyReviewDao
    abstract fun examAttemptDao(): ExamAttemptDao
    abstract fun theoryProgressDao(): TheoryProgressDao
    abstract fun roadSignsDao(): RoadSignsDao
}
