package pl.prawko.app.data.drivercenter

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import pl.prawko.app.domain.drivercenter.DriverCategory
import pl.prawko.app.domain.drivercenter.DriverCenterState
import pl.prawko.app.domain.drivercenter.DriverExamDraft
import pl.prawko.app.domain.drivercenter.DriverExamKind
import pl.prawko.app.domain.drivercenter.DriverGuideStep
import pl.prawko.app.domain.drivercenter.ExamReminder
import pl.prawko.app.domain.drivercenter.PlannedDriverExam

class DriverCenterServiceTest {
    private val store = MemoryStore()
    private val transport = RecordingReminders()
    private val clock = AdjustableClock(Instant.parse("2026-12-05T07:00:00Z"))
    private val service = DriverCenterService(store, transport, clock)
    private val draft = DriverExamDraft(LocalDate.of(2026, 12, 17), LocalTime.of(10, 30), DriverExamKind.THEORY, DriverCategory.B, "WORD Poznań")

    @Test
    fun optInSchedulesFourDatesAndRecoversAfterRestartOrPermissionChange() = runTest {
        assertNull(service.saveExam(draft))
        assertTrue(transport.scheduled.isEmpty())
        transport.permission = false
        service.enableReminders(true)
        assertTrue(transport.scheduled.isEmpty())
        assertTrue(store.state.value.remindersEnabled)
        transport.permission = true
        DriverCenterService(store, transport, clock).refreshReminders()
        assertEquals(ExamReminder.entries.toSet(), transport.scheduled.keys)
        assertEquals(Instant.parse("2026-12-10T08:00:00Z"), transport.scheduled.getValue(ExamReminder.WEEK).second)
        transport.scheduled.clear()
        clock.value = Instant.parse("2026-12-15T08:00:00Z")
        DriverCenterService(store, transport, clock).refreshReminders()
        assertEquals(setOf(ExamReminder.DAY_BEFORE, ExamReminder.EXAM_DAY), transport.scheduled.keys)
        service.enableReminders(false)
        assertFalse(store.state.value.remindersEnabled)
        assertTrue(transport.scheduled.isEmpty())
    }

    @Test
    fun deliveryIsIdempotentAcrossTimeChangesAndOldAlarmsDoNotReachAnEditedExam() = runTest {
        service.saveExam(draft)
        service.enableReminders(true)
        val first = requireNotNull(store.state.value.exam)
        clock.value = Instant.parse("2026-12-09T08:00:00Z")
        service.deliverReminder(first.id, ExamReminder.WEEK)
        assertTrue(transport.posted.isEmpty())
        clock.value = Instant.parse("2026-12-10T09:00:00Z")
        service.deliverReminder(first.id, ExamReminder.WEEK)
        DriverCenterService(store, transport, clock).deliverReminder(first.id, ExamReminder.WEEK)
        assertEquals(listOf(ExamReminder.WEEK), transport.posted)
        service.saveExam(draft.copy(notes = "Wejście dla kandydatów"))
        assertEquals(first.id, store.state.value.exam?.id)
        assertEquals(setOf(ExamReminder.WEEK), store.state.value.sentReminders)
        service.saveExam(draft.copy(date = draft.date.plusDays(2)))
        assertNotEquals(first.id, store.state.value.exam?.id)
        assertTrue(store.state.value.sentReminders.isEmpty())
        service.deliverReminder(first.id, ExamReminder.WEEK)
        assertEquals(1, transport.posted.size)
        service.deleteExam()
        assertNull(store.state.value.exam)
        assertTrue(transport.scheduled.isEmpty())
        assertFalse(store.state.value.remindersEnabled)
    }

    @Test
    fun checklistAndGuideKeepSeparateEditsAcrossCategories() = runTest {
        val original = store.state.value.checklist.first()
        service.setChecklistItem(original.id, true)
        assertTrue(service.saveChecklistItem(original.id, "Sprawdź wiadomość z WORD"))
        assertTrue(store.state.value.checklist.first().checked)
        assertTrue(service.saveChecklistItem(null, "Przygotuj bilet autobusowy"))
        assertFalse(service.saveChecklistItem(null, "Numer 00000000000"))
        service.deleteChecklistItem(original.id)
        assertFalse(store.state.value.checklist.any { it.id == original.id })
        service.setGuideStep(DriverCategory.B, DriverGuideStep.PROFILE, true)
        service.setGuideStep(DriverCategory.A, DriverGuideStep.SCHOOL, true)
        assertEquals(setOf(DriverGuideStep.PROFILE), store.state.value.guideProgress[DriverCategory.B])
        assertEquals(setOf(DriverGuideStep.SCHOOL), store.state.value.guideProgress[DriverCategory.A])
        service.setGuideStep(DriverCategory.A, DriverGuideStep.SCHOOL, false)
        assertFalse(DriverCategory.A in store.state.value.guideProgress)
    }

    private class MemoryStore : DriverCenterStore {
        override val state = MutableStateFlow(DriverCenterState())
        override suspend fun update(change: (DriverCenterState) -> DriverCenterState): DriverCenterState = change(state.value).also { state.value = it }
    }

    private class RecordingReminders : DriverReminderTransport {
        var permission = true
        val scheduled = mutableMapOf<ExamReminder, Pair<String, Instant>>()
        val posted = mutableListOf<ExamReminder>()
        override fun canPost() = permission
        override fun schedule(examId: String, reminder: ExamReminder, instant: Instant) { scheduled[reminder] = examId to instant }
        override fun cancel(reminder: ExamReminder) { scheduled.remove(reminder) }
        override fun post(exam: PlannedDriverExam, reminder: ExamReminder): Boolean = posted.add(reminder)
        override fun clearNotifications() = Unit
    }

    private class AdjustableClock(var value: Instant) : Clock() {
        override fun instant() = value
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = fixed(value, zone)
    }
}
