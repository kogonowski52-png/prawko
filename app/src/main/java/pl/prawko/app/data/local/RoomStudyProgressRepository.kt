package pl.prawko.app.data.local

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import pl.prawko.app.domain.AnswerChoice
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.StudyProgressRepository
import pl.prawko.app.domain.StudyQuestionProgress
import pl.prawko.app.domain.choices
import pl.prawko.app.domain.correctChoice
import pl.prawko.app.domain.study.ReviewProgress
import pl.prawko.app.domain.study.studyDay

internal class RoomStudyProgressRepository(
    private val database: PrawkoDatabase,
    internal val category: LicenseCategory = LicenseCategory.B,
) : StudyProgressRepository {
    private val dao = database.studyProgressDao()

    override fun observeProgress(datasetVersion: String): Flow<Map<String, StudyQuestionProgress>> =
        dao.observeProgress(datasetVersion, category.name)
            .map { rows ->
                rows.associate { row ->
                    row.questionId to StudyQuestionProgress(
                        attempts = row.attempts,
                        correctAttempts = row.correctAttempts,
                        lastCorrect = row.lastCorrect,
                        isFavorite = row.isFavorite,
                    )
                }
            }
            .distinctUntilChanged()

    override suspend fun recordAnswer(question: Question, choice: AnswerChoice, attemptId: String) {
        database.withTransaction {
            saveAnswer(question, choice, attemptId, System.currentTimeMillis())
        }
    }

    /** Called within the transaction that also commits the session answer, when there is one. */
    internal suspend fun saveAnswer(
        question: Question,
        choice: AnswerChoice,
        attemptId: String,
        answeredAt: Long,
    ): ReviewProgress {
        require(question.category == category && attemptId.isNotBlank() && choice in question.answers.choices)
        val reviewDao = database.studyReviewDao()
        val previous = reviewDao.progress(question.datasetVersion, category.name, question.id)?.toProgress() ?: ReviewProgress()
        val existing = dao.recordedAnswer(attemptId)
        if (existing != null) {
            check(existing.datasetVersion == question.datasetVersion && existing.questionId == question.id)
            check(existing.choice == choice && existing.category == category.name)
            return previous
        }
        val correct = question.answers.correctChoice == choice
        dao.recordAnswer(
            StudyAnswerEntity(
                attemptId = attemptId,
                datasetVersion = question.datasetVersion,
                questionId = question.id,
                choice = choice,
                correct = correct,
                answeredAtEpochMs = answeredAt,
                category = category.name,
            ),
        )
        return previous.answer(correct, studyDay(answeredAt)).also {
            reviewDao.saveProgress(it.toEntity(question.datasetVersion, question.id, category.name))
        }
    }

    override suspend fun setFavorite(datasetVersion: String, questionId: String, isFavorite: Boolean) {
        require(datasetVersion.isNotBlank() && questionId.isNotBlank())
        if (isFavorite) {
            dao.addFavorite(StudyFavoriteEntity(datasetVersion, questionId, category.name))
        } else {
            dao.removeFavorite(datasetVersion, questionId, category.name)
        }
    }
}
