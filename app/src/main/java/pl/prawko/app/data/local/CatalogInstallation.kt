package pl.prawko.app.data.local

import androidx.room.withTransaction
import pl.prawko.app.data.importing.CatalogBundle
import pl.prawko.app.data.importing.CatalogMedia
import pl.prawko.app.data.importing.CatalogQuestion
import pl.prawko.app.domain.QuestionLanguage
import pl.prawko.app.domain.QuestionMediaRole
import pl.prawko.app.domain.QuestionMediaType
import pl.prawko.app.domain.QuestionType

internal class CatalogVersionConflictException : IllegalStateException("Catalog version already exists with a different payload")

/** Installs a version atomically. An official expansion may append rows and fill empty media paths. */
internal suspend fun PrawkoDatabase.installCatalog(
    bundle: CatalogBundle,
    payloadSha256: String,
    activateDemo: Boolean = false,
    reconcileActiveCategories: Boolean = false,
): Boolean = withTransaction {
    val dao = questionDao()
    val version = bundle.datasetVersion
    val source = DatasetSource.valueOf(bundle.source)
    val existing = dao.dataset(version)
    if (existing?.payloadSha256 == payloadSha256 && existing.source == source) {
        if (source == DatasetSource.DEMO && activateDemo) {
            bundle.enabledCategories.forEach { dao.activateDataset(ActiveQuestionDatasetEntity(it, version)) }
        }
        return@withTransaction false
    }

    val metadata = QuestionDatasetEntity(version, source, bundle.sourceReference, bundle.category, bundle.sourceSha256, payloadSha256)
    if (existing == null) {
        dao.insertDataset(metadata)
        dao.insertContent(version, bundle.questions)
    } else {
        if (bundle.category != null || source != DatasetSource.VERIFIED_OFFICIAL || existing.source != source ||
            existing.sourceSha256 != bundle.sourceSha256
        ) throw CatalogVersionConflictException()
        if (!reconcileActiveCategories && !bundle.enabledCategories.containsAll(dao.activeCategories(version))) {
            throw CatalogVersionConflictException()
        }
        dao.expandOfficialCatalog(bundle)
        dao.updateDataset(metadata)
    }
    if (source == DatasetSource.VERIFIED_OFFICIAL || activateDemo) {
        if (reconcileActiveCategories) dao.removeDisabledCategories(version, bundle.enabledCategories)
        bundle.enabledCategories.forEach { dao.activateDataset(ActiveQuestionDatasetEntity(it, version)) }
    }
    true
}

private suspend fun QuestionDao.expandOfficialCatalog(bundle: CatalogBundle) {
    val version = bundle.datasetVersion

    val previous = questions(version).associateBy(QuestionEntity::id)
    val categories = categories(version).groupBy { it.questionId }
    val translations = translations(version).groupBy { it.questionId }
    val media = media(version).groupBy { it.questionId }
    val incoming = bundle.questions.associateBy(CatalogQuestion::id)
    val updatedMedia = ArrayList<QuestionMediaEntity>()
    for ((id, stored) in previous) {
        val question = incoming[id] ?: throw CatalogVersionConflictException()
        val newMedia = question.media.map { it.toEntity(version, id) }
        val oldMedia = media[id].orEmpty().associateBy(QuestionMediaEntity::role)
        if (stored != question.toEntity(version) ||
            categories[id].orEmpty().toSet() != question.categoryRows(version).toSet() ||
            translations[id].orEmpty().toSet() != question.translationRows(version).toSet() ||
            oldMedia.size != newMedia.size
        ) throw CatalogVersionConflictException()
        for (replacement in newMedia) {
            val current = oldMedia[replacement.role] ?: throw CatalogVersionConflictException()
            if (replacement == current) continue
            if (current.assetPath != null || replacement.assetPath == null || replacement.originalName != current.originalName ||
                replacement.type != current.type
            ) throw CatalogVersionConflictException()
            updatedMedia.add(replacement)
        }
    }
    insertContent(version, bundle.questions.filter { it.id !in previous })
    updateMedia(updatedMedia)
}

private suspend fun QuestionDao.insertContent(version: String, questions: List<CatalogQuestion>) {
    if (questions.isEmpty()) return
    insertQuestions(questions.map { it.toEntity(version) })
    insertCategories(questions.flatMap { it.categoryRows(version) })
    insertTranslations(questions.flatMap { it.translationRows(version) })
    insertMedia(questions.flatMap { question -> question.media.map { it.toEntity(version, question.id) } })
}

private fun CatalogQuestion.toEntity(version: String) = QuestionEntity(
    datasetVersion = version,
    id = id,
    type = QuestionType.valueOf(type),
    prompt = prompt,
    points = points,
    correctAnswer = CorrectAnswer.valueOf(correctAnswer),
    optionA = optionA,
    optionB = optionB,
    optionC = optionC,
)

private fun CatalogQuestion.categoryRows(version: String) =
    categories.map { QuestionCategoryEntity(version, id, it) }

private fun CatalogQuestion.translationRows(version: String) = translations.map { text ->
    QuestionTranslationEntity(version, id, QuestionLanguage.valueOf(text.language), text.prompt, text.optionA, text.optionB, text.optionC)
}

private fun CatalogMedia.toEntity(version: String, questionId: String): QuestionMediaEntity {
    val type = when ((assetPath ?: originalName).substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> QuestionMediaType.IMAGE
        "wmv", "mp4" -> QuestionMediaType.VIDEO
        else -> null
    }
    return QuestionMediaEntity(version, questionId, QuestionMediaRole.valueOf(role), originalName, assetPath, type)
}
