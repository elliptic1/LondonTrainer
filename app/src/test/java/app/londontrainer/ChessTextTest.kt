package app.londontrainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Replays every line and checks that each explanation is true of its board (2.1 chess audit). */
class ChessTextTest {
    private val rep by lazy { parseRepertoire(File("src/main/assets/openings/london/repertoire.json").readText()) }
    private val nodes get() = rep.nodes

    private class Seen(val id: Int, val before: Position, val black: String?, val blackCaptured: Boolean)

    /** Every node once, with the position before White's move and Black's last move into it. */
    private val visits by lazy {
        val out = ArrayList<Seen>()
        val done = HashSet<Int>()
        fun walk(id: Int, p: Position, black: String?, captured: Boolean) {
            if (!done.add(id)) return
            out += Seen(id, p, black, captured)
            val after = p.play(nodes[id].uci)
            for (r in nodes[id].replies) {
                val to = Position.sq(r.uci, 2)
                val enPassant = after.board[Position.sq(r.uci, 0)] == 'p' && to == after.epSquare
                walk(r.next, after.play(r.uci), r.uci, after.board[to] != '.' || enPassant)
            }
        }
        walk(0, Position.start(), null, false)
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

    @Test fun recapturesFollowACapture() {
        val bad = visits.filter { v ->
            val w = nodes[v.id].why
            (w.startsWith("Recapture") || "traded on" in w) &&
                !(v.blackCaptured && v.black != null && v.black.substring(2, 4) == nodes[v.id].uci.substring(2, 4))
        }
        assertTrue("recapture text after a non-capture at ${bad.map { it.id }.take(10)}", bad.isEmpty())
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
