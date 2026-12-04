package pl.prawko.app.data.signs

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "road_sign_progress")
internal data class RoadSignProgressEntity(
    @PrimaryKey val signId: String,
    val lastSeenAt: Long?,
    val favorite: Boolean,
    val attempts: Int,
    val correctAttempts: Int,
    val streak: Int,
    val answeredDay: Long,
    val dueDay: Long,
)

@Entity(tableName = "road_sign_quizzes", indices = [Index(value = ["activeSlot"], unique = true), Index("completedAt")])
internal data class RoadSignQuizEntity(
    @PrimaryKey val id: String,
    val version: String,
    val mode: String,
    val signGroup: String?,
    val startedAt: Long,
    val completedAt: Long?,
    val activeSlot: Int?,
    val position: Int,
    val questionCount: Int,
    val correct: Int,
)

@Entity(
    tableName = "road_sign_quiz_items",
    primaryKeys = ["quizId", "position"],
    foreignKeys = [ForeignKey(
        entity = RoadSignQuizEntity::class,
        parentColumns = ["id"], childColumns = ["quizId"], onDelete = ForeignKey.CASCADE,
    )],
)
internal data class RoadSignQuizItemEntity(
    val quizId: String,
    val position: Int,
    val signId: String,
    val mode: String,
    val prompt: String,
    val options: String,
    val correctIndex: Int,
    val explanation: String,
    val selection: Int?,
    val checked: Boolean,
)

internal data class RoadSignQuizWithItems(
    @Embedded val quiz: RoadSignQuizEntity,
    @Relation(parentColumn = "id", entityColumn = "quizId") val items: List<RoadSignQuizItemEntity>,
)
