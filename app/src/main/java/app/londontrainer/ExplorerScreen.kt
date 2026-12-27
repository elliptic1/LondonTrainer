package app.londontrainer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.tbse.london.Arrow
import com.tbse.london.Card
import com.tbse.london.Course
import com.tbse.london.MasteredBox
import com.tbse.london.Position
import com.tbse.london.Repertoire
import com.tbse.london.Tone
import com.tbse.london.branches
import com.tbse.london.exploreOrigin
import com.tbse.london.explorePlies
import com.tbse.london.moveText
import com.tbse.london.percentLabel
import com.tbse.london.playerMoveLabel
import com.tbse.london.replyLabel

/**
 * Browse the repertoire without being tested: your move and why, then the opponent's replies by how often
 * they're played. Practice from any point, with the opponent's moves so far fixed.
 */
@Composable
fun ExplorerScreen(
    course: Course,
    today: Long,
    colors: BoardColors,
    picker: @Composable () -> Unit,
    onPractice: (List<String>) -> Unit,
    onBack: () -> Unit,
) {
    val opening = course.opening
    val rep = course.rep
    val memory = course.memory
    val origin = remember(rep) { exploreOrigin(rep) }
    var prefix by remember(rep) { mutableStateOf(origin) }
    val id = remember(rep, prefix) { rep.entry(prefix) }
    val atNode = id != Repertoire.Before
    val plies = remember(rep, prefix) { explorePlies(rep, prefix) }
    val ready = remember(rep, memory.cards) { memory.readiness(rep) }
    val scroll = rememberScrollState()
    val them = opening.opponent.label.uppercase()
    LaunchedEffect(prefix) { scroll.scrollTo(0) }
    BackHandler(prefix.size > origin.size) { prefix = prefix.dropLast(1) }

    Page {
        ScreenHeader("Explore lines", onBack)
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(10.dp))
            picker()
            Spacer(Modifier.height(10.dp))
            Text(
                if (plies.isEmpty()) "Starting position" else moveText(plies),
                color = Palette.Muted, fontSize = 14.sp, lineHeight = 19.sp,
            )
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Board(
                    position = rep.positionAt(id),
                    selected = -1,
                    targets = emptyList(),
                    lastMove = plies.lastOrNull()?.uci,
                    hintFrom = -1,
                    hintTo = -1,
                    mark = null,
                    arrows = if (atNode) rep.nodes[id].uci.let { listOf(Arrow(Position.sq(it, 0), Position.sq(it, 2), Tone.Teach)) } else emptyList(),
                    colors = colors,
                    modifier = Modifier.widthIn(max = 340.dp).aspectRatio(1f).clip(RoundedCornerShape(6.dp)),
                    flipped = opening.side.boardFlipped,
                )
            }
            Spacer(Modifier.height(10.dp))
            if (atNode) {
                val node = rep.nodes[id]
                Column(Modifier.fillMaxWidth().background(Palette.Panel, RoundedCornerShape(10.dp)).padding(12.dp).semantics(mergeDescendants = true) {}) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("You play ${playerMoveLabel(plies, node.san)}", fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(status(memory.cards[rep.keys[id]], today), color = Palette.Green, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(node.why, color = Palette.Muted, fontSize = 14.sp, lineHeight = 19.sp)
                }
            }
            val options = remember(rep, id) { branches(rep.repliesAt(id)) }
            SectionTitle(if (options.isEmpty()) "END OF THE LINE" else if (atNode) "$them'S REPLIES" else "$them'S FIRST MOVES")
            if (options.isEmpty()) Text("The trainer's line stops here. Practice it to play the whole line from the start.", color = Palette.Muted, fontSize = 14.sp, lineHeight = 19.sp)
            options.forEach { b ->
                val label = replyLabel(plies, atNode, b.reply)
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button, onClickLabel = "Explore ${b.reply.san}") { prefix = prefix + b.reply.uci }
                        .padding(vertical = 9.dp, horizontal = 2.dp)
                        .semantics(mergeDescendants = true) {},
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.widthIn(min = 72.dp).padding(end = 8.dp))
                        Text("${percentLabel(b.share)} of training replies", color = Palette.Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text("${(ready[b.reply.next] * 100).roundToInt()}% known", color = Palette.Muted, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                    ThinBar(ready[b.reply.next].toFloat(), Modifier.fillMaxWidth())
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        Row(
            Modifier.fillMaxWidth().background(Palette.Panel).padding(12.dp, 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (prefix.size > origin.size) SecondaryButton("Back a move", Modifier.weight(1f)) { prefix = prefix.dropLast(1) }
            PrimaryButton(if (prefix.size > origin.size) "Practice this line" else "Practice", Modifier.weight(1f)) { onPractice(prefix) }
        }
    }
}

private fun status(card: Card?, today: Long) = when {
    card == null -> "Not met yet"
    card.box == 0 -> "To prove"
    card.due <= today -> "Due"
    card.box >= MasteredBox -> "Long-term"
    else -> "Learned"
}
