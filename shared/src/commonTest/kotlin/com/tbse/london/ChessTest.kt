package com.tbse.london

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class ChessTest {
    private fun perft(p: Position, depth: Int): Long =
        if (depth == 0) 1 else p.legalMoves().sumOf { perft(p.play(it), depth - 1) }

    @Test fun perftStart() = assertEquals(197281L, perft(Position.start(), 4))

    @Test fun perftKiwipete() = assertEquals(
        97862L,
        perft(Position.fromFen("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1"), 3),
    )

    @Test fun perftEnPassantAndPromotion() = assertEquals(
        43238L,
        perft(Position.fromFen("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1"), 4),
    )

    private fun diff(fen: String, move: String) = Position.fromFen(fen).let { diffBoards(it.board, it.play(move).board) }

    @Test fun diffCapture() = assertEquals(
        listOf(Position.sq("e4", 0) to Position.sq("d5", 0)) to listOf(Position.sq("d5", 0)),
        diff("4k3/8/8/3p4/4P3/8/8/4K3 w - - 0 1", "e4d5"),
    )

    @Test fun diffCastlingMovesBothPieces() = assertEquals(
        setOf(Position.sq("e1", 0) to Position.sq("g1", 0), Position.sq("h1", 0) to Position.sq("f1", 0)),
        diff("4k3/8/8/8/8/8/8/4K2R w K - 0 1", "e1g1").first.toSet(),
    )

    @Test fun diffEnPassantRemovesThePawnBeside() = assertEquals(
        listOf(Position.sq("d5", 0) to Position.sq("e6", 0)) to listOf(Position.sq("e5", 0)),
        diff("4k3/8/8/3Pp3/8/8/8/4K3 w - e6 0 1", "d5e6"),
    )

    @Test fun positionKeysAreStableAndDistinct() {
        // A saved player's progress depends on this exact value never changing.
        assertEquals(Position.start().key(), Position.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1").key())
        assertNotEquals(Position.start().key(), Position.start().play("d2d4").key())
    }

    @Test fun unusableEnPassantDoesNotSplitProgress() {
        val afterD4 = Position.start().play("d2d4")
        assertEquals(afterD4.key(), Position(afterD4.board, afterD4.whiteToMove, afterD4.castling, -1).key())
        val available = Position.fromFen("4k3/8/8/3Pp3/8/8/8/4K3 w - e6 0 1")
        assertNotEquals(available.key(), Position(available.board, true, "", -1).key())
        val pinned = Position.fromFen("k3r3/8/8/3pP3/8/8/8/4K3 w - d6 0 1")
        assertEquals(pinned.key(), Position(pinned.board, true, "", -1).key())
    }
}
