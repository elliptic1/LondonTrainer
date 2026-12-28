package app.londontrainer

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BlitzTest {
    private var clock = 5_000L
    private val today = 100L
    private val heard = mutableListOf<Fx>()

    private fun blitz(memory: Memory = Memory(), seed: Int = 1, opening: Opening = LONDON, rep: Repertoire = LONDON_REP) =
        Blitz(Course(opening, rep, memory), { clock }, { today }, { heard += it }, Random(seed))

    /** One right move and the reply to it. */
    private fun Blitz.step() {
        if (phase == BlitzPhase.Black) blackMoves()
        assertTrue(tryMove(node.uci))
        blackMoves()
    }

    private fun Blitz.wrong() = tryMove(position.legalMoves().first { it != node.uci && it !in node.rejected })

    @Test fun nothingHappensBeforeTheStart() {
        val b = blitz()
        clock += 60_000
        b.tick()
        assertEquals(BlitzPhase.Ready, b.phase)
        assertFalse(b.tryMove("d2d4"))
        assertTrue("7 seconds" in b.coach().text)
    }

    @Test fun theClockRunsOutAtZero() {
        val b = blitz()
        b.start()
        clock += 6_999
        b.tick()
        assertEquals(BlitzPhase.Yours, b.phase)
        assertEquals(1L, b.remainingMs)
        clock += 1
        b.tick()
        assertEquals(BlitzPhase.Over, b.phase)
        assertEquals(BlitzReason.Timeout, b.end!!.reason)
        assertNull(b.end!!.played)
        assertEquals("d4", b.end!!.right.san)
        assertEquals(Position.sq("d4", 0), b.arrows.single().to)
        assertEquals(1, heard.count { it == Fx.Wrong })
    }

    @Test fun aLateMoveIsATimeoutEvenIfRight() {
        val b = blitz()
        b.start()
        clock += 7_000
        assertFalse(b.tryMove("d2d4"))
        assertEquals(BlitzReason.Timeout, b.end!!.reason)
        assertEquals(0, b.streak)
    }

    @Test fun theFirstWrongMoveEndsTheRun() {
        val b = blitz()
        b.start()
        b.step()
        val before = b.position.key()
        assertFalse(b.tryMove("d1d3"))
        val end = b.end!!
        assertEquals(BlitzReason.WrongMove, end.reason)
        assertEquals("queen to d3", end.played)
        assertEquals(before, b.position.key())
        assertEquals(1, end.streak)
        assertTrue(b.coach().text.contains("You played queen to d3. The move was ${end.right.san}: ${end.right.why}"))
        assertFalse(b.tryMove(b.node.uci))
    }

    @Test fun playableAlternativesAndKnownMistakesEndItToo() {
        val alternative = (1..400).firstNotNullOf { seed -> reach(seed) { it.node.alternatives.isNotEmpty() } }
        alternative.tryMove(alternative.node.alternatives.first())
        assertEquals(BlitzReason.WrongMove, alternative.end!!.reason)
        assertNull(alternative.end!!.refutation)
        val punished = (1..400).firstNotNullOf { seed -> reach(seed) { n -> n.node.rejected.values.any { it.san != null } } }
        val (move, why) = punished.node.rejected.entries.first { it.value.san != null }
        punished.tryMove(move)
        assertTrue(why.san!! in punished.end!!.refutation!!)
        assertTrue(punished.end!!.refutation!! in punished.coach().text)
    }

    private fun reach(seed: Int, found: (Blitz) -> Boolean): Blitz? {
        val b = blitz(seed = seed)
        b.start()
        repeat(12) {
            if (found(b)) return b
            b.step()
        }
        return null
    }

    @Test fun theStreakGoesOnThroughNewLinesThatStartDeeper() {
        for (seed in 1..5) {
            val b = blitz(seed = seed)
            b.start()
            assertEquals(0, b.nodeId)
            var right = 0
            while (b.lines < 5) {
                val line = b.lines
                b.step()
                right++
                if (b.lines > line) {
                    assertEquals("three moves each are already played", 6, LONDON_REP.path(b.nodeId).size)
                    assertEquals("New line", b.coach().title)
                }
                assertEquals(LONDON_REP.keys[b.nodeId], b.position.key())
            }
            assertEquals(right, b.streak)
        }
    }

    @Test fun repliesVary() {
        val games = (1..12).map { seed ->
            blitz(seed = seed).let { b -> b.start(); List(4) { b.step(); b.last } }
        }
        assertTrue(games.toSet().size > 4)
    }

    @Test fun theClockStartsOverForEachMoveAndStopsWhileBlackThinks() {
        val b = blitz()
        b.start()
        clock += 5_000
        b.tick()
        assertEquals(2_000L, b.remainingMs)
        b.tryMove("d2d4")
        assertEquals(7_000L, b.remainingMs)
        clock += 60_000
        b.tick()
        assertEquals(BlitzPhase.Black, b.phase)
        b.blackMoves()
        clock += 6_000
        b.tick()
        assertEquals(1_000L, b.remainingMs)
    }

    @Test fun pausingKeepsTheTimeLeft() {
        val b = blitz()
        b.start()
        clock += 4_000
        b.pause()
        assertEquals(BlitzPhase.Paused, b.phase)
        assertEquals(3_000L, b.remainingMs)
        assertEquals("Paused", b.coach().title)
        clock += 900_000
        b.tick()
        assertFalse(b.tryMove("d2d4"))
        b.pause()
        b.resume()
        assertEquals(BlitzPhase.Yours, b.phase)
        clock += 2_999
        b.tick()
        assertEquals(1L, b.remainingMs)
        assertTrue(b.tryMove("d2d4"))
    }

    @Test fun pausingWhileBlackThinksJustWaits() = runBlocking {
        val b = blitz()
        b.start()
        b.tryMove("d2d4")
        b.pause()
        b.blackTurn()
        assertEquals("a reply already on its way doesn't land", BlitzPhase.Paused, b.phase)
        b.resume()
        assertEquals(BlitzPhase.Black, b.phase)
        b.blackTurn()
        assertEquals(BlitzPhase.Yours, b.phase)
        assertEquals(7_000L, b.remainingMs)
    }

    @Test fun aNewLineIsLaidOutBeforeBlackMovesInIt() = runBlocking {
        val b = blitz()
        b.start()
        while (LONDON_REP.nodes[b.nodeId].replies.isNotEmpty()) b.step()
        b.tryMove(b.node.uci)
        assertEquals(1, b.lines)
        b.blackTurn()
        assertEquals(2, b.lines)
        assertEquals(BlitzPhase.Yours, b.phase)
        assertEquals(LONDON_REP.keys[b.nodeId], b.position.key())
    }

    @Test fun theBestIsSavedAtOnceAndNeverLowered() {
        val files = mutableMapOf<String, MutableMap<String, Any?>>()
        val store = ProgressStore({ name -> fakePrefs(files.getOrPut(name) { mutableMapOf() }) }, ::asset)
        val b = blitz(store.memory(LONDON, today))
        b.start()
        repeat(4) { b.step() }
        assertEquals("before the run is even over", 4, store.memory(LONDON, today).blitzBest)
        b.wrong()
        assertTrue(b.end!!.newBest)
        assertTrue("New best!" in b.coach().text)
        val again = blitz(store.memory(LONDON, today))
        again.start()
        repeat(2) { again.step() }
        again.wrong()
        assertFalse(again.end!!.newBest)
        assertEquals(4, again.end!!.best)
        assertEquals(4, store.memory(LONDON, today).blitzBest)
        again.start()
        repeat(4) { again.step() }
        again.wrong()
        assertFalse("equalling it isn't beating it", again.end!!.newBest)
    }

    @Test fun playingAgainStartsAfresh() {
        val b = blitz()
        b.start()
        b.step()
        b.wrong()
        clock += 100_000
        b.start()
        assertEquals(BlitzPhase.Yours, b.phase)
        assertEquals(0, b.streak)
        assertNull(b.end)
        assertTrue(b.arrows.isEmpty())
        assertEquals(Position.start().key(), b.position.key())
        assertEquals(7_000L, b.remainingMs)
    }

    @Test fun aRunIsPracticeButNeverTouchesReviewsOrLines() {
        val cards = mapOf(LONDON_REP.keys[0] to Card(4, 130), LONDON_REP.keys[1] to Card(0, today, 2))
        val memory = Memory(Progress(cards, streak = 3, lastDay = today - 1))
        val b = blitz(memory)
        b.start()
        b.wrong()
        assertEquals("a run without a right move is nothing", 3, memory.streak)
        assertTrue(memory.progress.days.isEmpty())
        b.start()
        repeat(3) { b.step() }
        b.wrong()
        assertEquals(cards, memory.cards)
        assertEquals(0, memory.lines)
        assertEquals(4, memory.streak)
        assertEquals(mapOf(today to 0), memory.progress.days)
        assertEquals(3L * 5 + 25 + 10, totalXp(memory.progress))
        assertEquals(3, memory.progress.tallyOn(today).blitzMoves)
        assertEquals(0, memory.progress.tallyOn(today).recalled)
    }

    @Test fun openingsPlayedAsBlackWaitForWhite() {
        val french = OPENINGS.byId("french")!!
        val b = blitz(opening = french, rep = OPENINGS.tree(french))
        b.start()
        assertEquals(BlitzPhase.Black, b.phase)
        repeat(12) { b.step() }
        assertTrue(b.lines > 1)
        assertEquals(12, b.streak)
    }

    @Test fun movesAreNamedInWords() {
        val castles = Position.fromFen("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1")
        assertEquals("kingside castling", moveWords(castles, "e1g1"))
        assertEquals("queenside castling", moveWords(castles, "e1c1"))
        assertEquals("king to e2", moveWords(castles, "e1e2"))
        assertNotEquals("kingside castling", moveWords(castles, "h1g1"))
    }

    @Test fun leavingARunBanksItOnce() {
        val memory = Memory()
        val b = blitz(memory)
        b.start()
        b.leave()
        assertEquals("nothing played, nothing paid", Progress(), memory.progress)
        b.start()
        repeat(3) { b.step() }
        b.leave()
        val banked = memory.progress
        assertEquals(3L * 5 + 25 + 10, totalXp(banked))
        assertEquals(3, banked.tallyOn(today).blitzMoves)
        assertEquals(setOf(today), banked.days.keys)
        b.leave()
        clock += 60_000
        b.tick()
        assertEquals(banked, memory.progress)
        assertNull("not a finished run", b.end)
        assertEquals(0, heard.count { it == Fx.Wrong })
    }

    @Test fun leavingWorksWhilePausedOrWaitingAndNotAfterTheEnd() {
        val memory = Memory()
        val b = blitz(memory)
        b.start()
        b.tryMove("d2d4")
        b.leave() // Black to move
        assertEquals(5L + 25 + 10, totalXp(memory.progress))
        b.start()
        b.step()
        b.pause()
        b.leave()
        b.resume()
        assertFalse(b.moving)
        assertEquals(40L + 5, totalXp(memory.progress))
        b.start()
        b.step()
        b.wrong()
        val over = memory.progress
        b.leave()
        assertEquals(over, memory.progress)
    }
}
