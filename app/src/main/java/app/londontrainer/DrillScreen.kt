package app.londontrainer

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val HeaderHeight = 48.dp
private val PlanHeight = 36.dp
private val BarHeight = 68.dp
private val CoachMinimum = 104.dp
private val StripHeight = 40.dp

/** `xp` is what the session has earned so far, shown once it's over. */
@Composable
fun DrillScreen(drill: Drill, colors: BoardColors, due: Int, xp: () -> Long, onBack: () -> Unit, onRestart: () -> Unit, onReview: () -> Unit, onNext: () -> Unit) {
    LaunchedEffect(drill, drill.phase) {
        when (drill.phase) {
            Phase.Black -> drill.blackTurn()
            Phase.Punish -> drill.playPunishment()
            else -> {}
        }
    }
    TrainingLayout(
        opening = drill.opening,
        header = { DrillHeader(drill, onBack) },
        extraHeight = if (drill.showsPlan) PlanHeight else 0.dp,
        below = { if (drill.showsPlan) PlanRow(drill.played, drill.opening.plan) },
        thinking = drill.phase == Phase.Black,
        moving = drill.moving,
        board = { modifier ->
            PlayBoard(
                key = drill to drill.phase,
                position = drill.shown,
                lastMove = drill.shownLast,
                moving = drill.moving,
                opening = drill.opening,
                colors = colors,
                modifier = modifier,
                mark = drill.mark.takeIf { drill.phase != Phase.Done || !drill.reviewable },
                arrows = drill.arrows,
                // drill.node only while it's your move: before the opponent's first move there's no node yet.
                hintFrom = if (drill.hints >= 1 && drill.moving) Position.sq(drill.node.uci, 0) else -1,
                hintTo = if (drill.hints >= 2 && drill.moving) Position.sq(drill.node.uci, 2) else -1,
                onMove = drill::tryMove,
            )
        },
        feedback = { summary(drill, due, xp()) },
        controls = { Controls(drill, due, onRestart, onReview, onNext, onBack) },
    )
}

/** A board with a header, a coach and a bar of controls, side by side when the screen is wide. Drills and Blitz share it. */
@Composable
internal fun TrainingLayout(
    opening: Opening,
    header: @Composable () -> Unit,
    /** Height of whatever the screen adds to the header or below the board. */
    extraHeight: Dp,
    below: @Composable () -> Unit = {},
    thinking: Boolean,
    moving: Boolean,
    board: @Composable (Modifier) -> Unit,
    feedback: @Composable () -> Feedback,
    controls: @Composable RowScope.() -> Unit,
) {
    // The opponent across the board, you below it, each with the king of the side they play.
    val strips = @Composable { opponent: Boolean ->
        val side = if (opponent) opening.opponent else opening.side
        val king = if (side == Side.White) R.drawable.piece_wk else R.drawable.piece_bk
        if (opponent) PlayerStrip(king, side.label, if (thinking) "Thinking…" else "", side == Side.Black)
        else PlayerStrip(king, "You", if (moving) "Your move" else "", side == Side.Black)
    }
    val coach = @Composable { modifier: Modifier ->
        Box(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) { Coach(feedback()) }
    }
    val bar = @Composable {
        Row(
            Modifier.fillMaxWidth().heightIn(min = BarHeight).background(Palette.Panel).padding(12.dp, 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = controls,
        )
    }

    // Panel behind the system bars so the header and controls run to the screen's edges.
    BoxWithConstraints(Modifier.fillMaxSize().background(Palette.Panel).windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (maxWidth > maxHeight) {
            val side = minOf(maxHeight, maxWidth * 0.6f)
            Row(Modifier.fillMaxSize().background(Palette.Felt)) {
                Box(Modifier.fillMaxHeight().width(side), contentAlignment = Alignment.Center) { board(Modifier.size(side)) }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    header()
                    below()
                    coach(Modifier.weight(1f))
                    bar()
                }
            }
        } else {
            val chrome = HeaderHeight + extraHeight + BarHeight + CoachMinimum
            val roomy = maxHeight - chrome - StripHeight * 2 >= maxWidth
            val side = minOf(maxWidth, maxHeight - chrome - if (roomy) StripHeight * 2 else 0.dp).coerceAtLeast(200.dp)
            Column(Modifier.fillMaxSize()) {
                header()
                Column(Modifier.weight(1f).fillMaxWidth().background(Palette.Felt)) {
                    if (roomy) strips(true)
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { board(Modifier.size(side)) }
                    if (roomy) strips(false)
                    below()
                    coach(Modifier.weight(1f))
                }
                bar()
            }
        }
    }
}

