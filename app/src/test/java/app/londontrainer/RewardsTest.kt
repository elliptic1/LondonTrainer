package app.londontrainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RewardsTest {
    private val london = Memory(Progress().settled(), "a")
    private val french = Memory(Progress(), "a")
    private val reported = mutableListOf<Reward>()
    private var trees = mapOf(LondonId to LONDON_REP)
    private val rewards = Rewards(mapOf(LondonId to london, "french" to french), { trees }) { reported += it }

    @Test fun newsWaitsForTheSessionToEndAndIsToldOnce() {
        rewards.begin()
        london.blitz(10)
        assertNull("the clock may be running", rewards.banner)
        london.blitzDone(10, newBest = true, today = 100)
        assertNull(rewards.banner)
        assertTrue(rewards.finish(LondonId))
        assertEquals("Achievement: Quick Thinking", rewards.banner!!.title)
        assertEquals(10L * 5 + 25 + 10, rewards.gained)
        rewards.dismiss()
        assertFalse(rewards.finish(LondonId))
        assertNull(rewards.banner)
        assertEquals(listOf(Achievement.Blitz10), reported.filterIsInstance<Reward.Unlocked>().map { it.achievement })
    }

    @Test fun theLevelCountsEveryOpeningAndComesFirst() {
        london.earn(Gain(100, 60))
        french.earn(Gain(100, 60))
        assertEquals(120L, rewards.xp)
        assertTrue(rewards.finish("french"))
        assertEquals("Level 2: Pawn", rewards.banner!!.title)
        assertEquals(listOf(2), reported.filterIsInstance<Reward.LevelUp>().map { it.level })
    }

    @Test fun mergesAndCatchingUpAreQuiet() {
        val other = Memory(Progress(LONDON_REP.keys.associateWith { Card(MasteredBox, 0, 1) }, counts = mapOf("b" to Count(200, 50, adjustments = 250)), days = (1L..30L).associateWith { 0 }, blitzBest = 40), "b")
        london.merge(other.progress)
        rewards.catchUp()
        assertTrue(earned(london.progress).size >= 11)
        assertTrue("a:ready_50" in london.progress.badges)
        assertFalse(rewards.finish(LondonId))
        assertTrue(reported.isEmpty())
        assertEquals(0L, rewards.gained)
        london.earn(Gain(300, 1))
        assertTrue("nothing old is announced later either", reported.none { it is Reward.Unlocked || it is Reward.QuestDone })
    }

    @Test fun whatNeedsTheTreeIsAnnouncedWhenTheSessionEnds() {
        trees = emptyMap()
        LONDON_REP.keys.distinct().take(50).forEach { london.grade(it, Grade.Clean, 100) }
        rewards.finish(LondonId)
        assertTrue(london.progress.badges.isEmpty())
        trees = mapOf(LondonId to LONDON_REP)
        assertTrue(rewards.finish(LondonId))
        assertEquals(setOf("a:recall_50", "recall-10", "recall-50"), london.progress.badges)
        assertEquals("milestones pay, achievements don't", 300L, rewards.gained)
    }

    @Test fun achievementsAndLeaderboardsAreLondonsOnly() {
        french.blitz(50)
        french.earn(Gain(100, 9000))
        assertTrue(reported.none { it is Reward.Unlocked })
        assertEquals(mapOf(Leaderboard.BlitzBest to 0L, Leaderboard.TotalXp to 0L), leaderboardScores(london.progress))
    }

    @Test fun oneBannerCoversEverything() {
        val news = listOf(
            Reward.QuestDone("lines_2", "daily", "Finish 2 lines"), Reward.LevelUp(4), Reward.LevelUp(5),
            Reward.Unlocked(Achievement.FirstLine), Reward.Unlocked(Achievement.CleanLine), Reward.QuestDone("m", "milestone", "Finish 10 lines"),
        )
        val banner = bannerFor(news)
        assertEquals("Level 5: Knight", banner.title)
        assertEquals("Achievement: First London\nAchievement: By Heart\nand 2 more", banner.text)
    }

    @Test fun playGamesIsOffUntilItsIdsAreReal() {
        for (id in listOf("", " ", "YOUR_ID", "123abc", "１２３")) assertFalse(id, isProjectId(id))
        assertTrue(isProjectId("123456789012"))
        for (id in listOf("", " ", "YOUR_ID", "YOUR_ACHIEVEMENT_ID", "TODO")) assertFalse(id, isGameId(id))
        assertTrue(isGameId("CgkI2Pz_x5oEEAIQAQ"))
    }

    @Test fun everySessionHasItsOwnModeInAnalytics() {
        assertEquals(listOf("line", "review", "branch"), listOf(Session.Line(), Session.Review(emptyList()), Session.Branch(emptyList())).map { it.mode })
        assertEquals("blitz", BlitzMode)
    }

    @Test fun aSyncDuringASessionDoesntSwallowItsNews() {
        val prefs = fakePrefs(mutableMapOf())
        val local = LocalSave(mapOf(LondonId to london), Settings(prefs), prefs, rewards::beforeMerge, rewards::catchUp)
        val keys = LONDON_REP.keys.distinct()
        rewards.begin()
        keys.take(10).forEach { london.grade(it, Grade.Clean, 100) }
        local.merge(SaveFile(mapOf(LondonId to Progress(keys.take(60).associateWith { Card(1, 101) }))))
        assertNull(rewards.banner)
        assertTrue(rewards.finish(LondonId))
        assertEquals("only what was earned here", listOf("recall-10"), reported.filterIsInstance<Reward.QuestDone>().map { it.id })
        assertEquals(100L, rewards.gained)
        assertTrue("recall-50" in london.progress.badges)
    }

    @Test fun aSyncBetweenSessionsStaysQuietAboutOldProgress() {
        LONDON_REP.keys.distinct().take(10).forEach { london.grade(it, Grade.Clean, 100) }
        rewards.beforeMerge()
        rewards.catchUp()
        assertFalse(rewards.finish(LondonId))
        assertTrue("recall-10" in london.progress.badges)
    }
}
