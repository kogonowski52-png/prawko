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
import pl.prawko.app.domain.study.PremiumAnalytics
import pl.prawko.app.domain.study.ReviewCandidate
import pl.prawko.app.domain.study.ReviewPlanOptions
import pl.prawko.app.domain.study.ReviewProgress
import pl.prawko.app.domain.study.TrainingOptions
import pl.prawko.app.domain.study.TrainingPreset
import pl.prawko.app.domain.study.buildPremiumAnalytics
import pl.prawko.app.domain.study.errorQueue
import pl.prawko.app.domain.study.trainingQueue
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
    private val category = answers.category.name

    override fun observeReviews(datasetVersion: String) = dao.observeProgress(datasetVersion, category)
        .map { rows -> rows.associate { it.questionId to it.toProgress() } }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

    override fun observeFavorite(datasetVersion: String, questionId: String) =
        database.studyProgressDao().observeFavorite(datasetVersion, questionId, category).distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observePlan(datasetVersion: String, today: Long) = dao.observeFirstDay(datasetVersion, category)
        .map { planStart(today, it) }
        .distinctUntilChanged()
        .flatMapLatest { first -> dao.observePlan(datasetVersion, category, first, first + 6).map { StudyPlanRecords(first, today, it) } }
        .distinctUntilChanged()

    override fun observeSession(datasetVersion: String, sessionId: String) =
        dao.observeSession(datasetVersion, category, sessionId).map { row ->
            row?.let { ReviewSession(it.summary, it.current, it.requiresPremium) }
        }.distinctUntilChanged()

    override suspend fun openToday(questions: List<Question>, options: ReviewPlanOptions): String? =
        openSession(questions, daily = true) { questions, progress, day ->
            pickReviews(questions, progress, day, options.count, newPercent = options.newPercent)
        }

    override suspend fun openTraining(questions: List<Question>, options: TrainingOptions): String? =
        openSession(questions, daily = false) { questions, progress, day -> trainingQueue(questions, progress, day, options) }

    override suspend fun openErrors(questions: List<Question>, count: Int): String? =
        openSession(questions, daily = false) { questions, progress, _ -> errorQueue(questions, progress, count) }

    private suspend fun openSession(
        questions: List<Question>,
        daily: Boolean,
        select: (List<Question>, Map<String, ReviewProgress>, Long) -> List<ReviewCandidate>,
    ): String? = withContext(Dispatchers.Default) {
        val version = questions.firstOrNull()?.datasetVersion ?: return@withContext null
        val distinct = questions.filter { it.datasetVersion == version && it.category == answers.category && category in it.categories }.distinctBy(Question::id)
        val day = studyDay(now())
        database.withTransaction {
            if (daily) dao.sessionForDay(version, category, day)?.let { return@withTransaction it }
            val progress = dao.progress(version, category).associate { it.questionId to it.toProgress() }
            val queue = select(distinct, progress, day)
            if (queue.isEmpty()) return@withTransaction null
            val id = UUID.randomUUID().toString()
            dao.addSession(StudyReviewSessionEntity(id, version, day, queue.size, dailySlot = day.takeIf { daily }, category = category))
            dao.addQuestions(queue.mapIndexed { position, candidate ->
                StudyReviewQuestionEntity(id, position, candidate.question.id, candidate.kind)
            })
            id
        }
    }

    override fun observeTrainingPresets(datasetVersion: String) = dao.observePresets(datasetVersion, category).map { presets ->
        presets.map { TrainingPreset(it.name, it.toOptions()) }
    }.distinctUntilChanged()

    override suspend fun savePreset(datasetVersion: String, preset: TrainingPreset) {
        require(preset.name == preset.name.trim() && preset.name.length in 1..36)
        val options = preset.options
        dao.savePreset(
            TrainingPresetEntity(datasetVersion, preset.name, options.count, options.type, options.points, options.status, options.randomOrder, category),
        )
    }

    override suspend fun deletePreset(datasetVersion: String, name: String) = dao.deletePreset(datasetVersion, category, name)

    override suspend fun analytics(questions: List<Question>): PremiumAnalytics = withContext(Dispatchers.Default) {
        val version = questions.first().datasetVersion
        val (progress, answers, sessions) = database.withTransaction {
            Triple(dao.progress(version, category), dao.answers(version, category), dao.recentSessions(version, category))
        }
        buildPremiumAnalytics(questions, progress.associate { it.questionId to it.toProgress() }, answers, sessions, studyDay(now()))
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
            if (dao.session(sessionId, category)?.position != position) return@withTransaction
            val question = dao.sessionQuestion(sessionId, position)
            if (question?.correct != null) dao.advance(sessionId, position)
        }
    }

    private suspend fun currentQuestion(id: String, position: Int, question: Question): StudyReviewQuestionEntity? {
        val session = dao.session(id, category) ?: return null
        if (session.position != position) return null
        check(session.datasetVersion == question.datasetVersion && question.category == answers.category)
        return dao.sessionQuestion(id, position)?.also { check(it.questionId == question.id) }
    }
}