/** The board with moves made by tapping or dragging. `key` changes whenever a selected piece should be let go. */
@Composable
internal fun PlayBoard(
    key: Any,
    position: Position,
    lastMove: String?,
    moving: Boolean,
    opening: Opening,
    colors: BoardColors,
    modifier: Modifier,
    mark: Mark?,
    arrows: List<Arrow>,
    hintFrom: Int = -1,
    hintTo: Int = -1,
    /** True if the piece stays where it was put. */
    onMove: (String) -> Boolean,
) {
    var selected by remember { mutableIntStateOf(-1) }
    LaunchedEffect(key) { selected = -1 }
    val legal = remember(position) { position.legalMoves() }
    fun moveTo(square: Int) = legal.firstOrNull { selected >= 0 && Position.sq(it, 0) == selected && Position.sq(it, 2) == square }
    Board(
        position = position,
        selected = selected,
        targets = if (selected >= 0) legal.filter { Position.sq(it, 0) == selected }.map { Position.sq(it, 2) } else emptyList(),
        lastMove = lastMove,
        hintFrom = hintFrom,
        hintTo = hintTo,
        mark = mark,
        arrows = arrows,
        colors = colors,
        modifier = modifier,
        flipped = opening.side.boardFlipped,
        onTap = { square ->
            if (!moving) return@Board
            val move = moveTo(square)
            selected = -1
            if (move != null) onMove(move)
        },
        onPick = { square ->
            val movable = moving && position.board[square].let { it != '.' && it.isUpperCase() == (opening.side == Side.White) }
            if (movable) selected = square
            movable
        },
        onDrop = { square ->
            val move = moveTo(square)
            when {
                move != null -> { selected = -1; onMove(move) }
                square != selected -> { selected = -1; false } // dropped back on its own square: stays selected for tap-to-move
                else -> false
            }
        },
    )
}

private fun summary(drill: Drill, due: Int, xp: Long): Feedback {
    drill.stepFeedback()?.let { return it }
    if (drill.phase != Phase.Done) return drill.feedback
    val review = drill.session is Session.Review
    val done = when {
        drill.session is Session.Branch && drill.mistakes == 0 && !drill.assisted -> Feedback("All ${drill.cleared} answered from memory. Another round brings different ones.", Tone.Good, "Branches done")
        drill.session is Session.Branch -> Feedback("Some answers needed help or another try. Those positions will come back for more practice.", Tone.Warn, "Branches done")
        review && drill.mistakes == 0 && !drill.assisted -> Feedback("All ${drill.cleared} from memory. They'll come back when they start to fade.", Tone.Good, "Review done")
        review -> Feedback("Some answers needed help or another try. Those positions will come back for more practice.", Tone.Warn, "Review done")
        drill.learned > 0 -> Feedback("Seeing a move isn't knowing it. Review ${if (due == 1) "it" else "them"} from memory to lock ${if (due == 1) "it" else "them"} in.", Tone.Teach, "${drill.learned} new position${if (drill.learned == 1) "" else "s"}")
        drill.assisted -> Feedback("Some moves needed a hint or a different order. Review them to build confidence.", Tone.Warn, "Line finished")
        drill.mistakes == 0 -> Feedback("Every move from memory. ${drill.feedback.text}", Tone.Good, "Clean line")
        else -> Feedback("${drill.mistakes} mistake${if (drill.mistakes == 1) "" else "s"}. Those positions will come back.", Tone.Warn, "Line finished")
    }
    return done.copy(title = if (xp > 0) "${done.title} · +$xp XP" else done.title).withRecap(drill.recap)
}

