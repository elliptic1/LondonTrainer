package app.londontrainer

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings as SystemSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import com.tbse.london.Opening

private fun hourLabel(hour: Int) = LocalTime.of(hour, 0).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

/** Off until the player turns it on; on Android 13+ that's also when notification permission is asked for. */
@Composable
fun ReminderSettings(opening: Opening) {
    val context = LocalContext.current
    val reminders = remember(opening) { Reminders(context.applicationContext, opening.id) }
    var on by remember(reminders) { mutableStateOf(reminders.enabled && reminders.allowed()) }
    var hour by remember(reminders) { mutableIntStateOf(reminders.hour) }
    var blocked by remember(reminders) { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        on = granted && reminders.allowed()
        blocked = !on
        reminders.set(on, hour)
    }

    Toggle("Daily review reminder", "Get a reminder at ${hourLabel(hour)} if ${opening.short} positions are due and you haven't practiced this opening that day.", on) { want ->
        when {
            !want -> { on = false; blocked = false; reminders.set(false, hour) }
            reminders.allowed() -> { on = true; blocked = false; reminders.set(true, hour) }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> blocked = true
        }
    }
    if (on) {
        FlowRow(Modifier.padding(top = 4.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ReminderHours.forEach { h ->
                val chosen = h == hour
                Text(
                    hourLabel(h),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (chosen) Palette.Text else Palette.Muted,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp))
                        .background(if (chosen) Palette.Green else Palette.Raised)
                        .clickable(role = Role.RadioButton) { hour = h; reminders.set(true, h) }
                        .semantics { selected = chosen }
                        .padding(12.dp, 9.dp),
                )
            }
        }
    }
    if (blocked) {
        Text(
            "Notifications are off for London Trainer. Turn them on in system settings to get reminders.",
            color = Palette.Yellow, fontSize = 13.sp, lineHeight = 18.sp,
        )
        Text(
            "Open notification settings",
            color = Palette.Green,
            fontSize = 15.sp,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button) {
                    runCatching {
                        context.startActivity(
                            Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                    }
                }
                .padding(vertical = 12.dp),
        )
    }
}
