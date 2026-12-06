package app.londontrainer

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.edit
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Hours a reminder can be set for, 24-hour clock. */
val ReminderHours = listOf(8, 12, 19, 21)
const val DefaultReminderHour = 19
private const val WindowMs = 15 * 60 * 1000L

/** Today at `hour` if that's still ahead, otherwise tomorrow. */
fun nextReminder(now: LocalDateTime, hour: Int): LocalDateTime {
    val todayAt = now.toLocalDate().atTime(hour, 0)
    return if (todayAt.isAfter(now)) todayAt else todayAt.plusDays(1)
}

/** What the reminder says, or null to stay quiet: nothing is due, or you've already practiced today. */
fun reminderText(due: Int, practicedToday: Boolean): String? = when {
    due <= 0 || practicedToday -> null
    due == 1 -> "1 position is ready for review. It only takes a minute."
    else -> "$due positions are ready for review. A few minutes keeps the London fresh."
}

/**
 * The opt-in daily review reminder: a one-shot alarm with a 15-minute window, re-armed each time it
 * fires. Windowed alarms need no exact-alarm permission; inexact *repeating* ones can slip by hours.
 *
 * ponytail: no RECEIVE_BOOT_COMPLETED (no new permissions), so after a reboot or force-stop the
 * reminder resumes the next time the app is opened. Add a boot receiver if that gap matters.
 */
class Reminders(private val context: Context) {
    private val prefs = context.getSharedPreferences("reminder", Context.MODE_PRIVATE)

    val enabled get() = prefs.getBoolean("enabled", false)
    val hour get() = prefs.getInt("hour", DefaultReminderHour).takeIf { it in ReminderHours } ?: DefaultReminderHour

    /** Notifications are on for this app (and, on Android 13+, the permission has been granted). */
    fun allowed(): Boolean {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return granted && context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }

    fun set(enabled: Boolean, hour: Int = this.hour) {
        prefs.edit { putBoolean("enabled", enabled).putInt("hour", hour) }
        reschedule()
    }

    /** Alarms don't survive a reboot or force-stop, so this runs on every launch and every reminder. */
    fun reschedule() {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val pending = PendingIntent.getBroadcast(
            context, 0, Intent(context, ReminderReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        alarms.cancel(pending)
        if (!enabled) return
        val at = nextReminder(LocalDateTime.now(), hour).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        alarms.setWindow(AlarmManager.RTC, at, WindowMs, pending)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val reminders = Reminders(app)
        reminders.reschedule() // tomorrow's
        if (!reminders.enabled || !reminders.allowed()) return
        val done = goAsync() // reading the repertoire takes a moment: keep it off the main thread
        Thread {
            try {
                notifyIfDue(app)
            } finally {
                done.finish()
            }
        }.start()
    }

    private fun notifyIfDue(context: Context) {
        val today = LocalDate.now().toEpochDay()
        val prefs = context.getSharedPreferences("trainer", Context.MODE_PRIVATE)
        val cards = parseCards(prefs.getString("cards", "").orEmpty())
        if (cards.isEmpty()) return
        val rep = parseRepertoire(context.assets.open("repertoire.json").bufferedReader().use { it.readText() })
        val due = Memory(cards).dueIds(rep, today).size // the same count the home screen shows
        val text = reminderText(due, prefs.getLong("lastDay", Long.MIN_VALUE) == today) ?: return

        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(Channel, "Review reminders", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = Notification.Builder(context, Channel)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Time to review")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ) manager.notify(1, notification)
    }

    private companion object {
        const val Channel = "review"
    }
}
