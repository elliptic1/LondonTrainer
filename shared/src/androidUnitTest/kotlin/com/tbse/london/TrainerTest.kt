package com.tbse.london

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TrainerTest {
    @Test fun legacyKeysUseTheSameStableFormat() {
        val keys = org.json.JSONArray(asset("openings/london/legacy-positions.json"))
        assertEquals(2551, keys.length())
        assertEquals(Position.start().key(), keys.getString(0))
    }

    private val rep by lazy { parseRepertoire(asset("openings/london/repertoire.json")) }
    private val nodes get() = rep.nodes

    /** Every move in the graph is legal, from every path, and every line ends after real moves. */
    @Test fun repertoireIsClosedAndLegal() {
        val seen = HashSet<Int>()
        fun walk(id: Int, p: Position) {
            if (!seen.add(id)) return
            val n = nodes[id]
            val moves = p.legalMoves()
            assertTrue("illegal ${n.uci} at $id", n.uci in moves)
            n.alternatives.forEach { assertTrue("illegal alt $it at $id", it in moves) }
            n.rejected.forEach { (move, refutation) ->
                assertTrue("illegal rejected $move at $id", move in moves)
                refutation.uci?.let { assertTrue("illegal refutation $it at $id", it in p.play(move).legalMoves()) }
            }
            val after = p.play(n.uci)
            for (r in n.replies) {
                assertTrue("illegal reply ${r.uci} at $id", r.uci in after.legalMoves())
                assertTrue("children must follow parents", r.next > id)
                walk(r.next, after.play(r.uci))
            }
        }
        walk(0, Position.start())
        assertEquals("unreachable positions", nodes.size, seen.size)
    }

    @Test fun threatsAreRealBlackMoves() {
        for ((id, n) in nodes.withIndex()) n.threat?.let { t ->
            val p = rep.positionAt(id)
            val flipped = Position(p.board, false, p.castling, -1)
            assertTrue("impossible threat ${t.uci} at $id", t.uci in flipped.legalMoves())
        }
    }

    @Test fun pathLeadsToItsPosition() {
        for (id in nodes.indices step 37) {
            val reached = rep.path(id).fold(Position.start()) { p, ply -> p.play(ply.uci) }
            assertEquals(rep.keys[id], reached.key())
        }
    }

    @Test fun everyGroupExistsInTheGraph() {
        assertTrue(rep.groups.size >= 5)
        rep.groups.forEach { assertTrue(it.name, rep.entry(it.prefix) > 0) }
    }

    /** The guide explains each setup move with the repertoire's own words. */
    @Test fun everySetupMoveHasAnExplanationForTheGuide() =
        PLAN.forEach { (uci, label) -> assertTrue(label, rep.nodes.any { it.uci == uci && it.tag == "plan" && it.why.isNotBlank() }) }

    /** The product promise: lines end with the setup done, not cut off mid-plan. */
    @Test fun nearlyEveryLineFinishesTheSetup() {
        val odds = DoubleArray(nodes.size).also { it[0] = 1.0 }
        var castled = 0.0
        var ended = 0.0
        for ((i, n) in nodes.withIndex()) {
            val total = n.replies.sumOf { it.weight }
            if (total == 0) {
                ended += odds[i]
                if ((n.uci == "e1g1" || n.uci == "e1c1") && rep.positionAt(i).board[4] == 'K') castled += odds[i] // a rook from e1 is not castling
            }
            for (r in n.replies) odds[r.next] += odds[i] * r.weight / total
        }
        assertTrue("only ${castled / ended} of lines castle", castled / ended > 0.9)
    }

    @Test fun explanationsDontTeachTheWrongThing() {
        assertFalse(nodes.any { "leaves Black with doubled pawns" in it.why })
        val filler = nodes.count { it.why.startsWith("The most accurate") || it.why.endsWith("before continuing the plan.") }
        assertTrue("$filler generic explanations", filler < nodes.size / 50)
    }

    @Test fun duePositionsComeBack() {
        val parent = nodes.indices.first { nodes[it].replies.size >= 3 }
        val target = nodes[parent].replies.last()
        val rng = Random(1)
        val samples = 5000
        val hits = (1..samples).count { chooseReply(nodes, nodes[parent], { it == target.next }, { false }, rng) == target }
        val total = nodes[parent].replies.sumOf { it.weight }
        val baseline = target.weight.toDouble() / total
        val expected = target.weight * 20.0 / (total - target.weight + target.weight * 20.0)
        assertEquals("review steering must preserve the relative reply weights", expected, hits.toDouble() / samples, 0.04)
        assertTrue("a rare due line should be more likely than its base frequency", hits.toDouble() / samples > baseline * 2)
    }

    private fun node(uci: String, tag: String = "plan", rejected: Map<String, Refutation> = emptyMap(), alternatives: Set<String> = emptySet()) =
        Node(uci, uci, tag, "", alternatives, rejected, emptyList(), null)

    @Test fun rightIdeaWrongOrderIsntAMistake() {
        assertTrue(judge(node("g1f3"), "c2c3") is Attempt.Close)
        val e3Early = judge(node("c1f4"), "e2e3")
        assertTrue(e3Early is Attempt.Close && "shut your bishop in" in e3Early.text)
    }

    @Test fun unsoundPlanMoveIsPunished() {
        val wrong = judge(node("f4g3", "react", mapOf("e2e3" to Refutation("Nxf4", 120, "h5f4"))), "e2e3")
        assertTrue(wrong is Attempt.Wrong && wrong.punish == "h5f4")
    }

    @Test fun strayMoveIsWrongButHasNothingToPlayOut() {
        val wrong = judge(node("c1f4"), "a2a3")
        assertTrue(wrong is Attempt.Wrong && wrong.punish == null)
    }
}
