package app.londontrainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class RecapTest {
    private val rep by lazy { parseRepertoire(File("src/main/assets/openings/london/repertoire.json").readText()) }
    private val today = 100L

    private fun finish(d: Drill) {
        while (d.phase != Phase.Done) {
            assertTrue(d.tryMove(d.node.uci))
            d.blackMoves()
        }
    }

    @Test fun aCleanLineHasNoRecap() {
        val d = Drill(rep, Memory(), Session.Line(), true, today, rng = Random(1))
        finish(d)
        assertNull(d.recap)
    }

    @Test fun aMissedMoveIsRecappedOnceWithItsNumberAndReason() {
        val known = Memory(rep.keys.associateWith { Card(1, today) })
        val d = Drill(rep, known, Session.Line(), false, today, rng = Random(1))
        assertTrue(d.tryMove(d.node.uci)) // 1.d4
        d.blackMoves()
        val node = d.node
        val wrong = Position.start().play("d2d4").play(d.steps[1].ply.uci).legalMoves()
            .first { it != node.uci && judge(node, it) is Attempt.Wrong && node.rejected[it] == null }
        d.tryMove(wrong)
        d.tryMove(wrong) // a second slip at the same position isn't a second entry
        d.hint()
        finish(d)
        assertEquals("Moves to remember:\n• 2.${node.san}: ${node.why}", d.recap)
    }

    @Test fun theRecapFollowsTheSummary() {
        val f = Feedback("1 mistake.", Tone.Warn).withRecap("Moves to remember:\n• 2.Bf4: why")
        assertEquals("1 mistake.\n\nMoves to remember:\n• 2.Bf4: why", f.text)
        assertEquals("1 mistake.", Feedback("1 mistake.", Tone.Warn).withRecap(null).text)
    }
}
