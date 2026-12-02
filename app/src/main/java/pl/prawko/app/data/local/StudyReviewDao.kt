package pl.prawko.app.data.local

import androidx.room.Embedded
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import pl.prawko.app.domain.AnswerChoice
import pl.prawko.app.domain.study.ReviewSessionQuestion
import pl.prawko.app.domain.study.ReviewSessionSummary

@Dao
internal interface StudyReviewDao {
    @Query("SELECT * FROM study_review_progress WHERE datasetVersion = :version")
    suspend fun progress(version: String): List<StudyReviewProgressEntity>

    @Query("SELECT * FROM study_review_progress WHERE datasetVersion = :version")
    fun observeProgress(version: String): Flow<List<StudyReviewProgressEntity>>

    @Query("SELECT * FROM study_review_progress WHERE datasetVersion = :version AND questionId = :questionId")
    suspend fun progress(version: String, questionId: String): StudyReviewProgressEntity?

    @Upsert
    suspend fun saveProgress(progress: StudyReviewProgressEntity)

    @Query("SELECT day FROM study_review_sessions WHERE datasetVersion = :version ORDER BY rowid LIMIT 1")
    fun observeFirstDay(version: String): Flow<Long?>

    @Query(
        """
        SELECT $SessionSummary
        WHERE s.datasetVersion = :version AND (
            s.day BETWEEN :firstDay AND :lastDay OR s.id = (
                SELECT id FROM study_review_sessions
                WHERE datasetVersion = :version AND day < :firstDay AND position < questionCount
                ORDER BY day DESC LIMIT 1
            )
        )
        GROUP BY s.id ORDER BY s.day
        """,
    )
    fun observePlan(version: String, firstDay: Long, lastDay: Long): Flow<List<ReviewSessionSummary>>

    @Query(
        """
        WITH summary AS (SELECT $SessionSummary WHERE s.datasetVersion = :version AND s.id = :id GROUP BY s.id)
        SELECT summary.*,
               item.position AS current_position,
               item.questionId AS current_questionId,
               item.kind AS current_kind,
               item.selection AS current_selection,
               item.correct AS current_correct
        FROM summary LEFT JOIN study_review_questions item
        ON item.sessionId = summary.id AND item.position = summary.position
        """,
    )
    fun observeSession(version: String, id: String): Flow<StudyReviewSessionRow?>

    @Query("SELECT * FROM study_review_sessions WHERE id = :id")
    suspend fun session(id: String): StudyReviewSessionEntity?

    @Query("SELECT id FROM study_review_sessions WHERE datasetVersion = :version AND day = :day")
    suspend fun sessionForDay(version: String, day: Long): String?

    @Query("SELECT * FROM study_review_questions WHERE sessionId = :id AND position = :position")
    suspend fun sessionQuestion(id: String, position: Int): StudyReviewQuestionEntity?

    @Insert
    suspend fun addSession(session: StudyReviewSessionEntity)

    @Insert
    suspend fun addQuestions(questions: List<StudyReviewQuestionEntity>)

    @Query("UPDATE study_review_questions SET selection = :choice WHERE sessionId = :id AND position = :position AND correct IS NULL")
    suspend fun select(id: String, position: Int, choice: AnswerChoice)

    @Query(
        """
        UPDATE study_review_questions SET correct = :correct, repeatAgain = :repeatAgain
        WHERE sessionId = :id AND position = :position AND correct IS NULL
        """,
    )
    suspend fun check(id: String, position: Int, correct: Boolean, repeatAgain: Boolean)

    @Query("UPDATE study_review_sessions SET position = position + 1 WHERE id = :id AND position = :position")
    suspend fun advance(id: String, position: Int)
}

internal data class StudyReviewSessionRow(
    @Embedded val summary: ReviewSessionSummary,
    @Embedded(prefix = "current_") val current: ReviewSessionQuestion?,
)

private const val SessionSummary = """
    s.id, s.day, s.questionCount AS total, s.position,
    COUNT(q.correct) AS solved,
    SUM(CASE WHEN q.correct = 1 THEN 1 ELSE 0 END) AS correct,
    SUM(CASE WHEN q.repeatAgain = 1 THEN 1 ELSE 0 END) AS repeatAgain,
    SUM(CASE WHEN q.kind != 'NEW' AND q.correct IS NULL THEN 1 ELSE 0 END) AS pendingReviews
    FROM study_review_sessions s JOIN study_review_questions q ON q.sessionId = s.id
"""
