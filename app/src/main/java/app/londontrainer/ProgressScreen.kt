package app.londontrainer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt
import com.tbse.london.Course
import com.tbse.london.Drill
import com.tbse.london.Stats
import com.tbse.london.moveText
import com.tbse.london.stats
import com.tbse.london.weakSpots

/** A row on the home screen that opens another page. */
@Composable
fun LinkRow(title: String, detail: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(10.dp)).background(Palette.Panel)
            .clickable(role = Role.Button, onClick = onClick).padding(14.dp),
    ) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(detail, color = Palette.Muted, fontSize = 13.sp)
    }
}

@Composable
fun ProgressScreen(course: Course, today: Long, picker: @Composable () -> Unit, onDrill: (List<Int>) -> Unit, onBack: () -> Unit) {
    val rep = course.rep
    val memory = course.memory
    val stats = remember(rep, memory.cards, today) { stats(rep, memory.cards, today) }
    val weak = remember(rep, memory.cards) { weakSpots(rep, memory.cards) }
    Page {
        ScreenHeader("Your progress", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(10.dp))
            picker()
            Spacer(Modifier.height(12.dp))
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tile("${stats.seen}", "positions met", Modifier.weight(1f))
                Tile("${stats.growing + stats.mastered}", "played from memory", Modifier.weight(1f))
                Tile("${stats.mastered}", "long-term", Modifier.weight(1f))
            }
            if (memory.lines > 0) {
                Spacer(Modifier.height(8.dp))
                val share = memory.cleanLines.toFloat() / memory.lines
                Text(
                    "${memory.cleanLines} of ${memory.lines} lines played without a hint or mistake (${(share * 100).roundToInt()}%).",
                    color = Palette.Muted, fontSize = 13.sp, lineHeight = 18.sp,
                )
            }

            SectionTitle("HOW WELL YOU KNOW THEM")
            if (stats.seen == 0) Muted("Play your first line to start building a picture.")
            else {
                Stages(stats)
                Spacer(Modifier.height(8.dp))
                Legend(Palette.Blue, "To prove", "Shown once; next, find it on your own.", stats.toProve)
                Legend(Palette.Yellow, "Growing", "Played from memory; reviews are spreading out.", stats.growing)
                Legend(Palette.Green, "Long-term", "Next review two weeks or more away.", stats.mastered)
            }

            SectionTitle("REVIEWS COMING UP")
            Forecast(stats.week, today)

            SectionTitle("WEAK SPOTS")
            if (weak.isEmpty()) Muted("Nothing here. Positions you get wrong show up here until they stick.")
            else {
                Muted("Positions you've missed that haven't stuck yet. Practicing early won't push them back in your schedule.")
                Spacer(Modifier.height(10.dp))
                PrimaryButton("Drill my weak spots (${weak.size})", Modifier.fillMaxWidth()) { onDrill(weak) }
                Spacer(Modifier.height(8.dp))
                weak.forEach { id ->
                    val lapses = memory.cards[rep.keys[id]]?.lapses ?: 0
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button, onClickLabel = "Practice this position") { onDrill(listOf(id)) }
                            .padding(vertical = 10.dp, horizontal = 2.dp)
                            .semantics(mergeDescendants = true) {},
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(rep.path(id).let { if (it.isEmpty()) "Starting position" else moveText(it, 4) }, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Text("missed $lapses×", color = Palette.Muted, fontSize = 13.sp)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun Muted(text: String) = Text(text, color = Palette.Muted, fontSize = 14.sp, lineHeight = 19.sp)

@Composable
private fun Tile(value: String, label: String, modifier: Modifier) {
    Column(
        modifier.fillMaxHeight().background(Palette.Panel, RoundedCornerShape(10.dp)).padding(10.dp, 12.dp).semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Palette.Muted, fontSize = 12.sp, textAlign = TextAlign.Center, lineHeight = 15.sp)
    }
}

@Composable
private fun Stages(stats: Stats) {
    Row(
        Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)).background(Palette.Raised)
            .clearAndSetSemantics {},
    ) {
        listOf(stats.toProve to Palette.Blue, stats.growing to Palette.Yellow, stats.mastered to Palette.Green)
            .filter { it.first > 0 }
            .forEach { (n, color) -> Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(color)) }
    }
}

@Composable
private fun Legend(color: Color, name: String, detail: String, count: Int) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).background(color, RoundedCornerShape(3.dp)))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(detail, color = Palette.Muted, fontSize = 13.sp, lineHeight = 17.sp)
        }
        Text("$count", fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Forecast(week: IntArray, today: Long) {
    val most = (week.maxOrNull() ?: 0).coerceAtLeast(1)
    Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        week.forEachIndexed { i, n ->
            val day = if (i == 0) "Today" else LocalDate.ofEpochDay(today + i).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
            Column(
                Modifier.weight(1f).fillMaxHeight().clearAndSetSemantics { contentDescription = "$day: $n review${if (n == 1) "" else "s"}" },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Text(if (n > 0) "$n" else "", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier.fillMaxWidth().fillMaxHeight(0.95f * n / most + 0.03f)
                            .background(if (n == 0) Palette.Raised else if (i == 0) Palette.Green else Palette.Blue, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(day, color = Palette.Muted, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}
