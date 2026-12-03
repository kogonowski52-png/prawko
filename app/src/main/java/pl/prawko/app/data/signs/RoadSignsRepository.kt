package pl.prawko.app.data.signs

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.room.withTransaction
import java.io.FileNotFoundException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import pl.prawko.app.data.local.PrawkoDatabase
import pl.prawko.app.domain.signs.RoadSignsCatalog
import pl.prawko.app.domain.signs.SignGraphic
import pl.prawko.app.domain.signs.SignGroup
import pl.prawko.app.domain.signs.SignProgress
import pl.prawko.app.domain.signs.SignQuiz
import pl.prawko.app.domain.signs.SignQuizMode
import pl.prawko.app.domain.signs.SignQuizQuestion
import pl.prawko.app.domain.signs.SignQuizSummary
import pl.prawko.app.domain.study.ReviewProgress
import pl.prawko.app.domain.study.studyDay

internal class RoadSignsRepository(
    private val database: PrawkoDatabase,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = database.roadSignsDao()

    val progress = dao.observeProgress().map { rows -> rows.associate { it.signId to it.toDomain() } }
    val activeQuiz = dao.observeActive().map { it?.toDomain() }
    val history = dao.observeHistory().map { rows -> rows.map { quiz ->
        SignQuizSummary(quiz.id, SignQuizMode.valueOf(quiz.mode), requireNotNull(quiz.completedAt), quiz.questionCount, quiz.correct)
    } }

    fun observeQuiz(id: String) = dao.observeQuiz(id).map { it?.toDomain() }

    suspend fun viewed(id: String) = database.withTransaction {
        val previous = dao.progress(id)?.toDomain() ?: SignProgress(id)
        dao.upsertProgress(previous.copy(lastSeenAt = now()).toEntity())
    }

    suspend fun toggleFavorite(id: String) = database.withTransaction {
        val previous = dao.progress(id)?.toDomain() ?: SignProgress(id)
        dao.upsertProgress(previous.copy(favorite = !previous.favorite).toEntity())
    }

    suspend fun start(
        version: String, mode: SignQuizMode, group: SignGroup?, questions: List<SignQuizQuestion>,
    ): Boolean = database.withTransaction {
        val id = UUID.randomUUID().toString()
        val row = RoadSignQuizEntity(id, version, mode.name, group?.name, now(), null, 1, 0, questions.size, 0)
        if (dao.insertQuiz(row) == -1L) return@withTransaction false
        dao.insertItems(questions.mapIndexed { position, question ->
            RoadSignQuizItemEntity(
                id, position, question.signId, question.mode.name, question.prompt, JSONArray(question.options).toString(),
                question.correctIndex, question.explanation, null, false,
            )
        })
        true
    }

    suspend fun select(id: String, position: Int, index: Int) = database.withTransaction {
        val session = dao.quiz(id)?.takeIf { it.quiz.activeSlot == 1 && it.quiz.position == position } ?: return@withTransaction
        val item = session.items.first { it.position == position }
        if (!item.checked && index in 0 until JSONArray(item.options).length()) dao.updateItem(item.copy(selection = index))
    }

    suspend fun check(id: String, position: Int) = database.withTransaction {
        val session = dao.quiz(id)?.takeIf { it.quiz.activeSlot == 1 && it.quiz.position == position } ?: return@withTransaction
        val item = session.items.first { it.position == position }
        if (item.checked || item.selection == null) return@withTransaction
        val correct = item.selection == item.correctIndex
        val time = now()
        val previous = dao.progress(item.signId)?.toDomain() ?: SignProgress(item.signId)
        dao.updateItem(item.copy(checked = true))
        dao.upsertProgress(previous.copy(lastSeenAt = time, review = previous.review.answer(correct, studyDay(time))).toEntity())
        if (correct) dao.updateQuiz(session.quiz.copy(correct = session.quiz.correct + 1))
    }

    suspend fun advance(id: String, position: Int): Boolean = database.withTransaction {
        val session = dao.quiz(id)?.takeIf { it.quiz.activeSlot == 1 && it.quiz.position == position } ?: return@withTransaction false
        if (session.items.none { it.position == position && it.checked }) return@withTransaction false
        val end = position == session.quiz.questionCount - 1
        dao.updateQuiz(if (end) session.quiz.copy(completedAt = now(), activeSlot = null) else session.quiz.copy(position = position + 1))
        end
    }

    suspend fun discard(id: String) = dao.discard(id)
}

internal class RoadSignsAssets(private val assets: AssetManager) {
    private val catalogLock = Mutex()
    private var loadedCatalog: RoadSignsCatalog? = null
    private val cache = object : LruCache<String, Bitmap>(12 * 1_024 * 1_024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun catalog(): RoadSignsCatalog? = withContext(Dispatchers.IO) {
        catalogLock.withLock {
            loadedCatalog?.let { return@withLock it }
            val input = try {
                assets.open("$SignAssetRoot/catalog.json", AssetManager.ACCESS_STREAMING)
            } catch (_: FileNotFoundException) {
                return@withLock null
            }
            readRoadSigns(input).also { loadedCatalog = it }
        }
    }

    suspend fun bitmap(graphic: SignGraphic): Bitmap = withContext(Dispatchers.IO) {
        cache.get(graphic.sha256)?.let { return@withContext it }
        val bytes = assets.open("$SignAssetRoot/${graphic.path}", AssetManager.ACCESS_STREAMING)
            .use { it.readBoundedBytes(MaxSignGraphicBytes) }
        require(bytes.signSha256() == graphic.sha256) { "Incorrect sign image checksum" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outMimeType == "image/png" && bounds.outWidth in 1..900 && bounds.outHeight in 1..900) { "Invalid sign image" }
        requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)).also { cache.put(graphic.sha256, it) }
    }
}

private fun SignProgress.toEntity() = RoadSignProgressEntity(
    signId, lastSeenAt, favorite, review.attempts, review.correctAttempts, review.streak, review.answeredDay, review.dueDay,
)

private fun RoadSignProgressEntity.toDomain() = SignProgress(
    signId, lastSeenAt, favorite, ReviewProgress(attempts, correctAttempts, streak, answeredDay, dueDay),
)

private fun RoadSignQuizWithItems.toDomain() = SignQuiz(
    quiz.id, quiz.version, SignQuizMode.valueOf(quiz.mode), quiz.signGroup?.let(SignGroup::valueOf),
    quiz.startedAt, quiz.completedAt, quiz.position, items.sortedBy { it.position }.map { row ->
        val options = JSONArray(row.options)
        SignQuizQuestion(row.signId, SignQuizMode.valueOf(row.mode), row.prompt, List(options.length(), options::getString),
            row.correctIndex, row.explanation, row.selection, row.checked)
    },
)
