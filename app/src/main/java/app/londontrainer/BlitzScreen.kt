package app.londontrainer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

private val ClockHeight = 60.dp

/** `xp` is what the run earned. `onStart` starts it, the first time or again. */
@Composable
fun BlitzScreen(blitz: Blitz, colors: BoardColors, xp: () -> Long, onStart: () -> Unit, onBack: () -> Unit) {
    LaunchedEffect(blitz, blitz.phase) {
        when (blitz.phase) {
            BlitzPhase.Black -> blitz.blackTurn()
            BlitzPhase.Yours -> while (true) {
                withFrameMillis {}
                blitz.tick()
            }
            else -> {}
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(blitz, lifecycle) {
        // Not ON_STOP: a busy phone can deliver that many seconds late, with the clock still running.
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) blitz.pause() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            blitz.leave() // however the screen went away
        }
    }
    TrainingLayout(
        opening = blitz.opening,
        header = {
            Row(Modifier.fillMaxWidth().height(HeaderHeight).background(Palette.Panel).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconTap(R.drawable.ic_back, "Back to home", onClick = onBack)
                Text("${blitz.opening.short} · Blitz Survival", fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = ClockHeight).background(Palette.Panel).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Clock(blitz, Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Text("Streak ${blitz.streak}", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("Best ${blitz.best}", color = Palette.Muted, fontSize = 13.sp)
                }
            }
        },
        extraHeight = ClockHeight,
        thinking = blitz.phase == BlitzPhase.Black,
        moving = blitz.moving,
        board = { modifier ->
            // No thinking time while the clock is stopped.
            if (blitz.phase == BlitzPhase.Paused) Box(modifier.background(Palette.Panel), contentAlignment = Alignment.Center) {
                Text("Paused", color = Palette.Muted, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            else PlayBoard(
                key = blitz to blitz.phase,
                position = blitz.position,
                lastMove = blitz.last,
                moving = blitz.moving,
                opening = blitz.opening,
                colors = colors,
                modifier = modifier,
                mark = blitz.mark,
                arrows = blitz.arrows,
                onMove = blitz::tryMove,
            )
        },
        feedback = { blitz.coach(xp()) },
        controls = {
            when (blitz.phase) {
                BlitzPhase.Ready -> PrimaryButton("Start", Modifier.weight(1f), onStart)
                BlitzPhase.Paused -> PrimaryButton("Resume", Modifier.weight(1f), blitz::resume)
                BlitzPhase.Over -> {
                    SecondaryButton("Home", Modifier.weight(1f), onBack)
                    PrimaryButton("Play again", Modifier.weight(2f), onStart)
                }
                else -> Text("One wrong move ends the run", color = Palette.Muted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        },
    )
}

private fun urgency(ms: Long): Color = when {
    ms < 2000 -> Palette.Bad
    ms < 4000 -> Palette.Yellow
    else -> Palette.Green
}

/** The only thing that follows the clock. The text changes once a second, and the bar is redrawn without recomposing. */
@Composable
private fun Clock(blitz: Blitz, modifier: Modifier) {
    val seconds by remember(blitz) { derivedStateOf { ((blitz.remainingMs + 999) / 1000).toInt() } }
    val color by remember(blitz) { derivedStateOf { urgency(blitz.remainingMs) } }
    Row(
        // Read when a screen reader asks for it, never announced by itself.
        modifier.clearAndSetSemantics { contentDescription = "$seconds second${if (seconds == 1) "" else "s"} left for this move" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$seconds", color = color, fontSize = 36.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 36.dp))
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier.weight(1f).height(10.dp).background(Palette.Raised, RoundedCornerShape(5.dp)).drawBehind {
                val left = blitz.remainingMs
                drawRoundRect(urgency(left), size = Size(size.width * left / blitz.limitMs, size.height), cornerRadius = CornerRadius(size.height / 2))
            },
        )
    }
}
