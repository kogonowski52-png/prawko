package pl.prawko.app.data.local

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.exam.ExamAnswer
import pl.prawko.app.domain.exam.ExamHistoryItem
import pl.prawko.app.domain.exam.ExamMode
import pl.prawko.app.domain.exam.ExamQuestion
import pl.prawko.app.domain.exam.ExamRepository
import pl.prawko.app.domain.exam.ExamSession

internal class RoomExamRepository(
    private val database: PrawkoDatabase,
    private val category: LicenseCategory = LicenseCategory.B,
    private val hasPremium: (() -> Boolean)? = null,
) : ExamRepository {
    private val dao = database.examAttemptDao()

    override val activeSession: Flow<ExamSession?> = dao.observeActive(category)
        .map { it?.toSession() }
        .distinctUntilChanged()

    override fun observeSession(sessionId: String): Flow<ExamSession?> =
        dao.observeAttempt(sessionId, category).map { it?.toSession() }.distinctUntilChanged()

    override fun observeResults() = observeResults(onlyTrials = false)

    fun observeResults(onlyTrials: Boolean): Flow<List<ExamHistoryItem>> = dao.observeResults(category, onlyTrials)
        .map { rows ->
            rows.map {
                ExamHistoryItem(it.toSession(), requireNotNull(it.attempt.completedAtEpochMs))
            }
        }
        .distinctUntilChanged()

    override suspend fun start(session: ExamSession): Boolean = database.withTransaction {
        require(session.category == category && session.id.isNotBlank() && session.datasetVersion.isNotBlank())
        require(session.completion == null && session.completedAtEpochMs == null)
        require(session.questions.isNotEmpty() && session.answers.isEmpty() && session.selection == null)
        val trial = if (hasPremium?.invoke() == false) {
            if (session.mode != ExamMode.WORD || !dao.trialQuota().canReserve) return@withTransaction false
            ExamTrialUse.RESERVED
        } else ExamTrialUse.NONE
        if (dao.insertAttempt(session.toEntity(trial)) == -1L) return@withTransaction false
        dao.insertQuestions(
            session.questions.mapIndexed { position, question ->
                ExamAttemptQuestionEntity(
                    attemptId = session.id,
                    position = position,
                    questionId = question.questionId,
                    type = question.type,
                    points = question.points,
                    correctChoice = question.correctChoice,
                    requiresMedia = question.requiresMedia,
                )
            },
        )
        true
    }

    override suspend fun save(previous: ExamSession, session: ExamSession): Boolean = database.withTransaction {
        checkTransition(previous, session)
        val attempt = dao.attempt(previous.id, category) ?: return@withTransaction false
        val stored = attempt.toSession()
        if (stored == session) return@withTransaction true
        if (stored != previous || stored.completion != null) return@withTransaction false

        val firstChoice = session.answers.drop(previous.answers.size).any { it.choice != null }
        val trial = when {
            attempt.attempt.trialUse != ExamTrialUse.RESERVED -> attempt.attempt.trialUse
            firstChoice -> ExamTrialUse.USED
            session.completion != null -> ExamTrialUse.NONE
            else -> ExamTrialUse.RESERVED
        }
        dao.updateAttempt(session.toEntity(trial))
        for (position in previous.answers.size until session.answers.size) {
            val answer = session.answers[position]
            check(dao.commitAnswer(session.id, position, answer.choice) == 1)
        }
        true
    }

    private fun checkTransition(previous: ExamSession, session: ExamSession) {
        require(session.id == previous.id && session.datasetVersion == previous.datasetVersion)
        require(session.category == previous.category && session.questions == previous.questions)
        require(session.mode == previous.mode)
        require(session.bootId == previous.bootId && session.startedAtElapsedMs == previous.startedAtElapsedMs)
        require(session.startedAtEpochMs == previous.startedAtEpochMs)
        require((session.completion == null) == (session.completedAtEpochMs == null))
        require(session.answers.size <= session.questions.size)
        require(session.answers.take(previous.answers.size) == previous.answers)
        require(session.answers.zip(session.questions).all { (answer, question) -> answer.questionId == question.questionId })
    }
}

private fun ExamSession.toEntity(trial: ExamTrialUse) = ExamAttemptEntity(
    id = id,
    datasetVersion = datasetVersion,
    category = category,
    bootId = bootId,
    startedAtElapsedMs = startedAtElapsedMs,
    startedAtEpochMs = startedAtEpochMs,
    questionStartedAtElapsedMs = questionStartedAtElapsedMs,
    selection = selection,
    completion = completion,
    completedAtEpochMs = completedAtEpochMs,
    activeSlot = if (completion == null) 1 else null,
    mode = mode,
    waitingForMediaSinceMs = waitingForMediaSinceMs,
    mediaWaitMs = mediaWaitMs,
    trialUse = trial,
)

private fun ExamAttemptWithQuestions.toSession(): ExamSession {
    val ordered = questions.sortedBy { it.position }
    return ExamSession(
        id = attempt.id,
        datasetVersion = attempt.datasetVersion,
        category = attempt.category,
        bootId = attempt.bootId,
        startedAtElapsedMs = attempt.startedAtElapsedMs,
        startedAtEpochMs = attempt.startedAtEpochMs,
        questionStartedAtElapsedMs = attempt.questionStartedAtElapsedMs,
        questions = ordered.map { ExamQuestion(it.questionId, it.type, it.points, it.correctChoice, it.requiresMedia) },
        answers = ordered.filter { it.isAnswered }.map { ExamAnswer(it.questionId, it.answerChoice) },
        selection = attempt.selection,
        completion = attempt.completion,
        completedAtEpochMs = attempt.completedAtEpochMs,
        mode = attempt.mode,
        waitingForMediaSinceMs = attempt.waitingForMediaSinceMs,
        mediaWaitMs = attempt.mediaWaitMs,
    )
}
