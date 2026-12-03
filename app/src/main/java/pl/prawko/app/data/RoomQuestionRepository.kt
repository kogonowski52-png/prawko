package pl.prawko.app.data

import android.database.sqlite.SQLiteException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pl.prawko.app.data.local.CorrectAnswer
import pl.prawko.app.data.local.DatasetSource
import pl.prawko.app.data.local.QuestionDao
import pl.prawko.app.data.local.QuestionEntity
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionAnswers
import pl.prawko.app.domain.QuestionAvailability
import pl.prawko.app.domain.QuestionMedia
import pl.prawko.app.domain.QuestionMediaReference
import pl.prawko.app.domain.QuestionMediaRole
import pl.prawko.app.domain.QuestionRepository
import pl.prawko.app.domain.QuestionTranslation

internal class RoomQuestionRepository(
    private val dao: QuestionDao,
    private val source: DatasetSource = DatasetSource.VERIFIED_OFFICIAL,
    private val category: LicenseCategory = LicenseCategory.B,
) : QuestionRepository {
    private val catalogLock = Mutex()
    private var lastCatalog: Pair<String, List<Question>>? = null

    override val activeDatasetVersion: Flow<String?> =
        dao.observeActiveVersion(category.name, source)
            .catch { error ->
                if (error is SQLiteException) emit(null) else throw error
            }
            .distinctUntilChanged()

    override val availability: Flow<QuestionAvailability> =
        activeDatasetVersion.map { version ->
            if (version != null) QuestionAvailability.AVAILABLE else QuestionAvailability.UNAVAILABLE
        }.distinctUntilChanged()

    override fun observeQuestions(datasetVersion: String): Flow<List<Question>> = flow {
        val cached = catalogLock.withLock { lastCatalog?.takeIf { it.first == datasetVersion }?.second }
        if (cached != null) {
            emit(cached)
            return@flow
        }
        emitAll(dao.observeQuestions(datasetVersion, category.name, source)
            .map { rows ->
                if (rows.isEmpty()) return@map emptyList()

                catalogLock.withLock {
                    lastCatalog?.takeIf { it.first == datasetVersion }?.second ?: readCatalog(datasetVersion, rows)
                        .also { lastCatalog = datasetVersion to it }
                }
            })
    }.flowOn(Dispatchers.Default)

    // The app completes any official expansion before the first read. Test imports use versioned datasets.
    private suspend fun readCatalog(version: String, rows: List<QuestionEntity>): List<Question> {
        val categories = dao.categories(version).groupBy({ it.questionId }, { it.category })
        val translations = dao.translations(version).groupBy({ it.questionId }) {
            QuestionTranslation(it.language, it.prompt, it.optionA, it.optionB, it.optionC)
        }
        val media = dao.media(version).groupBy({ it.questionId }) {
            QuestionMediaReference(it.role, it.originalName, it.assetPath, it.type)
        }
        return rows.map { row ->
            row.toDomain(category, categories[row.id].orEmpty().toSet(), translations[row.id].orEmpty(), media[row.id].orEmpty())
        }
    }
}

private fun QuestionEntity.toDomain(
    category: LicenseCategory,
    categories: Set<String>,
    translations: List<QuestionTranslation>,
    media: List<QuestionMediaReference>,
): Question {
    val answers = when (correctAnswer) {
        CorrectAnswer.YES -> QuestionAnswers.YesNo(correctIsYes = true)
        CorrectAnswer.NO -> QuestionAnswers.YesNo(correctIsYes = false)
        else -> QuestionAnswers.MultipleChoice(
            optionA = requireNotNull(optionA),
            optionB = requireNotNull(optionB),
            optionC = requireNotNull(optionC),
            correct = QuestionAnswers.Choice.valueOf(correctAnswer.name),
        )
    }
    val primaryMedia = media.firstOrNull { it.role == QuestionMediaRole.QUESTION }
    return Question(
        id = id,
        datasetVersion = datasetVersion,
        category = category,
        prompt = prompt,
        points = points,
        answers = answers,
        media = if (primaryMedia?.type != null && primaryMedia.assetPath != null) {
            QuestionMedia(primaryMedia.type, primaryMedia.assetPath)
        } else {
            null
        },
        type = type,
        categories = categories,
        translations = translations,
        mediaReferences = media,
    )
}
