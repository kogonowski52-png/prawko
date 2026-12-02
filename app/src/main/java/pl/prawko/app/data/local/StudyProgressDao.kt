package pl.prawko.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

internal data class StudyProgressRow(
    val questionId: String,
    val attempts: Int,
    val correctAttempts: Int,
    val lastCorrect: Boolean?,
    val isFavorite: Boolean,
)

@Dao
internal interface StudyProgressDao {
    @Query(
        """
        WITH touched AS (
            SELECT questionId FROM study_review_progress WHERE datasetVersion = :datasetVersion
            UNION
            SELECT questionId FROM study_favorites WHERE datasetVersion = :datasetVersion
        )
        SELECT
            touched.questionId,
            COALESCE(p.attempts, 0) AS attempts,
            COALESCE(p.correctAttempts, 0) AS correctAttempts,
            (p.streak > 0) AS lastCorrect,
            f.questionId IS NOT NULL AS isFavorite
        FROM touched
        LEFT JOIN study_review_progress p ON p.datasetVersion = :datasetVersion AND p.questionId = touched.questionId
        LEFT JOIN study_favorites f ON f.datasetVersion = :datasetVersion AND f.questionId = touched.questionId
        """,
    )
    fun observeProgress(datasetVersion: String): Flow<List<StudyProgressRow>>

    @Query("SELECT EXISTS(SELECT 1 FROM study_favorites WHERE datasetVersion = :datasetVersion AND questionId = :questionId)")
    fun observeFavorite(datasetVersion: String, questionId: String): Flow<Boolean>

    @Query("SELECT * FROM study_answers WHERE attemptId = :attemptId")
    suspend fun recordedAnswer(attemptId: String): StudyAnswerEntity?

    @Insert
    suspend fun recordAnswer(answer: StudyAnswerEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addFavorite(favorite: StudyFavoriteEntity)

    @Query("DELETE FROM study_favorites WHERE datasetVersion = :datasetVersion AND questionId = :questionId")
    suspend fun removeFavorite(datasetVersion: String, questionId: String)
}
