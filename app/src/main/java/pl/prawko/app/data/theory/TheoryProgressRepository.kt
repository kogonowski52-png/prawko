package pl.prawko.app.data.theory

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import pl.prawko.app.data.local.PrawkoDatabase
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.theory.TheoryLesson

@Entity(tableName = "theory_progress", primaryKeys = ["category", "lessonId"])
internal data class TheoryProgress(
    val category: String,
    val lessonId: String,
    val revision: Int,
    val step: Int,
    val selections: String,
    val resultId: Long?,
    val updatedAt: Long,
) {
    fun answers(): List<Int> = selections.split(',').map(String::toInt)
}

@Entity(tableName = "theory_attempts", indices = [Index(value = ["category", "lessonId", "submittedAt"])])
internal data class TheoryAttempt(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String,
    val lessonId: String,
    val revision: Int,
    val submittedAt: Long,
    val correct: Int,
    val total: Int,
    val selections: String,
) {
    val passed: Boolean get() = correct == total
}

internal data class TheoryCompletion(val lessonId: String, val revision: Int)
internal data class TheoryOverview(val progress: Map<String, TheoryProgress>, val completed: Map<String, Int>)

@Dao
internal interface TheoryProgressDao {
    @Query("SELECT * FROM theory_progress WHERE category = :category")
    fun observeProgress(category: String): Flow<List<TheoryProgress>>

    @Query("SELECT lessonId, MAX(revision) AS revision FROM theory_attempts WHERE category = :category AND correct = total GROUP BY lessonId")
    fun observeCompleted(category: String): Flow<List<TheoryCompletion>>

    @Query("SELECT * FROM theory_attempts WHERE category = :category AND lessonId = :lessonId ORDER BY submittedAt DESC, id DESC")
    fun observeHistory(category: String, lessonId: String): Flow<List<TheoryAttempt>>

    @Query("SELECT * FROM theory_progress WHERE category = :category AND lessonId = :lessonId")
    fun observeLesson(category: String, lessonId: String): Flow<TheoryProgress?>

    @Query("SELECT * FROM theory_progress WHERE category = :category AND lessonId = :lessonId")
    suspend fun progress(category: String, lessonId: String): TheoryProgress?

    @Upsert suspend fun save(progress: TheoryProgress)
    @Insert suspend fun insert(attempt: TheoryAttempt): Long
}

internal class TheoryProgressRepository(private val database: () -> PrawkoDatabase, private val now: () -> Long = System::currentTimeMillis) {
    fun observe(category: LicenseCategory) = database().theoryProgressDao().let { dao ->
        combine(dao.observeProgress(category.name), dao.observeCompleted(category.name)) { progress, completed ->
            TheoryOverview(progress.associateBy { it.lessonId }, completed.associate { it.lessonId to it.revision })
        }
    }

    fun observeLesson(category: LicenseCategory, lesson: TheoryLesson) = database().theoryProgressDao().let { dao ->
        combine(dao.observeLesson(category.name, lesson.summary.id), dao.observeHistory(category.name, lesson.summary.id)) { progress, history ->
            progress?.takeIf { it.revision == lesson.summary.revision } to history
        }
    }

    suspend fun move(category: LicenseCategory, lesson: TheoryLesson, step: Int) =
        write(category, lesson) { dao, current ->
            require(step in 0..lesson.quizStep)
            if (current.resultId == null) dao.save(current.copy(step = step, updatedAt = now()))
        }

    suspend fun select(category: LicenseCategory, lesson: TheoryLesson, index: Int, choice: Int) =
        write(category, lesson) { dao, current ->
            require(choice in lesson.checks[index].options.indices)
            if (current.resultId == null && current.step == lesson.quizStep) {
                val answers = current.answers().toMutableList().apply { set(index, choice) }.joinToString(",")
                dao.save(current.copy(selections = answers, updatedAt = now()))
            }
        }

    suspend fun submit(category: LicenseCategory, lesson: TheoryLesson) = write(category, lesson) { dao, current ->
        if (current.resultId != null || current.step != lesson.quizStep) return@write
        val answers = current.answers()
        require(answers.size == lesson.checks.size && answers.indices.all { answers[it] in lesson.checks[it].options.indices })
        val submitted = now()
        val result = dao.insert(TheoryAttempt(category = category.name, lessonId = current.lessonId, revision = current.revision,
            submittedAt = submitted, correct = lesson.score(answers), total = lesson.checks.size, selections = current.selections))
        dao.save(current.copy(resultId = result, updatedAt = submitted))
    }

    suspend fun restart(category: LicenseCategory, lesson: TheoryLesson, step: Int) =
        write(category, lesson) { dao, current ->
            require(step in 0..lesson.quizStep)
            dao.save(current.copy(step = step, selections = emptyAnswers(lesson), resultId = null, updatedAt = now()))
        }

    private suspend fun write(category: LicenseCategory, lesson: TheoryLesson, update: suspend (TheoryProgressDao, TheoryProgress) -> Unit) {
        val db = database()
        val dao = db.theoryProgressDao()
        db.withTransaction {
            val stored = dao.progress(category.name, lesson.summary.id)
            require(stored == null || stored.revision <= lesson.summary.revision)
            val current = stored?.takeIf { it.revision == lesson.summary.revision }
                ?: TheoryProgress(category.name, lesson.summary.id, lesson.summary.revision, 0, emptyAnswers(lesson), null, now())
            update(dao, current)
        }
    }
}

private fun emptyAnswers(lesson: TheoryLesson) = List(lesson.checks.size) { -1 }.joinToString(",")
