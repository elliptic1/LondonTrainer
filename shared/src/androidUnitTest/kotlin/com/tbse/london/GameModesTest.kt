package com.tbse.london

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Blitz Survival, Branch Drill and Hard mode on the real London repertoire. */
class GameModesTest {
    private val rep = LONDON_REP

    private class Run(session: Session, val memory: Memory = Memory(), hard: Boolean = false, teach: Boolean = true, seed: Int = 1) {
        val player = Player(PlayerState(), "test")
        val heard = ArrayList<Fx>()
        val drill = Drill(Course(LONDON, LONDON_REP, memory), session, teach, 100, { heard += it }, Random(seed), hard, player)

        fun wrong() = drill.shown.legalMoves().first { it != drill.node.uci && judge(drill.node, it, drill.shown.board[Position.sq(it, 0)]) is Attempt.Wrong }

        fun step() {
            when (drill.phase) {
                Phase.Yours -> assertTrue(drill.tryMove(drill.node.uci))
                Phase.Black -> drill.blackMoves()
                Phase.Answered -> drill.nextCard()
                else -> fail("${drill.phase}")
            }
        }
    }

    @Test fun blitzRunsPastTheEndOfALineWithVaryingReplies() {
        val run = Run(Session.Blitz())
        val seen = HashSet<Int>()
        while (run.drill.score < 80) {
            if (run.drill.phase == Phase.Yours) seen += run.drill.nodeId
            run.step()
        }
        assertTrue("met ${seen.size} positions", seen.size > 40)
        assertNull(run.drill.blitzEnd)
        assertTrue("haste must not touch the schedule", run.memory.cards.isEmpty())
    }

    @Test fun oneWrongMoveEndsBlitzAndExplains() {
        val run = Run(Session.Blitz())
        while (run.drill.score < 6 || run.drill.phase != Phase.Yours) run.step()
        val node = run.drill.node
        assertFalse(run.drill.tryMove(run.wrong()))
        assertEquals(Phase.Done, run.drill.phase)
        assertEquals(BlitzEnd.WrongMove, run.drill.blitzEnd)
        assertTrue(node.san in run.drill.feedback.text && node.why in run.drill.feedback.text)
        assertEquals(6, run.player.state.blitz)
        assertTrue(run.drill.earned > 0)
        assertTrue(run.memory.cards.isEmpty())
        run.drill.timeout()
        assertEquals("the end is final", BlitzEnd.WrongMove, run.drill.blitzEnd)
    }

    @Test fun blitzClockStartsAfterTheFirstMoveAndOnlyRunsOnYourTurn() {
        val run = Run(Session.Blitz())
        run.drill.timeout()
        assertEquals(Phase.Yours, run.drill.phase)
        run.step()
        run.drill.timeout()
        assertEquals(Phase.Black, run.drill.phase)
        run.step()
        assertTrue(run.drill.timed)
        run.drill.timeout()
        assertEquals(BlitzEnd.Timeout, run.drill.blitzEnd)
        assertEquals(listOf(Fx.Wrong, Fx.Done), run.heard.takeLast(2))
    }

    @Test fun branchDrillOnlyAsksAboutAdjustmentsAndFavorsCommonReplies() {
        val chance = reach(rep)
        var picked = 0.0
        repeat(20) { seed ->
            val ids = branchQueue(rep, emptyMap(), 100, rng = Random(seed))
            assertEquals(BranchSize, ids.toSet().size)
            assertTrue(ids.all { rep.nodes[it].tag != "plan" })
            assertTrue(ids.groupBy { rep.nodes[it].san }.values.all { it.size <= 2 })
            picked += ids.sumOf { chance[it] } / ids.size / 20
        }
        val average = rep.nodes.indices.filter { rep.nodes[it].tag != "plan" }.map { chance[it] }.average()
        assertTrue("$picked against $average", picked > average * 10)
    }

    @Test fun branchDrillComesBackToWeakSpots() {
        val ids = rep.nodes.indices.filter { rep.nodes[it].tag != "plan" }.sortedByDescending { reach(rep)[it] }
        val weak = ids[8]
        fun hits(cards: Map<String, Card>) = (0 until 40).count { weak in branchQueue(rep, cards, 100, rng = Random(it)) }
        val plain = hits(emptyMap())
        val boosted = hits(mapOf(rep.keys[weak] to Card(0, 90, 2, 90)))
        assertTrue("$boosted against $plain", boosted > plain)
    }

    @Test fun branchDrillTeachesNewPositionsThenAsksAgain() {
        val queue = branchQueue(rep, emptyMap(), 100, size = 3, rng = Random(2))
        val run = Run(Session.Branch(queue))
        run.step()
        assertTrue(run.drill.teaching)
        var guard = 0
        while (run.drill.phase != Phase.Done && guard++ < 50) run.step()
        assertEquals(3, run.drill.cleared)
        assertEquals(3, run.drill.learned)
        assertTrue(queue.all { run.memory.cards.getValue(rep.keys[it]).box == 1 })
        assertEquals(1, run.player.state.total(Tally.Branches))
        assertEquals(3, run.player.state.total(Tally.Adjustments))
    }

    @Test fun hardModeGivesNothingAwayBeforeTheMove() {
        val run = Run(Session.Line(), hard = true)
        while (run.drill.phase != Phase.Done) {
            if (run.drill.phase == Phase.Yours) {
                assertFalse(run.drill.teaching)
                assertTrue(run.drill.arrows.isEmpty())
                val before = run.drill.feedback
                run.drill.hint()
                assertEquals(0, run.drill.hints)
                assertEquals(before, run.drill.feedback)
                val node = run.drill.node
                run.step()
                assertTrue(node.why in run.drill.feedback.text)
            } else run.step()
        }
        assertTrue(run.player.state.has(Achievement.HardLine))
    }

    @Test fun hardModeNeverNamesTheMoveAndPlaysItAfterThreeTries() {
        val run = Run(Session.Line(), hard = true)
        run.step()
        run.step()
        val node = run.drill.node // Bf4: e3 is the classic order slip, whose usual text gives it away
        assertEquals("c1f4", node.uci)
        repeat(2) {
            run.drill.tryMove("e2e3")
            assertFalse(node.san in run.drill.feedback.text)
            assertEquals(Phase.Yours, run.drill.phase)
        }
        run.drill.tryMove("e2e3")
        assertEquals(Phase.Black, run.drill.phase)
        assertTrue(node.why in run.drill.feedback.text)
        assertEquals(1, run.memory.cards.getValue(rep.keyOf(node)).lapses)
        assertNotNull(run.drill.recap)
    }

    private fun Repertoire.keyOf(node: Node) = keys[nodes.indexOf(node)]
}
