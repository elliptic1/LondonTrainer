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
    onProgress: () -> Unit,
    onExplore: () -> Unit,
    xp: Long,
    onQuests: () -> Unit,
    hard: Boolean,
    onHard: (Boolean) -> Unit,
    onBlitz: () -> Unit,
    onBranches: () -> Unit,
) {
    val opening = course.opening
    val rep = course.rep
    val memory = course.memory
    val ready = remember(course, memory.cards) { memory.readiness(rep) }
    val moves = remember(course, memory.cards) { memory.movesKnownFromStart(rep) }
    Page {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("London Trainer", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).semantics { heading() })
            IconTap(R.drawable.ic_settings, "Settings", onClick = onSettings)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(8.dp))
            OpeningPicker(opening, offered, onPick)
            Spacer(Modifier.height(8.dp))
            Readiness(rep.overall(ready).toFloat(), moves, memory.lines, memory.cleanLines, opening)
            Spacer(Modifier.height(8.dp))
            LevelCard(xp, memory.progress.streakOn(today), (0..2).count { memory.progress.questDone(today, it) }, onQuests)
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
            SectionTitle("EXTREME TRAINING")
            LinkRow("Blitz Survival", "${BlitzMs / 1000} seconds a move, and one slip ends the run" + if (memory.blitzBest > 0) " · Best ${memory.blitzBest}" else "", onBlitz)
            if (rep.branches.isNotEmpty()) LinkRow("Branch Drill", "Straight to the moments ${opening.opponent.label}'s reply changes your plan", onBranches)
            HardToggle(hard, onHard)
            if (rep.groups.isNotEmpty()) SectionTitle("PRACTICE BY VARIATION")
            rep.groups.forEach { g -> GroupRow(g, memory.groupReadiness(rep, g.prefix, ready).toFloat()) { onLine(g) } }
            SectionTitle("LEARN")
            LinkRow("Your progress", "What's sticking, what's coming up, and your weak spots", onProgress)
            LinkRow("Explore lines", "Browse every line with explanations, then practice one", onExplore)
            LinkRow("How the ${opening.short} works", "The setup, ${opening.opponent.label}'s tests, and what to do next", onGuide)
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun Readiness(share: Float, moves: Double, lines: Int, clean: Int, opening: Opening) {
    val swept by animateFloatAsState(share, tween(600))
    val percent = (share * 100).roundToInt()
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
            Text("$percent%", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text("${opening.short} readiness", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(
                if (moves < 1) "Your chance of knowing every move in a typical line."
                else "$percent% of typical lines known from start to finish.",
                color = Palette.Muted,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
            if (lines > 0) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "$clean/$lines clean lines",
                    color = Palette.Green,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/** Level, streak and the day's quests at a glance. Opens the full list. */
@Composable
private fun LevelCard(xp: Long, streak: Int, quests: Int, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.Panel)
            .clickable(role = Role.Button, onClickLabel = "Quests and achievements", onClick = onClick).padding(14.dp, 11.dp),
    ) {
        LevelBar(xp)
        Text(
            listOfNotNull("$streak-day streak".takeIf { streak > 0 }, "Daily quests $quests/3").joinToString(" · "),
            color = Palette.Green,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun LevelBar(xp: Long) {
    val level = levelAt(xp)
    val into = xp - xpForLevel(level)
    val size = xpForLevel(level + 1) - xpForLevel(level)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Level $level · ${rankName(level)}", fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text("$into / $size XP to level ${level + 1}", color = Palette.Muted, fontSize = 13.sp)
    }
    ThinBar(into.toFloat() / size, Modifier.fillMaxWidth().padding(vertical = 6.dp), Palette.Yellow)
}

@Composable
private fun GroupRow(group: Group, share: Float, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 9.dp, horizontal = 2.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(group.name, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(group.blurb, color = Palette.Muted, fontSize = 13.sp)
            }
            Text("${(share * 100).roundToInt()}%", color = Palette.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        ThinBar(share, Modifier.fillMaxWidth())
    }
}
