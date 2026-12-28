package app.londontrainer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private const val BannerMs = 4500L

@Composable
fun QuestsScreen(course: Course, xp: Long, today: Long, picker: @Composable () -> Unit, onBack: () -> Unit) {
    val progress = course.memory.progress
    val tally = progress.tallyOn(today)
    val counts = remember(progress, course) { Milestones.associateWith { it.count(progress, course.rep) ?: 0 } }
    Page {
        ScreenHeader("Quests & achievements", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(8.dp))
            picker()
            Spacer(Modifier.height(8.dp))
            LevelBar(xp)
            SectionTitle("DAILY QUESTS")
            dailyQuests(today).forEachIndexed { slot, q ->
                GoalRow(q.title, q.done(tally), q.goal, DailyXp, progress.questDone(today, slot))
            }
            SectionTitle("MILESTONES")
            MilestoneLadders.forEach { tiers ->
                // The first tier still to reach, or the last one once they're all done.
                val next = tiers.firstOrNull { it.id !in progress.badges } ?: tiers.last()
                GoalRow(next.title, counts.getValue(next), next.goal, next.reward, next.id in progress.badges)
            }
            if (course.opening.id == LondonId) {
                val (got, locked) = Achievement.entries.partition { it.badge in progress.badges }
                SectionTitle("ACHIEVEMENTS ${got.size}/${Achievement.entries.size}")
                (got + locked).forEach { AchievementRow(it, it in got) }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun GoalRow(title: String, count: Int, goal: Int, xp: Int, done: Boolean) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics(mergeDescendants = true) {}) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(if (done) "+$xp XP earned" else "+$xp XP", color = Palette.Muted, fontSize = 13.sp)
            }
            Text(if (done) "Done" else "${minOf(count, goal)}/$goal", color = if (done) Palette.Green else Palette.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        ThinBar(if (done) 1f else count.toFloat() / goal, Modifier.fillMaxWidth())
    }
}

@Composable
private fun AchievementRow(achievement: Achievement, earned: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).background(Palette.Panel, RoundedCornerShape(10.dp)).padding(14.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(achievement.title, color = if (earned) Palette.Text else Palette.Muted, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(achievement.description, color = Palette.Muted, fontSize = 13.sp)
        }
        Text(if (earned) "Earned" else "Locked", color = if (earned) Palette.Green else Palette.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

/** Good news, over whatever screen is showing. Touches pass through it, and it leaves by itself. */
@Composable
fun RewardBanner(banner: Banner, onDone: () -> Unit) {
    val shown = remember(banner) { Animatable(0f) }
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(banner) {
        shown.animateTo(1f, tween(180))
        delay(accessibility?.calculateRecommendedTimeoutMillis(BannerMs, containsText = true) ?: BannerMs)
        shown.animateTo(0f, tween(180))
        onDone()
    }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 420.dp).fillMaxWidth()
                .graphicsLayer { alpha = shown.value; translationY = (shown.value - 1) * 24.dp.toPx() }
                .background(Palette.GreenLip, RoundedCornerShape(12.dp)).padding(16.dp, 12.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        ) {
            Text(banner.title, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (banner.text.isNotEmpty()) Text(banner.text, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}
