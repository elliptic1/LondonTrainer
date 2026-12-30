package com.tbse.london

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressTest {
    private val rep by lazy { parseRepertoire(asset("openings/london/repertoire.json")) }
    private val today = 100L

    @Test fun statsSortPositionsIntoStagesAndIgnoreUnknownKeys() {
        val cards = mapOf(
            rep.keys[0] to Card(0, today),
            rep.keys[1] to Card(2, today + 3),
            rep.keys[2] to Card(MasteredBox, today + 16),
            rep.keys[3] to Card(6, today + 90),
            "not-a-position" to Card(1, today),
        )
        val s = stats(rep, cards, today)
        assertEquals(4, s.seen)
        assertEquals(1, s.toProve)
        assertEquals(1, s.growing)
        assertEquals(2, s.mastered)
    }

    @Test fun theForecastFoldsOverdueIntoTodayAndStopsAtAWeek() {
        val cards = mapOf(
            rep.keys[0] to Card(1, today - 5),
            rep.keys[1] to Card(1, today),
            rep.keys[2] to Card(1, today + 1),
            rep.keys[3] to Card(3, today + 6),
            rep.keys[4] to Card(3, today + 7),
        )
        assertEquals(listOf(2, 1, 0, 0, 0, 0, 1), stats(rep, cards, today).week.toList())
    }

    @Test fun weakSpotsAreMissedPositionsNotYetLongTermShakiestFirst() {
        val cards = mapOf(
            rep.keys[1] to Card(2, today, lapses = 1),
            rep.keys[2] to Card(0, today, lapses = 1),
            rep.keys[3] to Card(0, today, lapses = 4),
            rep.keys[4] to Card(MasteredBox, today + 16, lapses = 5), // stuck now: no longer weak
            rep.keys[5] to Card(0, today), // only taught, never missed
        )
        assertEquals(listOf(3, 2, 1), weakSpots(rep, cards))
        assertEquals(listOf(3), weakSpots(rep, cards, limit = 1))
    }

    @Test fun drillingAWeakSpotEarlyDoesNotPromoteIt() {
        val id = rep.nodes[0].replies.first().next
        val memory = Memory(mapOf(rep.keys[id] to Card(1, today + 1, lapses = 2)))
        val d = Drill(rep, memory, Session.Review(weakSpots(rep, memory.cards), "Weak spots"), true, today)
        assertEquals("Weak spots", d.session.title)
        d.blackMoves()
        assertTrue(d.tryMove(d.node.uci))
        assertEquals(1, memory.cards.getValue(rep.keys[id]).box)
        assertEquals(today + 1, memory.cards.getValue(rep.keys[id]).due)
    }

    @Test fun moveTextNumbersMovesAndTrimsLongLines() {
        val plies = listOf("d4", "d5", "Bf4", "Nf6", "e3").map { Ply("", it, null) }
        assertEquals("1.d4 d5 2.Bf4 Nf6 3.e3", moveText(plies))
        assertEquals("… 2...Nf6 3.e3", moveText(plies, 2))
        assertEquals("… 2.Bf4 Nf6 3.e3", moveText(plies, 3))
        assertEquals("", moveText(emptyList()))
    }

    @Test fun oneLearnedLineShowsWithoutRaisingReadiness() {
        val line = generateSequence(0) { id -> rep.nodes[id].replies.maxByOrNull { it.weight }?.next }.toList()
        val memory = Memory()
        line.forEach { memory.teach(rep.keys[it], 100) }
        assertEquals(0.0, memory.movesKnownFromStart(rep), 1e-9)
        line.forEach { memory.grade(rep.keys[it], Grade.Clean, 100) }
        assertEquals("<1%", percentLabel(memory.readiness(rep)[0]))
        rep.groups.forEach { assertTrue(it.name, memory.groupMovesShare(rep, it.prefix) >= 0.05) }
    }
}
