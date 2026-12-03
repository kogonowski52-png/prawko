package pl.prawko.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import pl.prawko.app.domain.AnswerChoice
import pl.prawko.app.domain.QuestionType
import pl.prawko.app.domain.study.ReviewStatus
import pl.prawko.app.domain.study.TrainingOptions
import pl.prawko.app.domain.study.ReviewKind
import pl.prawko.app.domain.study.ReviewProgress

@Entity(tableName = "study_review_progress", primaryKeys = ["datasetVersion", "category", "questionId"])
internal data class StudyReviewProgressEntity(
    val datasetVersion: String,
    val questionId: String,
    val attempts: Int,
    val correctAttempts: Int,
    val streak: Int,
    val answeredDay: Long,
    val dueDay: Long,
    val category: String,
) {
    fun toProgress() = ReviewProgress(attempts, correctAttempts, streak, answeredDay, dueDay)
}

internal fun ReviewProgress.toEntity(datasetVersion: String, questionId: String, category: String) =
    StudyReviewProgressEntity(datasetVersion, questionId, attempts, correctAttempts, streak, answeredDay, dueDay, category)

@Entity(
    tableName = "study_review_sessions",
    indices = [
        Index(value = ["datasetVersion", "category", "day"]),
        Index(value = ["datasetVersion", "category", "dailySlot"], unique = true),
    ],
)
internal data class StudyReviewSessionEntity(
    @PrimaryKey val id: String,
    val datasetVersion: String,
    val day: Long,
    val questionCount: Int,
    val position: Int = 0,
    val dailySlot: Long?,
    @ColumnInfo(defaultValue = "'B'") val category: String,
)

@Entity(
    tableName = "study_review_questions",
    primaryKeys = ["sessionId", "position"],
    foreignKeys = [ForeignKey(
        entity = StudyReviewSessionEntity::class,
        parentColumns = ["id"],
        childColumns = ["sessionId"],
        onDelete = ForeignKey.CASCADE,
    )],
)
internal data class StudyReviewQuestionEntity(
    val sessionId: String,
    val position: Int,
    val questionId: String,
    val kind: ReviewKind,
    val selection: AnswerChoice? = null,
    val correct: Boolean? = null,
    val repeatAgain: Boolean = false,
)


@Entity(tableName = "study_training_presets", primaryKeys = ["datasetVersion", "category", "name"])
internal data class TrainingPresetEntity(
    val datasetVersion: String,
    val name: String,
    val questionCount: Int,
    val type: QuestionType?,
    val points: Int?,
    val status: ReviewStatus?,
    val randomOrder: Boolean,
    val category: String,
) {
    fun toOptions() = TrainingOptions(questionCount, type, points, status, randomOrder)
}
