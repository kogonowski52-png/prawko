package pl.prawko.app.data.drivercenter

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import pl.prawko.app.domain.drivercenter.DriverCategory
import pl.prawko.app.domain.drivercenter.DriverExamDraft
import pl.prawko.app.domain.drivercenter.DriverExamKind
import pl.prawko.app.domain.drivercenter.DriverGuideStep
import pl.prawko.app.domain.drivercenter.ExamReminder
import pl.prawko.app.domain.drivercenter.PlannedDriverExam

@RunWith(AndroidJUnit4::class)
class DriverCenterStorageTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), ZoneOffset.UTC)
    private val sample = DriverExamDraft(LocalDate.of(2026, 12, 21), LocalTime.of(9, 15), DriverExamKind.PRACTICE, DriverCategory.C_E,
        "WORD testowy", "Notatka testowa o dojeździe")

    @Test
    fun reopensTheActualDataStoreWithEditedDateChecklistAndGuideState() = runBlocking {
        val file = File(context.cacheDir, "driver-center-${UUID.randomUUID()}.preferences_pb")
        var scope = SupervisorJob()
        fun open(): DriverCenterService {
            val datastore = PreferenceDataStoreFactory.create(scope = CoroutineScope(scope + Dispatchers.IO)) { file }
            return DriverCenterService(LocalDriverCenterStore(datastore), NoDriverReminders, clock)
        }
        try {
            val original = open()
            assertNull(original.saveExam(sample))
            val changed = sample.copy(date = sample.date.plusDays(2), time = LocalTime.of(12, 45))
            assertNull(original.saveExam(changed))
            original.enableReminders(true)
            original.setChecklistItem("booking", true)
            original.setGuideStep(DriverCategory.C_E, DriverGuideStep.SCHOOL, true)
            val expected = original.state.first()
            assertEquals(changed, expected.exam?.details)
            scope.cancelAndJoin()
            scope = SupervisorJob()
            val restarted = open()
            assertEquals(expected, restarted.state.first())
            restarted.deleteExam()
            val cleared = restarted.state.first()
            assertNull(cleared.exam)
            assertFalse(cleared.remindersEnabled)
            assertTrue(cleared.checklist.first().checked)
            assertEquals(setOf(DriverGuideStep.SCHOOL), cleared.guideProgress[DriverCategory.C_E])
        } finally {
            scope.cancelAndJoin()
            file.delete()
        }
        Unit
    }

    @Test
    fun nativeNotificationUsesTheExamChannelAndKeepsLocalNotesPrivate() {
        val permission = Manifest.permission.POST_NOTIFICATIONS
        val device = InstrumentationRegistry.getInstrumentation().uiAutomation
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED) {
            device.grantRuntimePermission(context.packageName, permission)
        }
        val transport = AndroidDriverReminders(context)
        val notifications = context.getSystemService(NotificationManager::class.java)
        try {
            assertTrue(transport.post(PlannedDriverExam("native-test", sample), ExamReminder.DAY_BEFORE))
            val stop = SystemClock.elapsedRealtime() + 10_000
            var notification: Notification? = null
            while (notification == null && SystemClock.elapsedRealtime() < stop) {
                notification = notifications.activeNotifications.map { it.notification }.singleOrNull {
                    it.extras.getCharSequence(Notification.EXTRA_TITLE) == "Egzamin zaplanowany na jutro"
                }
                if (notification == null) SystemClock.sleep(50)
            }
            assertNotNull(notification)
            val posted = requireNotNull(notification)
            if (Build.VERSION.SDK_INT >= 26) assertEquals("driver_exam_reminders", posted.channelId)
            assertEquals(Notification.VISIBILITY_PRIVATE, posted.visibility)
            val message = posted.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
            assertFalse(message.contains(sample.location))
            assertFalse(message.contains(sample.notes))
            assertNotNull(posted.contentIntent)
        } finally {
            transport.clearNotifications()
        }
    }
}

internal object NoDriverReminders : DriverReminderTransport {
    override fun canPost() = false
    override fun schedule(examId: String, reminder: ExamReminder, instant: Instant) = Unit
    override fun cancel(reminder: ExamReminder) = Unit
    override fun post(exam: PlannedDriverExam, reminder: ExamReminder) = false
    override fun clearNotifications() = Unit
}
