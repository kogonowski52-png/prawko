package pl.prawko.app.data.local

import androidx.room.withTransaction
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import pl.prawko.app.domain.AnswerChoice
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.choices
import pl.prawko.app.domain.correctChoice
import pl.prawko.app.domain.study.ReviewSession
import pl.prawko.app.domain.study.StudyPlanRecords
import pl.prawko.app.domain.study.StudyGoal
import pl.prawko.app.domain.study.StudyReviewRepository
import pl.prawko.app.domain.study.pickReviews
import pl.prawko.app.domain.study.studyDay
import pl.prawko.app.domain.study.planStart

internal class RoomStudyReviewRepository(
    private val database: PrawkoDatabase,
    private val answers: RoomStudyProgressRepository,
    private val now: () -> Long = System::currentTimeMillis,
) : StudyReviewRepository {
    private val dao = database.studyReviewDao()

    override fun observeReviews(datasetVersion: String) = dao.observeProgress(datasetVersion)
        .map { rows -> rows.associate { it.questionId to it.toProgress() } }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

    override fun observeFavorite(datasetVersion: String, questionId: String) =
        database.studyProgressDao().observeFavorite(datasetVersion, questionId).distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observePlan(datasetVersion: String, today: Long) = dao.observeFirstDay(datasetVersion)
        .map { planStart(today, it) }
        .distinctUntilChanged()
        .flatMapLatest { first -> dao.observePlan(datasetVersion, first, first + 6).map { StudyPlanRecords(first, today, it) } }
        .distinctUntilChanged()

    override fun observeSession(datasetVersion: String, sessionId: String) =
        dao.observeSession(datasetVersion, sessionId).map { row ->
            row?.let { ReviewSession(it.summary, it.current) }
        }.distinctUntilChanged()

    override suspend fun openToday(questions: List<Question>, goal: StudyGoal): String? =
        withContext(Dispatchers.Default) {
            val version = questions.firstOrNull()?.datasetVersion ?: return@withContext null
            val distinct = questions.filter { it.datasetVersion == version }.distinctBy(Question::id)
            val day = studyDay(now())
            database.withTransaction {
                dao.sessionForDay(version, day)?.let { return@withTransaction it }
                val progress = dao.progress(version).associate { it.questionId to it.toProgress() }
                val queue = pickReviews(distinct, progress, day, goal.questionCount)
                if (queue.isEmpty()) return@withTransaction null
                val id = UUID.randomUUID().toString()
                dao.addSession(StudyReviewSessionEntity(id, version, day, queue.size))
                dao.addQuestions(queue.mapIndexed { position, candidate ->
                    StudyReviewQuestionEntity(id, position, candidate.question.id, candidate.kind)
                })
                id
            }
        }

    override suspend fun select(sessionId: String, position: Int, question: Question, choice: AnswerChoice) {
        require(choice in question.answers.choices)
        database.withTransaction {
            val current = currentQuestion(sessionId, position, question) ?: return@withTransaction
            if (current.correct == null) dao.select(sessionId, position, choice)
        }
    }

    override suspend fun check(sessionId: String, position: Int, question: Question) {
        database.withTransaction {
            val current = currentQuestion(sessionId, position, question) ?: return@withTransaction
            val choice = current.selection ?: return@withTransaction
            if (current.correct != null) return@withTransaction
            val progress = answers.saveAnswer(question, choice, "review/$sessionId/$position", now())
            dao.check(sessionId, position, question.answers.correctChoice == choice, progress.needsPractice)
        }
    }

    override suspend fun advance(sessionId: String, position: Int) {
        database.withTransaction {
            val question = dao.sessionQuestion(sessionId, position)
            if (question?.correct != null) dao.advance(sessionId, position)
        }
    }

    private suspend fun currentQuestion(id: String, position: Int, question: Question): StudyReviewQuestionEntity? {
        val session = dao.session(id) ?: return null
        if (session.position != position) return null
        check(session.datasetVersion == question.datasetVersion)
        return dao.sessionQuestion(id, position)?.also { check(it.questionId == question.id) }
    }
}
