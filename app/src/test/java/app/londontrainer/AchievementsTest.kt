package app.londontrainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AchievementsTest {
    private fun cards(n: Int, box: Int, from: Int = 0, lapses: Int = 0) = (from until from + n).associate { LONDON_REP.keys.distinct()[it] to Card(box, 0, lapses) }

    private fun days(n: Int) = (1L..n).associateWith { 0 }

    /** The iPhone app has the same list, and its ids are already public. */
    @Test fun theListIsExactlyTheOneBothAppsShare() {
        val expected = listOf(
            "first_line 25 First London", "full_setup 50 The Whole Setup", "clean_line 50 By Heart", "hard_line 75 No Training Wheels",
            "clean_branch 75 No Surprises", "adjust_50 75 Flexible", "recall_50 75 Fifty Positions", "long_term_25 100 It Sticks",
            "comeback 75 Lesson Learned", "ready_50 100 Halfway Ready", "blitz_10 50 Quick Thinking", "blitz_30 100 Second Nature",
            "streak_7 50 A Week of London", "streak_30 100 Habit Formed",
        )
        assertEquals(expected, Achievement.entries.map { "${it.id} ${it.points} ${it.title}" })
        assertEquals(1000, Achievement.entries.sumOf { it.points })
    }

    @Test fun everyOneHasItsGamesIdAndIcon() {
        val xml = File("src/main/res/values/games.xml").readText()
        val names = Regex("name=\"(\\w+)\"").findAll(xml).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("game_services_project_id") + Achievement.entries.map { "achievement_${it.id}" } + Leaderboard.entries.map { "leaderboard_${it.id}" }, names)
        assertEquals(Achievement.entries.map { "${it.id}.png" }.toSet(), File("../design/achievements").list()!!.toSet())
    }

    @Test fun nothingIsEarnedByOpeningTheApp() = assertTrue(earned(Progress(), LONDON_REP).isEmpty())

    @Test fun eachIsEarnedAtItsNumberAndNotBefore() {
        fun check(a: Achievement, before: Progress, at: Progress, rep: Repertoire? = null) {
            assertFalse("$a too early", a in earned(before, rep))
            assertTrue("$a missing", a in earned(at, rep))
        }
        check(Achievement.FirstLine, Progress(), Progress(counts = mapOf("a" to Count(1, 0))))
        check(Achievement.CleanLine, Progress(counts = mapOf("a" to Count(9, 0))), Progress(counts = mapOf("a" to Count(9, 1))))
        check(Achievement.Recall50, Progress(cards(49, 1) + cards(50, 0, from = 49) + ("not in the tree" to Card(1, 0))), Progress(cards(50, 1)), LONDON_REP)
        check(Achievement.LongTerm25, Progress(cards(24, MasteredBox) + cards(50, MasteredBox - 1, from = 24)), Progress(cards(25, MasteredBox)), LONDON_REP)
        check(Achievement.Comeback, Progress(cards(1, MasteredBox) + cards(1, MasteredBox - 1, 1, 1)), Progress(cards(1, MasteredBox, lapses = 1)))
        check(Achievement.Blitz10, Progress(blitzBest = 9), Progress(blitzBest = 10))
        check(Achievement.Blitz30, Progress(blitzBest = 29), Progress(blitzBest = 30))
        check(Achievement.Streak7, Progress(days = days(6) + (50L to 0)), Progress(days = days(7) + (50L to 0)))
        check(Achievement.Streak30, Progress(days = days(29)), Progress(days = days(30)))
        check(Achievement.Adjust50, Progress(counts = mapOf("a" to Count(adjustments = 49))), Progress(counts = mapOf("a" to Count(adjustments = 30), "b" to Count(adjustments = 20))))
        check(Achievement.Ready50, Progress(mapOf(LONDON_REP.keys[0] to Card(1, 0))), Progress(LONDON_REP.keys.associateWith { Card(1, 0) }), LONDON_REP)
    }

    @Test fun whatNeedsTheTreeWaitsForIt() {
        val all = Progress(LONDON_REP.keys.associateWith { Card(1, 0) })
        assertTrue(earned(all).isEmpty())
        assertEquals(setOf(Achievement.Ready50, Achievement.Recall50), earned(all, LONDON_REP))
    }

    @Test fun aStreakBadgeSurvivesLosingTheStreak() {
        val memory = Memory()
        for (day in 100L..106L) memory.grade("k", Grade.Clean, day, Gain(day, 10, practice = true))
        assertTrue("a:streak_7" in memory.progress.badges)
        memory.grade("k", Grade.Clean, 200, Gain(200, 10, practice = true))
        assertEquals(1, memory.progress.streakOn(200))
        assertTrue(Achievement.Streak7 in earned(memory.progress))
    }
}
