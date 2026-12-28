package app.londontrainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BranchTest {
    private val rep get() = LONDON_REP
    private val today = 100L
    private fun queue(cards: Map<String, Card> = emptyMap(), seed: Int = 1, size: Int = 10) = branchQueue(rep, cards, today, size, Random(seed))

    @Test fun everyBranchIsADifferentPositionWhereBlackChangedThePlan() {
        for (seed in 1..30) {
            val ids = queue(seed = seed)
            assertEquals(10, ids.size)
            assertEquals(10, ids.map { rep.keys[it] }.toSet().size)
            for (id in ids) {
                assertTrue(rep.nodes[id].tag != "plan")
                assertEquals(rep.path(id).last().uci, rep.into(id)!!.uci)
            }
        }
    }

    @Test fun reachFollowsTheReplies() {
        assertEquals(1.0, rep.reach[0], 0.0)
        val total = rep.nodes[0].replies.sumOf { it.weight }.toDouble()
        assertTrue(rep.nodes[0].replies.all { rep.reach[it.next] >= it.weight / total - 1e-9 })
        // Every line ends exactly once.
        assertEquals(1.0, rep.nodes.indices.filter { rep.nodes[it].replies.isEmpty() }.sumOf { rep.reach[it] }, 1e-6)
        val french = OPENINGS.tree(OPENINGS.byId("french")!!)
        assertEquals(1.0, french.first.sumOf { french.reach[it.next] }, 1e-9)
    }

    @Test fun commonRepliesComeUpFarMoreThanRareOnes() {
        val average = rep.branches.map { rep.reach[it] }.average()
        val drawn = (1..60).flatMap { queue(seed = it) }.map { rep.reach[it] }.average()
        assertTrue("$drawn vs $average", drawn > average * 10)
    }

    @Test fun oneLessonDoesntFillTheRound() {
        val repeats = (1..60).map { seed -> queue(seed = seed).groupingBy { rep.into(it)!!.san to rep.nodes[it].san }.eachCount().values.max() }
        assertTrue("${repeats.average()}", repeats.average() < 3)
    }

    @Test fun halfTheRoundIsWhatNeedsWork() {
        val rare = rep.branches.sortedBy { rep.reach[it] }.take(12)
        val weak = rare.take(6).associate { rep.keys[it] to Card(1, today + 5, 3) }
        val due = rare.drop(6).associate { rep.keys[it] to Card(2, today) }
        for (seed in 1..20) assertEquals("seed $seed", 5, queue(weak + due, seed).count { rep.keys[it] in weak + due })
        val one = rare.take(1).associate { rep.keys[it] to Card(0, today, 1) }
        assertTrue(rare[0] in queue(one))
    }

    @Test fun knownBranchesStepBackForNewOnes() {
        val common = rep.branches.sortedByDescending { rep.reach[it] }.take(40).toSet()
        val known = common.associate { rep.keys[it] to Card(3, today + 5) }
        val before = (1..40).sumOf { seed -> queue(seed = seed).count { it in common } }
        val after = (1..40).sumOf { seed -> queue(known, seed).count { it in common } }
        assertTrue("$after vs $before", after < before * 0.7)
    }

    @Test fun anOpeningWithoutAdjustmentsHasNoBranches() {
        assertTrue(planOnly().branches.isEmpty())
        assertTrue(branchQueue(planOnly(), emptyMap(), today).isEmpty())
        assertTrue(branchQueue(OPENINGS.tree(OPENINGS.byId("french")!!), emptyMap(), today).isEmpty())
    }

    @Test fun theSessionDropsStraightIntoThePositionAndAsksItCold() {
        val memory = Memory()
        val ids = queue()
        val d = Drill(rep, memory, Session.Branch(ids), true, today)
        assertEquals("Branch Drill", d.feedback.title)
        assertEquals(10, d.total)
        d.blackMoves()
        assertEquals(rep.keys[ids[0]], d.shown.key())
        assertFalse(d.teaching)
        assertTrue(d.arrows.isEmpty())
        d.tryMove(d.node.uci)
        assertEquals(1, memory.cards.getValue(rep.keys[ids[0]]).box)
        d.nextCard()
        d.blackMoves()
        d.hint()
        d.tryMove(d.node.uci)
        repeat(8) { d.nextCard(); d.blackMoves(); d.tryMove(d.node.uci) }
        d.nextCard()
        d.blackMoves()
        assertEquals("a missed one comes back once", ids[1], d.nodeId)
        d.tryMove(d.node.uci)
        d.nextCard()
        assertEquals(Phase.Done, d.phase)
        assertEquals(0, memory.lines)
        assertFalse("a:clean_branch" in memory.progress.badges)
    }
}
