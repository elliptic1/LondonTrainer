package app.londontrainer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tbse.london.Course
import com.tbse.london.Position
import com.tbse.london.Side
import com.tbse.london.moveText

/** The opening's setup on a board, the opponent's usual tests and what to do once the setup is in: all from its manifest. */
@Composable
fun GuideScreen(course: Course, colors: BoardColors, onBack: () -> Unit) {
    val opening = course.opening
    val plan = opening.plan
    var step by remember(opening) { mutableIntStateOf(plan.size) }
    val move = plan.getOrNull(step - 1)
    val position = remember(opening, step) {
        val line = opening.guide.line
        val playerPly = (step - 1) * 2 + if (opening.side == Side.White) 0 else 1
        val moves = if (line.isEmpty()) plan.take(step).map { it.uci } else line.take(playerPly + 1)
        moves.fold(Position.start()) { p, uci -> p.play(uci) }
    }
    Page {
        ScreenHeader("How the ${opening.short} works", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            SectionTitle("THE SETUP")
            Text(opening.guide.setup, fontSize = 15.sp, lineHeight = 21.sp)
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Board(
                    position = position,
                    selected = -1,
                    targets = emptyList(),
                    lastMove = move?.uci,
                    hintFrom = -1,
                    hintTo = -1,
                    mark = null,
                    arrows = emptyList(),
                    colors = colors,
                    interactive = false,
                    modifier = Modifier.widthIn(max = 340.dp).aspectRatio(1f).clip(RoundedCornerShape(6.dp)),
                    flipped = opening.side.boardFlipped,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                plan.forEachIndexed { i, m ->
                    Text(
                        m.label,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp))
                            .background(if (i == step - 1) Palette.Green else if (i < step) Palette.GreenLip else Palette.Raised)
                            .clickable(role = Role.Button) { step = i + 1 }
                            .semantics { selected = i == step - 1 }
                            .padding(12.dp, 9.dp),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            // firstOrNull: a regenerated repertoire missing one plan explanation must not crash the guide.
            move?.let { m ->
                val why = m.why ?: course.rep.nodes.firstOrNull { it.uci == m.uci && it.tag == "plan" }?.why
                why?.let { m.label to it }
            }?.let { (label, why) ->
                Text(
                    "$label: $why",
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    modifier = Modifier.heightIn(min = 64.dp),
                )
            }
            if (opening.guide.tests.isNotEmpty()) SectionTitle("${opening.opponent.label.uppercase()}'S USUAL TESTS")
            opening.guide.tests.forEach { t ->
                Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).background(Palette.Panel, RoundedCornerShape(10.dp)).padding(12.dp)) {
                    Row {
                        Text(t.move, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(t.answer, color = Palette.Green, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(t.why, color = Palette.Muted, fontSize = 14.sp, lineHeight = 19.sp)
                }
            }
            if (opening.guide.traps.isNotEmpty()) SectionTitle("TRAPS")
            opening.guide.traps.forEach { trap ->
                Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                    Text(trap.title, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(moveText(trap.line), color = Palette.Text, fontSize = 14.sp, lineHeight = 19.sp)
                    Text(trap.why, color = Palette.Muted, fontSize = 14.sp, lineHeight = 19.sp)
                }
            }
            if (opening.guide.ideas.isNotEmpty()) SectionTitle("ONCE THE SETUP IS DONE")
            opening.guide.ideas.forEach { idea ->
                Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                    Text(idea.title, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(idea.text, color = Palette.Muted, fontSize = 14.sp, lineHeight = 19.sp)
                }
            }
        }
    }
}
