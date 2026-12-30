package app.londontrainer

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.tbse.london.Course
import com.tbse.london.Group
import com.tbse.london.Opening
import com.tbse.london.percentLabel

@Composable
fun Page(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Palette.Felt).windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxSize(), content = content)
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        color = Palette.Muted,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp).semantics { heading() },
    )
}

@Composable
fun HomeScreen(
    course: Course,
    offered: List<Opening>,
    onPick: (Opening) -> Unit,
    today: Long,
    due: Int,
    onReview: () -> Unit,
    onLine: (Group?) -> Unit,
    onGuide: () -> Unit,
    onSettings: () -> Unit,
    onProgress: () -> Unit = {},
    onExplore: () -> Unit = {},
) {
    val opening = course.opening
    val rep = course.rep
    val memory = course.memory
    val ready = remember(course, memory.cards) { memory.readiness(rep) }
    val moves = remember(course, memory.cards) { memory.movesKnown(rep) }
    Page {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("London Trainer", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).semantics { heading() })
            IconTap(R.drawable.ic_settings, "Settings", onClick = onSettings)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(8.dp))
            OpeningPicker(opening, offered, onPick)
            Spacer(Modifier.height(8.dp))
            Readiness(rep.overall(ready), rep.overall(moves), rep.overall(rep.fullDepth), memory.streakOn(today), memory.lines, memory.cleanLines, opening)
            Spacer(Modifier.height(16.dp))
            when {
                due > 0 -> {
                    PrimaryButton("Review $due position${if (due == 1) "" else "s"}", Modifier.fillMaxWidth(), onReview)
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton("Play a line", Modifier.fillMaxWidth()) { onLine(null) }
                }
                memory.cards.isEmpty() -> PrimaryButton("Play your first line", Modifier.fillMaxWidth()) { onLine(null) }
                else -> PrimaryButton("Play a line", Modifier.fillMaxWidth()) { onLine(null) }
            }
            if (rep.groups.isNotEmpty()) SectionTitle("PRACTICE BY VARIATION")
            rep.groups.forEach { g -> GroupRow(g, memory.groupMovesShare(rep, g.prefix, moves)) { onLine(g) } }
            SectionTitle("LEARN")
            LinkRow("Your progress", "What's sticking, what's coming up, and your weak spots", onProgress)
            LinkRow("Explore lines", "Browse every line with explanations, then practice one", onExplore)
            LinkRow("How the ${opening.short} works", "The setup, ${opening.opponent.label}'s tests, and what to do next", onGuide)
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun Readiness(share: Double, moves: Double, depth: Double, streak: Int, lines: Int, clean: Int, opening: Opening) {
    val swept by animateFloatAsState(share.toFloat(), tween(600))
    val percent = percentLabel(share)
    Row(
        Modifier.fillMaxWidth().background(Palette.Panel, RoundedCornerShape(12.dp)).padding(14.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().padding(5.dp)) {
                val stroke = Stroke(8.dp.toPx(), cap = StrokeCap.Round)
                drawArc(Palette.Raised, -90f, 360f, false, style = stroke)
                if (swept > 0f) drawArc(Color(opening.accent), -90f, 360f * swept, false, style = stroke)
            }
            Text(percent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text("${opening.short} readiness", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(
                if (share == 0.0) "Your chance of knowing every move in a typical line."
                else "$percent of typical lines known from start to finish.",
                color = Palette.Muted,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
            // Readiness needs whole lines, so it barely moves at first. This grows with every move learned.
            if (moves > 0) {
                Spacer(Modifier.height(8.dp))
                ThinBar((moves / depth).toFloat(), Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
                Text("On average, you know the first ${"%.1f".format(moves)} of ${depth.roundToInt()} moves.", fontSize = 13.sp, lineHeight = 18.sp)
            }
            if (streak > 0 || lines > 0) {
                Spacer(Modifier.height(4.dp))
                Text(
                    listOfNotNull(
                        if (streak > 0) "$streak-day streak" else null,
                        if (lines > 0) "$clean/$lines clean lines" else null,
                    ).joinToString(" · "),
                    color = Palette.Green,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun GroupRow(group: Group, share: Double, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 9.dp, horizontal = 2.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(group.name, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(group.blurb, color = Palette.Muted, fontSize = 13.sp)
            }
            Text("${percentLabel(share)} of moves", color = Palette.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        ThinBar(share.toFloat(), Modifier.fillMaxWidth())
    }
}
