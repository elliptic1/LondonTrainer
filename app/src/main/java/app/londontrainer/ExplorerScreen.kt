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

/**
 * Browse the repertoire without being tested: White's move and why, then Black's replies by how often
 * they're played. Practice from any point, with Black's moves so far fixed.
 */
@Composable
fun ExplorerScreen(rep: Repertoire, memory: Memory, today: Long, colors: BoardColors, onPractice: (List<String>) -> Unit, onBack: () -> Unit) {
    var prefix by remember { mutableStateOf(emptyList<String>()) }
    val id = remember(prefix) { rep.entry(prefix) }
    val node = rep.nodes[id]
    val plies = remember(prefix) { explorePlies(rep, prefix) }
    val ready = remember(memory.cards) { memory.readiness(rep) }
    val scroll = rememberScrollState()
    LaunchedEffect(prefix) { scroll.scrollTo(0) }
    BackHandler(prefix.isNotEmpty()) { prefix = prefix.dropLast(1) }

    Page {
        ScreenHeader("Explore lines", onBack)
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 16.dp)) {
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
                    arrows = listOf(Arrow(Position.sq(node.uci, 0), Position.sq(node.uci, 2), Palette.Blue)),
                    colors = colors,
                    modifier = Modifier.widthIn(max = 340.dp).aspectRatio(1f).clip(RoundedCornerShape(6.dp)),
                )
            }
            Spacer(Modifier.height(10.dp))
            Column(Modifier.fillMaxWidth().background(Palette.Panel, RoundedCornerShape(10.dp)).padding(12.dp).semantics(mergeDescendants = true) {}) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("You play ${plies.size / 2 + 1}.${node.san}", fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(status(memory.cards[rep.keys[id]], today), color = Palette.Green, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(2.dp))
                Text(node.why, color = Palette.Muted, fontSize = 14.sp, lineHeight = 19.sp)
            }
            val options = remember(id) { branches(node) }
            SectionTitle(if (options.isEmpty()) "END OF THE LINE" else "BLACK'S REPLIES")
            if (options.isEmpty()) Text("The trainer's line stops here. Practice it to play the whole line from the start.", color = Palette.Muted, fontSize = 14.sp, lineHeight = 19.sp)
            options.forEach { b ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button, onClickLabel = "Explore ${b.reply.san}") { prefix = prefix + b.reply.uci }
                        .padding(vertical = 9.dp, horizontal = 2.dp)
                        .semantics(mergeDescendants = true) {},
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("…${b.reply.san}", fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(72.dp))
                        Text("${percentLabel(b.share)} of games", color = Palette.Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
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
            if (prefix.isNotEmpty()) SecondaryButton("Back a move", Modifier.weight(1f)) { prefix = prefix.dropLast(1) }
            PrimaryButton(if (prefix.isEmpty()) "Practice" else "Practice this line", Modifier.weight(1f)) { onPractice(prefix) }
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
