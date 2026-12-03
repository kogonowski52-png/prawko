package pl.prawko.app.data.signs

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
internal interface RoadSignsDao {
    @Query("SELECT * FROM road_sign_progress")
    fun observeProgress(): Flow<List<RoadSignProgressEntity>>

    @Query("SELECT * FROM road_sign_progress WHERE signId = :signId")
    suspend fun progress(signId: String): RoadSignProgressEntity?

    @Upsert
    suspend fun upsertProgress(progress: RoadSignProgressEntity)

    @Transaction
    @Query("SELECT * FROM road_sign_quizzes WHERE activeSlot = 1")
    fun observeActive(): Flow<RoadSignQuizWithItems?>

    @Transaction
    @Query("SELECT * FROM road_sign_quizzes WHERE id = :id")
    fun observeQuiz(id: String): Flow<RoadSignQuizWithItems?>

    @Transaction
    @Query("SELECT * FROM road_sign_quizzes WHERE id = :id")
    suspend fun quiz(id: String): RoadSignQuizWithItems?

    @Query("SELECT * FROM road_sign_quizzes WHERE completedAt IS NOT NULL ORDER BY completedAt DESC, id")
    fun observeHistory(): Flow<List<RoadSignQuizEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertQuiz(quiz: RoadSignQuizEntity): Long

    @Insert
    suspend fun insertItems(items: List<RoadSignQuizItemEntity>)

    @Update
    suspend fun updateQuiz(quiz: RoadSignQuizEntity)

    @Update
    suspend fun updateItem(item: RoadSignQuizItemEntity)

    @Query("DELETE FROM road_sign_quizzes WHERE id = :id AND activeSlot = 1")
    suspend fun discard(id: String)
}