@Composable
private fun RowScope.Controls(drill: Drill, due: Int, onRestart: () -> Unit, onReview: () -> Unit, onNext: () -> Unit, onBack: () -> Unit) {
    when (drill.phase) {
        Phase.Done -> {
            if (drill.reviewable) {
                IconTap(R.drawable.ic_back, "Previous move", enabled = drill.cursor > 0) { drill.stepBy(-1) }
                IconTap(R.drawable.ic_forward, "Next move", enabled = drill.cursor < drill.steps.size) { drill.stepBy(1) }
            }
            when {
                drill.session is Session.Branch -> PrimaryButton("Another round", Modifier.weight(1f), onNext)
                due > 0 -> PrimaryButton("Review $due", Modifier.weight(1f), onReview)
                drill.session is Session.Line -> PrimaryButton("Next line", Modifier.weight(1f), onNext)
                else -> PrimaryButton("Done", Modifier.weight(1f), onBack)
            }
        }
        Phase.Answered -> PrimaryButton(if (drill.cardsLeft > 0) "Next" else "Finish", Modifier.weight(1f)) { drill.nextCard() }
        else -> {
            if (drill.session is Session.Line) BarButton(R.drawable.ic_restart, "Restart", Modifier.weight(1f), onClick = onRestart)
            if (drill.hard) BarButton(R.drawable.ic_hint, "Show move", Modifier.weight(1f), enabled = drill.canReveal) { drill.reveal() }
            else BarButton(
                R.drawable.ic_hint,
                if (drill.hints == 0) "Hint" else "Show square",
                Modifier.weight(1f),
                enabled = drill.moving && drill.hints < 2 && !drill.teaching,
            ) { drill.hint() }
        }
    }
}

/** Back, then the moves so far: the session's name only holds the space until there are moves. */
@Composable
private fun DrillHeader(drill: Drill, onBack: () -> Unit) {
    val scroll = rememberScrollState()
    val moves = drill.steps
    val current = if (drill.reviewable) drill.cursor - 1 else moves.lastIndex
    LaunchedEffect(moves.size) { scroll.animateScrollTo(scroll.maxValue, tween(160)) }
    Row(Modifier.fillMaxWidth().height(HeaderHeight).background(Palette.Panel).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTap(R.drawable.ic_back, "Back to home", onClick = onBack)
        if (moves.isNotEmpty()) Text(
            drill.opening.short,
            color = Palette.Muted,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 112.dp).padding(end = 6.dp),
        )
        if (moves.isEmpty()) Text(
            "${drill.opening.short} · ${drill.session.title}",
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        else Row(Modifier.weight(1f).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
            moves.forEachIndexed { i, step ->
                if (i % 2 == 0) Text("${i / 2 + 1}.", color = Palette.Muted, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, end = 2.dp))
                val latest = i == current
                Text(
                    step.ply.san,
                    fontSize = 13.sp,
                    fontWeight = if (latest) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier
                        .background(if (latest) Palette.Raised else Color.Transparent, RoundedCornerShape(4.dp))
                        .padding(6.dp, 2.dp),
                )
            }
        }
        if (drill.hard) Text(
            "HARD",
            color = Palette.Felt,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 8.dp).background(Palette.Yellow, RoundedCornerShape(4.dp)).padding(6.dp, 2.dp),
        )
        if (drill.session is Session.Cards) Text("${drill.cleared}/${drill.total}", color = Palette.Muted, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun PlayerStrip(piece: Int, name: String, status: String, muted: Boolean) {
    Row(Modifier.fillMaxWidth().height(StripHeight).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(
            painterResource(piece),
            null,
            Modifier.size(30.dp).background(if (muted) Palette.Muted else Palette.Raised, RoundedCornerShape(4.dp)).padding(2.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(name, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text(status, color = Palette.Muted, fontSize = 13.sp)
    }
}

@Composable
private fun PlanRow(played: Set<String>, plan: List<PlanMove>) {
    Row(Modifier.fillMaxWidth().height(PlanHeight).padding(10.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        plan.forEach { m ->
            val queenside = longCastle(m)?.let { it in played } == true
            val on = m.uci in played || queenside
            val fill by animateColorAsState(if (on) Palette.Green else Palette.Raised, tween(160))
            Box(
                Modifier.weight(1f).fillMaxHeight().background(fill, RoundedCornerShape(5.dp))
                    .semantics { stateDescription = if (on) "played" else "to play" },
                contentAlignment = Alignment.Center,
            ) {
                // Grows with the font size until the chip is full, then shrinks to fit instead of clipping.
                BasicText(
                    if (queenside) "O-O-O" else m.label,
                    style = TextStyle(color = if (on) Palette.Text else Palette.Muted, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = 11.sp, stepSize = 0.5.sp),
                )
            }
        }
    }
}
