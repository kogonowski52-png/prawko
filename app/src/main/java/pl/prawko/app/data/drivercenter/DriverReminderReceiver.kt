package pl.prawko.app.data.drivercenter

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import pl.prawko.app.MainActivity
import pl.prawko.app.PrawkoApplication
import pl.prawko.app.R
import pl.prawko.app.domain.drivercenter.ExamReminder
import pl.prawko.app.domain.drivercenter.PlannedDriverExam

internal const val OpenDriverExamExtra = "pl.prawko.app.OPEN_DRIVER_EXAM"
private const val AlarmAction = "pl.prawko.app.DRIVER_EXAM_REMINDER"
private const val ExamIdExtra = "examId"
private const val ReminderExtra = "reminder"
private const val ChannelId = "driver_exam_reminders"

class DriverReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val application = context.applicationContext as? PrawkoApplication ?: return
        val action = intent.action
        if (action !in systemUpdates && action != AlarmAction) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val driverCenter = application.container.driverCenter
                if (action in systemUpdates) driverCenter.refreshReminders()
                else {
                    val examId = intent.getStringExtra(ExamIdExtra)
                    val reminder = ExamReminder.entries.firstOrNull { it.name == intent.getStringExtra(ReminderExtra) }
                    if (examId != null && reminder != null) driverCenter.deliverReminder(examId, reminder)
                }
            } catch (error: Exception) {
                Log.w("DriverExamReminder", "Could not reconcile exam reminders", error)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val systemUpdates = setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)
    }
}

internal class AndroidDriverReminders(private val context: Context) : DriverReminderTransport {
    private val alarms by lazy { context.getSystemService(AlarmManager::class.java) }
    private val notifications by lazy { NotificationManagerCompat.from(context) }

    override fun canPost(): Boolean = driverNotificationsAvailable(context)

    override fun schedule(examId: String, reminder: ExamReminder, instant: Instant) {
        val intent = alarmIntent(reminder).putExtra(ExamIdExtra, examId)
        val pending = PendingIntent.getBroadcast(context, id(reminder), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, instant.toEpochMilli(), pending)
    }

    override fun cancel(reminder: ExamReminder) {
        val pending = PendingIntent.getBroadcast(context, id(reminder), alarmIntent(reminder), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)
        if (pending != null) {
            alarms.cancel(pending)
            pending.cancel()
        }
    }

    override fun post(exam: PlannedDriverExam, reminder: ExamReminder): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        if (!driverNotificationsAvailable(context)) return false
        if (Build.VERSION.SDK_INT >= 26) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(ChannelId, "Przypomnienia o egzaminie", NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val openExam = Intent(context, MainActivity::class.java).putExtra(OpenDriverExamExtra, true)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val target = PendingIntent.getActivity(context, 1_608, openExam, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val title = when (reminder) {
            ExamReminder.EXAM_DAY -> "Egzamin zaplanowany na dziś"
            ExamReminder.DAY_BEFORE -> "Egzamin zaplanowany na jutro"
            ExamReminder.THREE_DAYS -> "3 dni do egzaminu"
            ExamReminder.WEEK -> "7 dni do egzaminu"
        }
        val note = NotificationCompat.Builder(context, ChannelId)
            .setSmallIcon(R.drawable.ic_driver_reminder)
            .setContentTitle(title)
            .setContentText("Otwórz Mój egzamin w Zdajko, aby sprawdzić termin.")
            .setWhen(exam.start.toEpochMilli())
            .setContentIntent(target)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .build()
        notifications.notify(id(reminder), note)
        return true
    }

    override fun clearNotifications() = ExamReminder.entries.forEach { notifications.cancel(id(it)) }

    private fun alarmIntent(reminder: ExamReminder) = Intent(context, DriverReminderReceiver::class.java)
        .setAction(AlarmAction).putExtra(ReminderExtra, reminder.name)

    private fun id(reminder: ExamReminder) = 1_600 + reminder.daysBefore.toInt()
}

internal fun driverNotificationsAvailable(context: Context): Boolean {
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
    if (Build.VERSION.SDK_INT < 26) return true
    val channel = context.getSystemService(NotificationManager::class.java).getNotificationChannel(ChannelId)
    return channel?.importance != NotificationManager.IMPORTANCE_NONE
}
