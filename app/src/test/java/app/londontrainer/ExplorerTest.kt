package app.londontrainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class ExplorerTest {
    private val rep by lazy { parseRepertoire(File("src/main/assets/openings/london/repertoire.json").readText()) }

    @Test fun branchesAreMostPopularFirstAndShareTheWhole() {
        val b = branches(rep.nodes[0])
        assertEquals("d5", b.first().reply.san)
        assertTrue(b.zipWithNext().all { (x, y) -> x.share >= y.share })
        assertEquals(1.0, b.sumOf { it.share }, 1e-9)
    }

    @Test fun rareRepliesNeverShowAsZero() {
        assertEquals("<1%", percentLabel(0.004))
        assertEquals("1%", percentLabel(0.01))
        assertEquals("55%", percentLabel(0.552))
        assertEquals("0%", percentLabel(0.0))
    }

    @Test fun explorePliesIncludeWhitesMovesAndMatchThePath() {
        val prefix = listOf("d7d5", "g8f6")
        val plies = explorePlies(rep, prefix)
        assertEquals(listOf("d4", "d5", "Bf4", "Nf6"), plies.map { it.san })
        assertEquals(rep.path(rep.entry(prefix)).map { it.uci }, plies.map { it.uci })
        assertEquals("1.d4 d5 2.Bf4 Nf6", practiceTitle(rep, prefix))
        assertEquals("Play a line", practiceTitle(rep, emptyList()))
    }

    /** Walks most-popular replies for a while, then practices from there: Black must follow the explored line. */
    @Test fun practicingAnExploredLineFollowsItThenCarriesOn() {
        val prefix = ArrayList<String>()
        var id = 0
        repeat(5) {
            val reply = branches(rep.nodes[id]).last().reply // the rarest, to prove it isn't left to chance
            prefix += reply.uci
            id = reply.next
        }
        val d = Drill(rep, Memory(), Session.Line(practiceTitle(rep, prefix), prefix), true, 100L, rng = Random(3))
        while (d.phase != Phase.Done) {
            assertTrue(d.tryMove(d.node.uci))
            d.blackMoves()
        }
        val black = d.steps.filterIndexed { i, _ -> i % 2 == 1 }.map { it.ply.uci }
        assertEquals(prefix, black.take(prefix.size))
        assertTrue(d.steps.size > prefix.size * 2)
    }
}
