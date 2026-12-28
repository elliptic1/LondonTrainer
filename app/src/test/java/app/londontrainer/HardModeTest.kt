package app.londontrainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class HardModeTest {
    private val rep get() = LONDON_REP
    private val today = 100L
    private fun line(memory: Memory = Memory(), hard: Boolean = true, prefix: List<String> = emptyList()) =
        Drill(rep, memory, Session.Line(prefix = prefix), true, today, rng = Random(1), hard = hard)

    @Test fun nothingIsShownBeforeTheMoveAndTheReasonComesAfter() {
        val d = line()
        while (d.phase != Phase.Done) {
            assertFalse(d.teaching)
            assertTrue(d.arrows.isEmpty())
            val here = d.node
            assertFalse("${here.san}. ${here.why}" == d.feedback.text)
            d.tryMove(here.uci)
            assertEquals("${here.san}: ${here.why}", d.feedback.text)
            d.blackMoves()
        }
        assertEquals(0, d.learned)
    }

    @Test fun hintsDoNothing() {
        val memory = Memory()
        val d = line(memory)
        val before = d.feedback
        d.hint()
        assertEquals(0, d.hints)
        assertEquals(before, d.feedback)
        assertFalse(d.assisted)
        assertTrue(memory.cards.isEmpty())
    }

    @Test fun aWrongMoveHighlightsNothing() {
        val d = line()
        d.tryMove("a2a3")
        assertEquals(1, d.mistakes)
        assertEquals(0, d.hints)
        assertEquals(1, line(Memory(mapOf(rep.keys[0] to Card(1, today))), hard = false).also { it.tryMove("a2a3") }.hints)
    }

    @Test fun aSetupMoveTooEarlyDoesntNameTheRightOne() {
        fun slip(hard: Boolean) = line(Memory(rep.keys.associateWith { Card(3, today) }), hard, listOf("d7d5")).let {
            it.tryMove("d2d4")
            it.blackMoves()
            assertFalse(it.tryMove("g1f3"))
            it.feedback.text
        }
        assertTrue("Bf4" in slip(hard = false))
        assertEquals("That's part of the setup, but something else comes first here.", slip(hard = true))
    }

    @Test fun theChecklistIsHidden() {
        assertFalse(line().showsPlan)
        assertTrue(line(hard = false).showsPlan)
    }

    @Test fun theMoveCanOnlyBeShownAfterATry() {
        val memory = Memory()
        val d = line(memory)
        assertFalse(d.canReveal)
        d.reveal()
        assertTrue(d.steps.isEmpty())
        d.tryMove("a2a3")
        assertTrue(d.canReveal)
        d.reveal()
        assertEquals("d2d4", d.steps.single().ply.uci)
        assertEquals("The move was", d.feedback.title)
        assertTrue(rep.nodes[0].why in d.feedback.text)
        assertEquals(2, d.hints)
        assertTrue(d.assisted)
        assertEquals("missed once, not twice", 1, memory.cards.getValue(rep.keys[0]).lapses)
        assertEquals("a shown move earns nothing", 0L, totalXp(memory.progress))
        d.blackMoves()
        assertFalse("the next position starts afresh", d.canReveal)
        val easy = line(hard = false)
        easy.tryMove("a2a3")
        assertFalse(easy.canReveal)
    }

    @Test fun aShownMoveInAReviewIsAskedAgainOnce() {
        val id = 5
        val memory = Memory(mapOf(rep.keys[id] to Card(3, today)))
        val d = Drill(rep, memory, Session.Review(listOf(id)), true, today, hard = true)
        d.blackMoves()
        d.tryMove(rep.nodes[id].alternatives.firstOrNull() ?: "a2a3")
        if (d.phase == Phase.Yours) d.reveal()
        assertEquals(Phase.Answered, d.phase)
        assertEquals(0, memory.cards.getValue(rep.keys[id]).box)
        d.nextCard()
        d.blackMoves()
        assertFalse(d.canReveal)
        d.tryMove(rep.nodes[id].uci)
        d.nextCard()
        assertEquals(Phase.Done, d.phase)
    }

    @Test fun aCleanLineInHardModeEarnsItsBadge() {
        for (hard in listOf(true, false)) for (slip in listOf(true, false)) {
            val memory = Memory(rep.keys.associateWith { Card(3, today) })
            val d = line(memory, hard)
            if (slip) d.tryMove("a2a3")
            while (d.phase != Phase.Done) { d.tryMove(d.node.uci); d.blackMoves() }
            assertEquals(hard && !slip, "a:hard_line" in memory.progress.badges)
        }
    }

    /** The explanation of one move often names the next. */
    @Test fun nothingOnScreenDuringATurnGivesTheMoveAway() {
        fun words(text: String) = text.split(Regex("[^A-Za-z0-9+#=-]+")).toSet()
        for (seed in 1..25) {
            val d = Drill(rep, Memory(), Session.Line(), true, today, rng = Random(seed), hard = true)
            while (d.phase != Phase.Done) {
                val into = d.steps.lastOrNull()?.ply?.san
                if (into != null) assertEquals("Black played ...$into. What's your move?", d.feedback.text)
                fun check(what: String) {
                    // Black's own move is on the board, and can be spelled like the answer (Nxe5, Nxe5).
                    val said = d.feedback.text.replace(Regex("\\.\\.\\.\\S+"), "")
                    assertFalse("$what at ${d.nodeId}: $said", d.node.why in said || d.node.san in words(said))
                }
                check("turn")
                val home = d.shown.key()
                for (move in listOf(d.node.rejected.keys.firstOrNull(), LONDON.plan.map { it.uci }.firstOrNull { it != d.node.uci && it !in d.node.rejected && it in d.shown.legalMoves() })) {
                    if (move == null) continue
                    d.tryMove(move)
                    check("after $move")
                    if (d.phase == Phase.Punish) break
                }
                if (d.phase == Phase.Punish) break // played out in DrillTest
                assertEquals(home, d.shown.key())
                d.tryMove(d.node.uci)
                assertTrue("the reason comes with the move", d.steps.last().ply.why!! in d.feedback.text)
                d.blackMoves()
            }
        }
    }
}
