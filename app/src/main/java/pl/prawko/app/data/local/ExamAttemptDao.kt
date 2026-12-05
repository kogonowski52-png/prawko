package pl.prawko.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import pl.prawko.app.domain.AnswerChoice
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.exam.ExamTrialQuota

private const val TrialQuotaQuery = """
    SELECT COUNT(CASE WHEN trialUse = 'USED' THEN 1 END) AS used,
           COUNT(CASE WHEN trialUse = 'RESERVED' AND activeSlot = 1 THEN 1 END) AS reserved
    FROM exam_attempts
"""

@Dao
internal interface ExamAttemptDao {
    @Query(TrialQuotaQuery)
    fun observeTrialQuota(): Flow<ExamTrialQuota>

    @Query(TrialQuotaQuery)
    suspend fun trialQuota(): ExamTrialQuota

    @Transaction
    @Query("SELECT * FROM exam_attempts WHERE category = :category AND activeSlot = 1")
    fun observeActive(category: LicenseCategory): Flow<ExamAttemptWithQuestions?>

    @Transaction
    @Query("SELECT * FROM exam_attempts WHERE id = :id AND category = :category")
    fun observeAttempt(id: String, category: LicenseCategory): Flow<ExamAttemptWithQuestions?>

    @Transaction
    @Query("SELECT * FROM exam_attempts WHERE id = :id AND category = :category")
    suspend fun attempt(id: String, category: LicenseCategory): ExamAttemptWithQuestions?

    @Transaction
    @Query("SELECT * FROM exam_attempts WHERE category = :category AND completedAtEpochMs IS NOT NULL AND (:onlyTrials = 0 OR trialUse = 'USED') ORDER BY completedAtEpochMs DESC, id DESC")
    fun observeResults(category: LicenseCategory, onlyTrials: Boolean = false): Flow<List<ExamAttemptWithQuestions>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAttempt(attempt: ExamAttemptEntity): Long

    @Insert
    suspend fun insertQuestions(questions: List<ExamAttemptQuestionEntity>)

    @Update
    suspend fun updateAttempt(attempt: ExamAttemptEntity)

    @Query(
        """
        UPDATE exam_attempt_questions SET isAnswered = 1, answerChoice = :choice
        WHERE attemptId = :attemptId AND position = :position AND isAnswered = 0
        """,
    )
    suspend fun commitAnswer(attemptId: String, position: Int, choice: AnswerChoice?): Int
}
