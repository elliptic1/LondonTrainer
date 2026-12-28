package app.londontrainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestsTest {
    @Test fun theDayDecidesTheQuestsTheSameOnEveryPhone() {
        val recall15 = "Play 15 moves from memory"
        val adjust = "Answer 5 of Black’s surprises from memory"
        val recall25 = "Play 25 moves from memory"
        val lines = "Finish 2 lines"
        val clean = "Finish a line with no hints or mistakes"
        val branch = "Finish a Branch Drill"
        val blitz = "Survive 15 Blitz moves"
        val expected = listOf(
            listOf(recall15, lines, branch), listOf(adjust, clean, branch), listOf(recall25, lines, blitz),
            listOf(recall15, clean, blitz), listOf(adjust, lines, branch), listOf(recall25, clean, branch),
        )
        expected.forEachIndexed { day, titles -> assertEquals("day $day", titles, dailyQuests(day.toLong()).map { it.title }) }
        for (day in 20000L..20024L) assertEquals(dailyQuests(day).map { it.id }, dailyQuests(day + 12).map { it.id })
        assertEquals("days before 1970 are only a wrong clock, but shouldn't crash", 3, dailyQuests(-1).size)
    }

    @Test fun eachQuestCountsItsOwnThing() {
        val goals = (0L..11L).flatMap(::dailyQuests).associateBy { it.id }
        fun done(id: String, tally: Tally) = goals.getValue(id).let { it.done(tally) >= it.goal }
        val cases = mapOf(
            "recall_15" to (Tally(recalled = 14) to Tally(recalled = 15)),
            "recall_25" to (Tally(recalled = 24) to Tally(recalled = 25)),
            "adjust_5" to (Tally(recalled = 30, adjustments = 4) to Tally(adjustments = 5)),
            "lines_2" to (Tally(lines = 1, cleanLines = 1) to Tally(lines = 2)),
            "clean_line" to (Tally(lines = 9) to Tally(cleanLines = 1)),
            "branch_drill" to (Tally(adjustments = 9) to Tally(branches = 1)),
            "blitz_15" to (Tally(blitzMoves = 14) to Tally(blitzMoves = 15)),
        )
        assertEquals(cases.keys, goals.keys)
        for ((id, tallies) in cases) {
            assertFalse(id, done(id, tallies.first))
            assertTrue(id, done(id, tallies.second))
        }
    }

    @Test fun aQuestPaysOnceHoweverMuchMoreIsDone() {
        val memory = Memory()
        memory.earn(Gain(0, 0, Tally(recalled = 14)))
        val before = totalXp(memory.progress)
        memory.earn(Gain(0, 0, Tally(recalled = 1)))
        assertEquals(before + 40, totalXp(memory.progress))
        memory.earn(Gain(0, 0, Tally(recalled = 100)))
        assertEquals(before + 40, totalXp(memory.progress))
    }

    @Test fun blitzMovesAddUpOverTheDaysRuns() {
        val memory = Memory()
        memory.blitzDone(8, newBest = false, today = 2)
        assertFalse(memory.progress.questDone(2, 2))
        memory.blitzDone(7, newBest = false, today = 2)
        assertTrue(memory.progress.questDone(2, 2))
        assertEquals(0, memory.progress.tallyOn(2).recalled)
    }

    @Test fun milestonesAreExactlyTheOnesBothAppsShare() {
        val expected = listOf(
            "Know 10 positions from memory 100", "Know 50 positions from memory 200", "Know 150 positions from memory 400", "Know 400 positions from memory 800",
            "Make 10 positions long-term 150", "Make 50 positions long-term 300", "Make 200 positions long-term 800",
            "Finish 10 lines 100", "Finish 50 lines 250", "Finish 200 lines 600",
            "Answer 50 of Black’s surprises from memory 200", "Answer 250 of Black’s surprises from memory 500",
            "Survive 15 moves in one Blitz run 100", "Survive 40 moves in one Blitz run 300",
            "Practice on 7 days 100", "Practice on 30 days 300", "Practice on 100 days 800",
        )
        assertEquals(expected, Milestones.map { "${it.title} ${it.reward}" })
        assertEquals(
            listOf("recall-10", "recall-50", "recall-150", "recall-400", "long-10", "long-50", "long-200", "lines-10", "lines-50", "lines-200", "adjust-50", "adjust-250", "blitz-15", "blitz-40", "days-7", "days-30", "days-100"),
            Milestones.map { it.id },
        )
    }

    @Test fun milestonesAreReachedAtTheirNumberAndKept() {
        fun badges(p: Progress, rep: Repertoire? = null) = p.settled(rep).badges.filter { !it.startsWith("a:") }.toSet()
        fun cards(n: Int, box: Int) = LONDON_REP.keys.distinct().take(n).associateWith { Card(box, 0) }
        assertEquals(emptySet<String>(), badges(Progress(cards(9, 1) + ("elsewhere" to Card(1, 0))), LONDON_REP))
        assertEquals(setOf("recall-10"), badges(Progress(cards(10, 1)), LONDON_REP))
        assertEquals(setOf("recall-10", "long-10"), badges(Progress(cards(10, MasteredBox)), LONDON_REP))
        assertEquals(setOf("lines-10", "lines-50"), badges(Progress(counts = mapOf("a" to Count(30), "b" to Count(20)))))
        assertEquals(setOf("blitz-15"), badges(Progress(blitzBest = 39)))
        assertEquals("days needn't be in a row", setOf("days-7"), badges(Progress(days = (0L until 7).associate { it * 3 to 0 })))
        assertEquals(setOf("adjust-50"), badges(Progress(counts = mapOf("a" to Count(adjustments = 50)))))

        val memory = Memory(cards(10, 1))
        val key = LONDON_REP.keys[0]
        memory.settle(LONDON_REP, quietly = false)
        val xp = totalXp(memory.progress)
        assertEquals(100L, xp)
        memory.grade(key, Grade.Missed, 100)
        assertEquals(9, memory.progress.known(LONDON_REP))
        memory.settle(LONDON_REP, quietly = false)
        assertTrue("recall-10" in memory.progress.badges)
        assertEquals(xp, totalXp(memory.progress))
    }
}
