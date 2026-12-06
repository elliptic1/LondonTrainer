package app.londontrainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Replays every line and checks that each explanation is true of its board (2.1 chess audit). */
class ChessTextTest {
    private val rep by lazy { parseRepertoire(File("src/main/assets/repertoire.json").readText()) }
    private val nodes get() = rep.nodes

    /** A capture as (made by Black, target square). */
    private class Take(val black: Boolean, val square: Int)

    /** `run`: the unbroken run of captures ending with Black's move into the node (empty if that move took nothing). */
    private class Seen(val id: Int, val before: Position, val run: List<Take>)

    private fun captures(p: Position, uci: String): Boolean {
        val to = Position.sq(uci, 2)
        return p.board[to] != '.' || (p.board[Position.sq(uci, 0)].lowercaseChar() == 'p' && to == p.epSquare)
    }

    /** The runs into each child of `v`, as (child, run). */
    private fun waysOut(v: Seen): List<Pair<Int, List<Take>>> {
        val uci = nodes[v.id].uci
        val white = if (captures(v.before, uci)) v.run + Take(false, Position.sq(uci, 2)) else emptyList()
        val after = v.before.play(uci)
        return nodes[v.id].replies.map { r ->
            r.next to (if (captures(after, r.uci)) white + Take(true, Position.sq(r.uci, 2)) else emptyList())
        }
    }

    /** Every node once, with the position before White's move. */
    private val visits by lazy {
        val out = ArrayList<Seen>()
        val done = HashSet<Int>()
        fun walk(v: Seen) {
            if (!done.add(v.id)) return
            out += v
            val after = v.before.play(nodes[v.id].uci)
            for ((r, way) in nodes[v.id].replies.zip(waysOut(v))) walk(Seen(r.next, after.play(r.uci), way.second))
        }
        walk(Seen(0, Position.start(), emptyList()))
        out
    }

    private fun Position.at(square: String) = board[Position.sq(square, 0)]

    @Test fun everyLineReplays() = assertEquals(nodes.size, visits.size)

    @Test fun planMovesAreMadeByThePlanPiece() {
        val bad = visits.filter { v ->
            val n = nodes[v.id]
            n.tag == "plan" && PLAN_PIECE[n.uci] != v.before.board[Position.sq(n.uci, 0)]
        }
        assertTrue("plan text on a non-plan piece at ${bad.map { it.id }.take(10)}", bad.isEmpty())
    }

    /** Checked on every move order into a node, not only the first one found. A recapture may come after an
     *  in-between trade (6...Bxd3 7.dxc5 Qxc5 8.cxd3), but Black must have taken on that square in the run. */
    @Test fun recapturesFollowACapture() {
        val bad = visits.flatMap(::waysOut).filter { (id, run) ->
            val w = nodes[id].why
            val to = Position.sq(nodes[id].uci, 2)
            val last = run.lastOrNull()
            (w.startsWith("Recapture") && run.none { it.black && it.square == to }) ||
                ("traded on" in w && !(last != null && last.black && last.square == to)) ||
                ("win back what Black just took" in w && last == null)
        }
        assertTrue("recapture text without a capture to take back at ${bad.map { it.first }.take(10)}", bad.isEmpty())
    }

    @Test fun supportingD4NeedsAPawnThere() {
        val bad = visits.filter { nodes[it.id].why.startsWith("Support d4") && it.before.at("d4") != 'P' }
        assertTrue("supports a missing d4 pawn at ${bad.map { it.id }.take(10)}", bad.isEmpty())
    }

    @Test fun setupIsOnlyCalledCompleteWhenItIs() {
        val dark = (0 until 64).filter { (it / 8 + it % 8) % 2 == 0 }
        val bad = visits.filter { v ->
            if ("setup is complete" !in nodes[v.id].why) return@filter false
            val p = v.before.play(nodes[v.id].uci)
            val complete = p.at("d4") == 'P' && p.at("e3") == 'P' && p.at("c3") == 'P' && p.at("f3") == 'N' &&
                p.at("d2") == 'N' && p.at("d3") == 'B' && dark.any { p.board[it] == 'B' }
            !complete
        }
        assertTrue("setup called complete at ${bad.map { it.id }.take(10)}", bad.isEmpty())
    }

    @Test fun queenOnB6ReallyHitsB2() {
        val bad = visits.filter { v ->
            val w = nodes[v.id].why
            "is hitting b2" in w && !(v.before.at("b6") == 'q' && listOf("b5", "b4", "b3").all { v.before.at(it) == '.' } &&
                ("axb3" !in w || v.before.at("a2") == 'P') && ("axb6" !in w || v.before.at("a7") == 'p'))
        }
        assertTrue("b2 explanation wrong at ${bad.map { it.id }.take(10)}", bad.isEmpty())
    }

    @Test fun castlingTextOnlyForRealCastling() {
        val bad = visits.filter { v ->
            val n = nodes[v.id]
            (n.why.startsWith("King safe") || n.why.startsWith("Castle")) && v.before.at(n.uci.take(2)) != 'K'
        }
        assertTrue("castling text for a non-king move at ${bad.map { it.id }.take(10)}", bad.isEmpty())
    }

    private fun node(uci: String, rejected: Map<String, Refutation> = emptyMap()) =
        Node(uci, uci, "plan", "", emptySet(), rejected, emptyList(), null)

    @Test fun aQueenOnC1IsNotThePlansBishop() {
        assertTrue(judge(node("g1f3"), "c1f4", 'B') is Attempt.Close)
        assertTrue(judge(node("g1f3"), "c1f4", 'Q') is Attempt.Wrong)
        val punished = judge(node("b1c3", mapOf("c1f4" to Refutation("Qxb2", 710, "f6b2"))), "c1f4", 'Q')
        assertTrue(punished is Attempt.Wrong && punished.text.startsWith("Not here") && punished.punish == "f6b2")
        val plan = judge(node("b1c3", mapOf("c1f4" to Refutation("Nh5", 120, "f6h5"))), "c1f4", 'B')
        assertTrue(plan is Attempt.Wrong && plan.text.startsWith("Normally the plan"))
    }
}
