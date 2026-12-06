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

/**
 * Openings with positions due, most first, as (opening, due). Each opening on its own: one practiced
 * today stays quiet, the others can still be due. `progress` gives an opening's cards and last practice day.
 */
fun pendingReviews(
    openings: List<Opening>,
    progress: (Opening) -> Pair<Map<String, Card>, Long>,
    tree: (Opening) -> Repertoire,
    today: Long,
): List<Pair<Opening, Int>> = openings.mapNotNull { opening ->
    val (cards, lastDay) = progress(opening)
    if (cards.isEmpty() || lastDay == today) return@mapNotNull null
    val due = Memory(cards).dueIds(tree(opening), today).size // the same count the home screen shows
    if (due > 0) opening to due else null
}.sortedByDescending { it.second }

/** What the reminder says about `pending`, each opening's short name and positions due, or null to stay quiet. */
fun reminderText(pending: List<Pair<String, Int>>): String? {
    val due = pending.filter { it.second > 0 }
    if (due.isEmpty()) return null
    val counts = due.map { (name, n) -> "$n $name position${if (n == 1) "" else "s"}" }
    val list = if (counts.size == 1) counts[0] else counts.dropLast(1).joinToString(", ") + " and " + counts.last()
    return when {
        due.sumOf { it.second } == 1 -> "$list is ready for review. It only takes a minute."
        due.size == 1 -> "$list are ready for review. A few minutes keeps the ${due[0].first} fresh."
        else -> "$list are ready for review. A few minutes keeps them fresh."
    }
}

/**
 * The opt-in daily review reminder: a one-shot alarm with a 15-minute window, re-armed each time it
 * fires. Windowed alarms need no exact-alarm permission; inexact *repeating* ones can slip by hours.
 *
 * ponytail: no RECEIVE_BOOT_COMPLETED (no new permissions), so after a reboot or force-stop the
 * reminder resumes the next time the app is opened. Add a boot receiver if that gap matters.
 */
class Reminders(private val context: Context, private val openingId: String) {
    private val prefs = context.getSharedPreferences("reminder", Context.MODE_PRIVATE)
    // London keeps the original keys and the original alarm request code on upgrade.
    private fun key(name: String) = if (openingId == LondonId) name else "$openingId-$name"
    val requestCode get() = if (openingId == LondonId) 0 else openingId.hashCode()

    val enabled get() = prefs.getBoolean(key("enabled"), false)
    val hour get() = prefs.getInt(key("hour"), DefaultReminderHour).takeIf { it in ReminderHours } ?: DefaultReminderHour

    /** Notifications are on for this app (and, on Android 13+, the permission has been granted). */
    fun allowed(): Boolean {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return granted && context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }

    fun set(enabled: Boolean, hour: Int = this.hour) {
        prefs.edit { putBoolean(key("enabled"), enabled).putInt(key("hour"), hour) }
        reschedule()
    }

    /** Alarms don't survive a reboot or force-stop, so this runs on every launch and every reminder. */
    fun reschedule(offered: Boolean = true) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val pending = PendingIntent.getBroadcast(
            context, requestCode, Intent(context, ReminderReceiver::class.java).putExtra(OpeningExtra, openingId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        alarms.cancel(pending)
        if (!offered || !enabled) return
        val at = nextReminder(LocalDateTime.now(), hour).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        alarms.setWindow(AlarmManager.RTC, at, WindowMs, pending)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val id = intent.getStringExtra(OpeningExtra) ?: LondonId
        val openings = Openings(app::readAsset)
        val opening = openings.offered(app.isDebuggable()).firstOrNull { it.id == id } ?: return
        val reminders = Reminders(app, opening.id)
        reminders.reschedule()
        if (!reminders.enabled || !reminders.allowed()) return
        val done = goAsync() // reading the repertoires takes a moment: keep it off the main thread
        Thread {
            try {
                notifyIfDue(app, openings, opening, reminders.requestCode)
            } finally {
                done.finish()
            }
        }.start()
    }

    private fun notifyIfDue(context: Context, openings: Openings, opening: Opening, requestCode: Int) {
        val today = LocalDate.now().toEpochDay()
        val store = ProgressStore({ context.getSharedPreferences(it, Context.MODE_PRIVATE) }, context::readAsset)
        val pending = pendingReviews(listOf(opening), store::peek, openings::tree, today)
        val text = reminderText(pending.map { (opening, due) -> opening.short to due }) ?: return

        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(Channel, "Review reminders", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, requestCode,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(OpeningExtra, opening.id),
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
        ) manager.notify(opening.id, 1, notification)
    }

    private companion object {
        const val Channel = "review"
    }
}
