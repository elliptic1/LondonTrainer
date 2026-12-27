package app.londontrainer

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tbse.london.Opening
import com.tbse.london.Side

/**
 * Which opening to study: the current one, and a menu of the others grouped by the side you play.
 * `detail` replaces the line under the name (Home shows readiness there).
 */
@Composable
fun OpeningPicker(current: Opening, choices: List<Opening>, onPick: (Opening) -> Unit, modifier: Modifier = Modifier, detail: String? = null) {
    var open by remember { mutableStateOf(false) }
    Box(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(10.dp)).background(Palette.Panel)
                .clickable(enabled = choices.size > 1, onClickLabel = "Change opening", role = Role.DropdownList) { open = true }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SideBadge(current)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(current.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(detail ?: "You play ${current.side.label}", color = Palette.Muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (choices.size > 1) Image(painterResource(R.drawable.ic_expand), null, Modifier.size(24.dp))
        }
        DropdownMenu(open, onDismissRequest = { open = false }, containerColor = Palette.Raised) {
            Side.entries.forEach { side ->
                val group = choices.filter { it.side == side }
                if (group.isEmpty()) return@forEach
                Text(
                    "YOU PLAY ${side.label.uppercase()}",
                    color = Palette.Muted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp).semantics { heading() },
                )
                group.forEach { o ->
                    DropdownMenuItem(
                        text = {
                            Column(Modifier.padding(vertical = 6.dp)) {
                                Text(o.name, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    if (o.complete) o.summary else "Preview, still being written. ${o.summary}",
                                    color = Palette.Muted,
                                    fontSize = 13.sp,
                                    lineHeight = 17.sp,
                                )
                            }
                        },
                        onClick = {
                            open = false
                            onPick(o)
                        },
                        leadingIcon = { SideBadge(o) },
                        trailingIcon = if (o == current) ({ Image(painterResource(R.drawable.ic_check), null, Modifier.size(22.dp)) }) else null,
                        modifier = Modifier.semantics { selected = o == current },
                    )
                }
            }
        }
    }
}

/** The king of the side you play, on the opening's color. */
@Composable
fun SideBadge(opening: Opening, size: Int = 36) {
    Box(
        Modifier.size(size.dp).background(Color(opening.accent), CircleShape).padding((size / 9).dp),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(if (opening.side == Side.White) R.drawable.piece_wk else R.drawable.piece_bk), null, Modifier.fillMaxSize())
    }
}
