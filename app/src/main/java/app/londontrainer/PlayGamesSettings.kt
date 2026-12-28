package app.londontrainer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Optional: nothing else in the app waits for it. */
@Composable
fun PlayGamesSettings(games: Games, onSignIn: (Boolean) -> Unit) {
    val sync = games.sync
    val player = sync.player
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var adopting by remember { mutableStateOf<Player?>(null) }
    val viewer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}

    fun run(action: suspend () -> String?) {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            try { problem = action() } finally { busy = false }
        }
    }

    if (player == null) {
        Note("Save your progress to your Google Play Games profile, share it between your phones, and earn achievements and leaderboard places.")
        Action("Sign in to Play Games") {
            run { if (games.signIn().also(onSignIn)) null else "Couldn't sign in. Check your connection, then try again." }
        }
    } else {
        Text(player.name, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        when (sync.status) {
            SyncStatus.OtherPlayer -> {
                Note("This phone's progress belongs to a different Play Games profile, so it isn't being saved to this one.", Palette.Yellow)
                Action("Add this phone's progress to this profile") { adopting = player }
            }
            SyncStatus.Failed -> Note("Couldn't save, will try again.", Palette.Yellow)
            SyncStatus.Newer -> Note("Your save is from a newer version. Update the app to sync.", Palette.Yellow)
            SyncStatus.Unreadable -> Note("Your Play Games save can't be read, so it's been left alone. Progress is still saved on this phone.", Palette.Yellow)
            SyncStatus.Saved -> Note("Progress saved")
            SyncStatus.Saving, SyncStatus.SignedOut -> Note("Saving…")
        }
        Action("View achievements") {
            run {
                val shown = games.achievements()?.let { runCatching { viewer.launch(it) }.isSuccess } == true
                if (shown) null else "Couldn't open achievements. Try again later."
            }
        }
        if (games.hasLeaderboards) Action("View leaderboards") {
            run {
                val shown = games.leaderboards()?.let { runCatching { viewer.launch(it) }.isSuccess } == true
                if (shown) null else "Couldn't open leaderboards. Try again later."
            }
        }
    }
    problem?.let { Note(it, Palette.Yellow) }

    adopting?.let { to ->
        AlertDialog(
            onDismissRequest = { adopting = null },
            title = { Text("Add progress to ${to.name}?") },
            text = { Text("This phone's progress in every opening is combined with what ${to.name} has already saved, and this phone keeps saving there from now on. It can't be undone.") },
            confirmButton = { TextButton(onClick = { sync.adopt(to); adopting = null }) { Text("Add progress", color = Palette.Green) } },
            dismissButton = { TextButton(onClick = { adopting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Note(text: String, color: Color = Palette.Muted) {
    Text(text, color = color, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun Action(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = Palette.Green,
        fontSize = 16.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 12.dp),
    )
}
