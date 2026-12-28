package app.londontrainer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlin.random.Random

const val BlitzMs = 7000L
private const val ReplyMs = 450L

/** Longer than a reply, because the whole board has just changed. */
private const val NewLineMs = 900L

/** Lines after the first skip this many of the player's moves, so the same opening moves don't pad the streak. */
private const val SkippedMoves = 3

enum class BlitzPhase { Ready, Yours, Black, Paused, Over }

enum class BlitzReason(val id: String, val title: String) { WrongMove("wrong_move", "Wrong move"), Timeout("timeout", "Time's up") }

/** How a run ended. `played` is the wrong move in words, and `refutation` why it fails, if that's known. */
class BlitzEnd(val reason: BlitzReason, val played: String?, val refutation: String?, val right: Node, val streak: Int, val best: Int, val newBest: Boolean)

/**
 * Blitz Survival: line after line against the clock until the first slip. `now` only has to run forwards, in
 * milliseconds. It never touches review cards, since a slip under time pressure isn't forgetting.
 */
class Blitz(
    private val course: Course,
    private val now: () -> Long,
    private val today: () -> Long,
    private val fx: (Fx) -> Unit = {},
    private val rng: Random = Random,
    val limitMs: Long = BlitzMs,
) {
    private val rep = course.rep
    private val memory = course.memory
    val opening get() = course.opening
    val playsWhite get() = rep.playsWhite

    var phase by mutableStateOf(BlitzPhase.Ready)
        private set
    var position by mutableStateOf(Position.start())
        private set
    var last by mutableStateOf<String?>(null)
        private set
    var nodeId by mutableIntStateOf(rep.start)
        private set
    var mark by mutableStateOf<Mark?>(null)
        private set
    var arrows by mutableStateOf(emptyList<Arrow>())
        private set
    var streak by mutableIntStateOf(0)
        private set

    /** Lines begun this run. */
    var lines by mutableIntStateOf(0)
        private set

    /** Changes many times a second during a turn: read it only where the clock is drawn. */
    var remainingMs by mutableLongStateOf(limitMs)
        private set
    var end by mutableStateOf<BlitzEnd?>(null)
        private set
    private var note by mutableStateOf(
        Feedback(
            "You have ${limitMs / 1000} seconds for each move, and the first wrong move ends the run. Only the ${opening.short} move counts: not another playable one, and not a setup move too early. Your reviews aren't affected.",
            Tone.Info,
            "Blitz Survival",
        ),
    )

    val best get() = memory.blitzBest
    val node get() = rep.nodes[nodeId]
    val moving get() = phase == BlitzPhase.Yours

    private var deadline = 0L
    private var bestBefore = 0
    private var lineOver = false
    private var entering: Reply? = null
    private var paused = BlitzPhase.Yours
    private val visited = HashSet<Int>()

    /** Starts a run, or another one. */
    fun start() {
        if (phase != BlitzPhase.Ready && phase != BlitzPhase.Over) return
        streak = 0
        lines = 1
        end = null
        bestBefore = best
        visited.clear()
        lineOver = false
        entering = null
        position = Position.start()
        last = null
        mark = null
        arrows = emptyList()
        remainingMs = limitMs
        nodeId = rep.start
        note = Feedback("The clock is running. Start the ${opening.short}.", Tone.Info)
        if (playsWhite) enter(0) else phase = BlitzPhase.Black
    }

    private fun enter(id: Int) {
        nodeId = id
        visited += id
        mark = null
        remainingMs = limitMs
        deadline = now() + limitMs
        phase = BlitzPhase.Yours
    }

    /** Reads the clock. The run is over when it reaches zero. */
    fun tick() {
        if (phase != BlitzPhase.Yours) return
        remainingMs = (deadline - now()).coerceIn(0, limitMs)
        if (remainingMs == 0L) over(BlitzReason.Timeout, null)
    }

    /** True if the piece stays where it was put. */
    fun tryMove(uci: String): Boolean {
        tick() // a move after the deadline is too late, even if no frame has noticed yet
        if (phase != BlitzPhase.Yours) return false
        if (uci != node.uci) {
            over(BlitzReason.WrongMove, uci)
            return false
        }
        val here = node
        play(here.uci, here.san)
        mark = Mark(Position.sq(here.uci, 2), Tone.Good)
        streak++
        memory.blitz(streak)
        remainingMs = limitMs
        lineOver = here.replies.isEmpty()
        phase = BlitzPhase.Black
        fx(Fx.Right)
        return true
    }

    private fun play(uci: String, san: String) {
        position = position.play(uci)
        last = uci
        fx(if ('x' in san) Fx.Capture else if (san.startsWith("O-O")) Fx.Castle else Fx.Move)
    }

    private fun over(reason: BlitzReason, uci: String?) {
        val right = node
        val piece = uci?.let { position.board[Position.sq(it, 0)] }
        val newBest = streak > bestBefore
        end = BlitzEnd(
            reason,
            uci?.let { moveWords(position, it) },
            uci?.takeIf { it in right.rejected }?.let { (judge(right, it, piece, opening) as? Attempt.Wrong)?.text },
            right, streak, best, newBest,
        )
        mark = uci?.let { Mark(Position.sq(it, 2), Tone.Bad) }
        arrows = listOf(Arrow(Position.sq(right.uci, 0), Position.sq(right.uci, 2), Tone.Good.color))
        phase = BlitzPhase.Over
        memory.blitzDone(streak, newBest, today())
        fx(Fx.Wrong)
    }

    /** After a pause for thought, Black moves. If the line was over, the next one is laid out first, to look at. */
    suspend fun blackTurn() {
        if (lineOver) {
            delay(ReplyMs)
            if (phase != BlitzPhase.Black) return
            newLine()
        }
        delay(if (entering != null) NewLineMs else ReplyMs)
        blackMoves()
    }

    fun blackMoves() {
        if (phase != BlitzPhase.Black) return
        if (lineOver) newLine()
        val fresh = entering != null
        val reply = entering ?: choose(nodeId)
        entering = null
        play(reply.uci, reply.san)
        note = Feedback("${opening.opponent.label} played ${opening.opponentMove(reply.san)}.", Tone.Info, if (fresh) "New line" else "Your move")
        enter(reply.next)
    }

    private fun choose(id: Int) = chooseReply(rep.nodes, rep.repliesAt(id), due = { false }, new = { it !in visited }, rng)

    /** Walks into another line the way a game would go, up to the reply that starts the player's turn. */
    private fun newLine() {
        lineOver = false
        lines++
        var board = Position.start()
        var move: String? = null
        var reply = if (playsWhite) null else choose(rep.start)
        var id = reply?.next ?: 0
        var skipped = 0
        while (skipped < SkippedMoves && rep.nodes[id].replies.isNotEmpty()) {
            reply?.let { board = board.play(it.uci) }
            move = rep.nodes[id].uci
            board = board.play(move)
            reply = choose(id)
            id = reply.next
            skipped++
        }
        position = board
        last = move
        mark = null
        entering = reply
        note = Feedback("A few moves in already. Take a look: ${opening.opponent.label} is about to move.", Tone.Info, "New line")
    }

    /** The player is going elsewhere: an unfinished run still pays for the moves made, once. */
    fun leave() {
        if (phase != BlitzPhase.Yours && phase != BlitzPhase.Black && phase != BlitzPhase.Paused) return
        phase = BlitzPhase.Ready
        memory.blitzDone(streak, streak > bestBefore, today())
    }

    /** The app went to the background. Whatever was left of the turn is kept. */
    fun pause() {
        tick()
        if (phase != BlitzPhase.Yours && phase != BlitzPhase.Black) return
        paused = phase
        phase = BlitzPhase.Paused
    }

    fun resume() {
        if (phase != BlitzPhase.Paused) return
        deadline = now() + remainingMs
        phase = paused
    }

    /** What the coach says. `xp` is what the run earned. */
    fun coach(xp: Long = 0): Feedback {
        if (phase == BlitzPhase.Paused) return Feedback("The board is hidden until you carry on. The clock picks up where it stopped.", Tone.Info, "Paused")
        val over = end ?: return note
        return Feedback(
            listOfNotNull(
                "Streak ${over.streak}. ${if (over.newBest) "New best!" else "Best ${over.best}."}" + if (xp > 0) " +$xp XP" else "",
                listOfNotNull(over.played?.let { "You played $it." }, "The move was ${over.right.san}: ${over.right.why}").joinToString(" "),
                over.refutation,
            ).joinToString("\n\n"),
            if (over.newBest) Tone.Good else Tone.Bad,
            over.reason.title,
        )
    }
}
