package app.londontrainer

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OpeningTest {
    @Test fun registryUsesLondonAsFallbackAndOnlyOffersFinishedOpeningsInRelease() {
        val sides = mapOf(
            "london" to Side.White,
            "french" to Side.Black,
            "sicilian-dragon" to Side.Black,
            "caro-kann" to Side.Black,
            "kings-indian" to Side.Black,
            "italian" to Side.White,
            "queens-gambit-declined" to Side.Black,
        )
        assertEquals(sides, OPENINGS.all.associate { it.id to it.side })
        assertEquals(LondonId, OPENINGS.default.id)
        val preview = OPENINGS.offered(withIncomplete = true)
        val release = OPENINGS.offered(withIncomplete = false)
        assertEquals(OPENINGS.all, preview)
        assertEquals(OPENINGS.all.filter { it.complete }, release)
        assertEquals(LONDON, OPENINGS.choose(null, release))
        assertEquals(LONDON, OPENINGS.choose("unknown", release))
        assertEquals("french", OPENINGS.choose("french", preview).id)
        OPENINGS.all.filterNot { it.complete }.forEach { assertEquals(LONDON, OPENINGS.choose(it.id, release)) }
    }

    @Test fun boardOrientationAndBlackDrillStartOnTheCorrectSide() {
        for (opening in OPENINGS.all) {
            val flipped = opening.side.boardFlipped
            assertEquals(Position.sq(if (flipped) "h8" else "a1", 0), squareOnScreen(0, 7, flipped))
            assertEquals(Position.sq(if (flipped) "a1" else "h8", 0), squareOnScreen(7, 0, flipped))
        }

        val french = OPENINGS.byId("french")!!
        val rep = OPENINGS.tree(french)
        val memory = Memory()
        val drill = Drill(Course(french, rep, memory), Session.Line(prefix = listOf("e2e4")), false, 100)
        assertEquals(Phase.Black, drill.phase)
        assertTrue(drill.shown.whiteToMove)
        assertTrue(drill.steps.isEmpty())
        assertFalse(drill.tryMove("e7e6"))
        drill.blackMoves()
        assertEquals(Phase.Yours, drill.phase)
        assertFalse(drill.shown.whiteToMove)
        assertEquals("e2e4", drill.steps.single().ply.uci)
        assertEquals("e2e4", explorePlies(rep, listOf("e2e4")).single().uci)
        assertTrue(drill.tryMove(drill.node.uci))
        while (drill.phase != Phase.Done) {
            assertEquals(Phase.Black, drill.phase)
            drill.blackMoves()
            assertTrue(drill.tryMove(drill.node.uci))
        }
        assertEquals(1, memory.lines)
        assertEquals(1, memory.cleanLines)
    }

    @Test fun everyOpeningReplaysLegallyWithTheAppChessEngine() {
        for (opening in OPENINGS.all) {
            val raw = JSONObject(asset(opening.tree))
            if (opening.id != LondonId || raw.has("format")) assertEquals(OpeningFormat, raw.getInt("format"))
            val rep = OPENINGS.tree(opening)
            val positions = arrayOfNulls<Position>(rep.nodes.size)
            val white = opening.side == Side.White
            if (white) {
                assertFalse(raw.has("first"))
                positions[0] = Position.start()
            } else {
                assertTrue(rep.first.isNotEmpty())
                assertEquals(rep.first.size, rep.first.map { it.uci }.toSet().size)
                rep.first.forEach { reply ->
                    assertTrue(reply.weight > 0)
                    assertNull(positions[reply.next])
                    positions[reply.next] = play(Position.start(), reply.uci, "${opening.id} first move")
                }
            }
            // Every edge is played, including edges into a node reached along another path.
            rep.nodes.forEachIndexed { id, node ->
                val where = "${opening.id} node $id"
                val board = requireNotNull(positions[id]) { "$where unreachable" }
                assertEquals(where, white, board.whiteToMove)
                assertEquals(where, rep.keys[id], board.key())
                assertTrue(where, node.tag.isNotBlank())
                assertTrue(where, node.san.isNotBlank() && node.why.isNotBlank())
                val after = play(board, node.uci, where)
                val legal = board.legalMoves()
                node.alternatives.forEach { assertTrue("$where alternative $it", it != node.uci && it in legal) }
                node.rejected.forEach { (uci, rejection) ->
                    assertTrue("$where rejected $uci", uci != node.uci && uci in legal && rejection.loss > 0)
                    assertEquals(where, rejection.uci == null, rejection.san == null)
                    rejection.uci?.let { play(board.play(uci), it, "$where punishment") }
                }
                node.threat?.let {
                    assertTrue(where, it.san.isNotBlank())
                    play(Position(board.board, !white, board.castling, -1), it.uci, "$where threat")
                }
                assertEquals(where, node.replies.size, node.replies.map { it.uci }.toSet().size)
                node.replies.forEach { reply ->
                    assertTrue(where, reply.weight > 0 && reply.next in id + 1 until rep.nodes.size && reply.san.isNotBlank())
                    val target = play(after, reply.uci, "$where reply")
                    val existing = positions[reply.next]
                    if (existing == null) positions[reply.next] = target
                    else assertEquals("$where transposition", existing.key(), target.key())
                }
            }
            for (group in rep.groups) {
                assertTrue(group.name.isNotBlank() && group.blurb.isNotBlank())
                rep.entry(group.prefix)
            }
            if (opening.guide.line.isNotEmpty()) {
                var board = Position.start()
                val plan = mutableListOf<String>()
                for (move in opening.guide.line) {
                    if (board.whiteToMove == white) {
                        val setup = opening.plan.first { it.uci == move }
                        assertEquals(setup.piece, board.board[Position.sq(move, 0)])
                        plan += move
                    }
                    board = play(board, move, "${opening.id} guide")
                }
                assertEquals(opening.plan.map { it.uci }, plan)
            } else {
                assertEquals("Only London uses the original setup-only diagram", LondonId, opening.id)
            }
            opening.guide.traps.forEach { trap ->
                trap.line.fold(Position.start()) { board, ply ->
                    assertTrue(ply.san.isNotBlank())
                    play(board, ply.uci, "${opening.id} trap ${trap.title}")
                }
            }
        }
    }

    private fun play(position: Position, uci: String, where: String): Position {
        assertTrue("$where: illegal $uci", uci in position.legalMoves())
        return position.play(uci)
    }
}
