package pl.prawko.app.data.drivercenter

import java.time.Clock
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pl.prawko.app.domain.drivercenter.DriverCategory
import pl.prawko.app.domain.drivercenter.DriverCenterState
import pl.prawko.app.domain.drivercenter.DriverChecklistItem
import pl.prawko.app.domain.drivercenter.DriverExamDraft
import pl.prawko.app.domain.drivercenter.DriverExamValidation
import pl.prawko.app.domain.drivercenter.DriverGuideStep
import pl.prawko.app.domain.drivercenter.ExamReminder
import pl.prawko.app.domain.drivercenter.PlannedDriverExam
import pl.prawko.app.domain.drivercenter.containsDriverIdentifier
import pl.prawko.app.domain.drivercenter.guideSteps
import pl.prawko.app.domain.drivercenter.validate
import pl.prawko.app.domain.drivercenter.window

internal interface DriverReminderTransport {
    fun canPost(): Boolean
    fun schedule(examId: String, reminder: ExamReminder, instant: Instant)
    fun cancel(reminder: ExamReminder)
    fun post(exam: PlannedDriverExam, reminder: ExamReminder): Boolean
    fun clearNotifications()
}

internal class DriverCenterService(
    private val store: DriverCenterStore,
    private val transport: DriverReminderTransport,
    val clock: Clock = Clock.systemUTC(),
) {
    private val reminderLock = Mutex()
    val state = store.state

    suspend fun saveExam(draft: DriverExamDraft): DriverExamValidation? = reminderLock.withLock {
        val previous = state.first().exam
        draft.validate(clock.instant(), previous?.details)?.let { return@withLock it }
        val details = draft.copy(location = draft.location.trim(), notes = draft.notes.trim())
        val sameDate = previous?.let { it.details.date == details.date && it.details.time == details.time } == true
        val exam = PlannedDriverExam(if (sameDate) requireNotNull(previous).id else UUID.randomUUID().toString(), details)
        val saved = store.update { current ->
            current.copy(exam = exam, sentReminders = if (sameDate) current.sentReminders else emptySet())
        }
        if (!sameDate) transport.clearNotifications()
        schedule(saved)
        null
    }

    suspend fun deleteExam() = reminderLock.withLock {
        val saved = store.update { it.copy(exam = null, remindersEnabled = false, sentReminders = emptySet()) }
        transport.clearNotifications()
        schedule(saved)
    }

    suspend fun enableReminders(enabled: Boolean) = reminderLock.withLock {
        val saved = store.update { it.copy(remindersEnabled = enabled && it.exam != null) }
        if (!enabled) transport.clearNotifications()
        schedule(saved)
    }

    suspend fun refreshReminders() = reminderLock.withLock { schedule(state.first()) }

    suspend fun deliverReminder(examId: String, reminder: ExamReminder) = reminderLock.withLock {
        val current = state.first()
        val exam = current.exam ?: return@withLock
        if (exam.id != examId || !current.remindersEnabled || reminder in current.sentReminders) return@withLock
        val now = clock.instant()
        if (now in exam.window(reminder) && transport.canPost() && transport.post(exam, reminder)) {
            schedule(store.update { it.copy(sentReminders = it.sentReminders + reminder) })
        } else {
            schedule(current)
        }
    }

    private fun schedule(current: DriverCenterState) {
        val now = clock.instant()
        val exam = current.exam?.takeIf { current.remindersEnabled && transport.canPost() }
        for (reminder in ExamReminder.entries) {
            val window = exam?.window(reminder)
            if (window != null && window.start < window.end && now < window.end && reminder !in current.sentReminders) {
                transport.schedule(exam.id, reminder, maxOf(now.plusSeconds(1), window.start))
            } else {
                transport.cancel(reminder)
            }
        }
    }

    suspend fun saveChecklistItem(id: String?, title: String): Boolean {
        val text = title.trim()
        if (text.isEmpty() || text.length > 120 || containsDriverIdentifier(text)) return false
        store.update { current ->
            val items = if (id == null) current.checklist + DriverChecklistItem(UUID.randomUUID().toString(), text)
            else current.checklist.map { if (it.id == id) it.copy(title = text) else it }
            current.copy(checklist = items)
        }
        return true
    }

    suspend fun setChecklistItem(id: String, checked: Boolean) {
        store.update { current ->
            current.copy(checklist = current.checklist.map { if (it.id == id) it.copy(checked = checked) else it })
        }
    }

    suspend fun deleteChecklistItem(id: String) {
        store.update { current -> current.copy(checklist = current.checklist.filterNot { it.id == id }) }
    }

    suspend fun setGuideStep(category: DriverCategory, step: DriverGuideStep, complete: Boolean) {
        require(step in category.guideSteps())
        store.update { current ->
            val marked = current.guideProgress[category].orEmpty()
            val updated = if (complete) marked + step else marked - step
            val progress = if (updated.isEmpty()) current.guideProgress - category else current.guideProgress + (category to updated)
            current.copy(guideProgress = progress)
        }
    }
}
