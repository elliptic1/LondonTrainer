package com.tbse.london

import kotlin.test.*

class PlayerTest {
    private val none = Facts(0, 0, 0.0, false)

    @Test fun levelsNeedMoreEachTime() {
        assertEquals(listOf(0L, 100L, 250L, 450L), (1..4).map(::xpForLevel))
        assertEquals(1, levelAt(0))
        assertEquals(1, levelAt(99))
        assertEquals(2, levelAt(100))
        assertEquals(3, levelAt(449))
        for (level in 1..60) assertEquals(level, levelAt(xpForLevel(level)))
    }

    @Test fun recallPaysMoreThanHelpAndTheFirstMoveOfADayPaysTheStreak() {
        val p = Player(PlayerState(), "a")
        assertEquals(Xp.Recalled + Xp.PerStreakDay, p.moved(recalled = true, adjustment = false, today = 10))
        assertEquals(Xp.Helped, p.moved(recalled = false, adjustment = false, today = 10))
        assertEquals(1, p.state.total(Tally.Moves))
        assertEquals(Xp.Recalled + 2 * Xp.PerStreakDay, p.moved(recalled = true, adjustment = true, today = 11))
        assertEquals(1, p.state.total(Tally.Adjustments))
    }

    @Test fun levelUpIsAnnouncedOnceForTheHighestLevel() {
        val p = Player(PlayerState(), "a")
        repeat(30) { p.moved(true, false, 10) }
        val levels = p.news.filter { it.kind == News.Kind.Level }
        assertEquals(listOf("Level ${p.state.level}"), levels.map { it.title })
        p.clearNews()
        assertTrue(p.news.isEmpty())
    }

    @Test fun everyDayHasThreeDifferentQuests() {
        for (day in -5L..40L) assertEquals(3, dailyQuests(day).map { it.tally }.toSet().size)
    }

    @Test fun dailyQuestPaysOnceAndStartsOverTheNextDay() {
        val day = (0L..20L).first { dailyQuests(it)[1].tally == Tally.Lines }
        val p = Player(PlayerState(), "a")
        assertEquals(Xp.Line, p.lineDone(false, false, false, day))
        assertEquals(Xp.Line + Xp.Daily, p.lineDone(false, false, false, day))
        assertEquals(Xp.Line, p.lineDone(false, false, false, day))
        assertEquals(1, p.news.count { it.id == "daily" })
        assertEquals(0, p.state.today(Tally.Lines, day + 1))
        assertEquals(3, p.state.total(Tally.Lines))
    }

    @Test fun milestonesPayOnceAndStayDone() {
        val p = Player(PlayerState(), "a")
        assertEquals(Milestone.Recall10.xp, p.check(Facts(12, 0, 0.0, false), 5))
        assertEquals(0, p.check(Facts(12, 0, 0.0, false), 5))
        p.check(none, 6) // forgetting some later takes nothing back
        assertTrue("recall-10" in p.state.done)
        assertEquals(Milestone.Recall10.xp.toLong(), p.state.xp)
    }

    @Test fun achievementsFollowWhatWasLearned() {
        val p = Player(PlayerState(), "a")
        p.lineDone(clean = true, hard = true, fullSetup = true, today = 1)
        p.cardsDone(10, clean = true, branch = true, today = 1)
        p.blitzDone(30, 1)
        p.check(Facts(50, 25, 0.5, true), 1)
        val open = Achievement.entries.filterNot { p.state.has(it) }
        assertEquals(listOf(Achievement.Adjust50, Achievement.Streak7, Achievement.Streak30), open)
    }

    @Test fun gameCenterLimits() {
        assertTrue(Achievement.entries.all { it.points in 1..100 })
        assertTrue(Achievement.entries.sumOf { it.points } <= 1000)
        assertEquals(Achievement.entries.size, Achievement.entries.map { it.id }.toSet().size)
        assertEquals(Milestone.entries.size, Milestone.entries.map { it.id }.toSet().size)
    }

    @Test fun streakSurvivesUntilADayIsSkipped() {
        val s = PlayerState(days = listOf(1L, 2, 3, 7, 8).associateWith { 0 })
        assertEquals(2, s.streakOn(8))
        assertEquals(2, s.streakOn(9))
        assertEquals(0, s.streakOn(10))
        assertEquals(3, s.bestStreak)
    }

    @Test fun blitzKeepsTheBestAndPaysForANewOne() {
        val p = Player(PlayerState(days = mapOf(1L to 7)), "a") // the day's quests and streak are already paid
        assertEquals(0, p.blitzDone(0, 1))
        assertEquals(5 * Xp.BlitzMove + Xp.BlitzBest, p.blitzDone(5, 1))
        assertEquals(3 * Xp.BlitzMove, p.blitzDone(3, 1))
        assertEquals(5, p.state.blitz)
    }

    @Test fun anUpgradeKeepsTheStreakAndCreditsOldPractice() {
        val old = Memory(mapOf("x" to Card(2, 9), "y" to Card(0, 9)), streak = 4, lastDay = 20, lines = 3, cleanLines = 1)
        val s = seedPlayer(old, "a")
        assertEquals(4, s.streakOn(20))
        assertEquals(3L * Xp.Line + Xp.Clean + Xp.Recalled, s.xp)
        assertEquals(PlayerState(), seedPlayer(Memory(), "a"))
    }
}

class CloudSaveTest {
    private fun state(device: String, xp: Long, day: Long, blitz: Int, vararg done: String) = PlayerState(
        mapOf(device to mapOf(Tally.Xp to xp)), mapOf(day to 1), day, mapOf(device to mapOf(Tally.Moves to 4L)), done.toSet(), blitz,
    )

    private val a = CloudSave(
        setOf("A"), state("phone", 100, 10, 7, "lines-10"),
        mapOf("london" to SavedMemory(mapOf("k" to Card(5, 45), "only-a" to Card(1, 11)), 3, 10, 8, 2)),
        SavedSettings(5, mapOf("hard" to "true")),
    )
    private val b = CloudSave(
        setOf("B"), state("pad", 60, 11, 12, "a:first_line"),
        mapOf("london" to SavedMemory(mapOf("k" to Card(0, 12), "only-b" to Card(2, 14, 1, 9)), 1, 11, 3, 3), "french" to SavedMemory(emptyMap(), 0, 0, 1, 0)),
        SavedSettings(9, mapOf("hard" to "false")),
    )
    private val c = CloudSave(setOf("A"), state("phone", 140, 10, 3), mapOf("london" to SavedMemory(mapOf("k" to Card(0, 11, 1, 11)), 1, 4, 9, 2)), SavedSettings())

    @Test fun mergeKeepsBothSides() {
        val m = a.merge(b)
        assertEquals(setOf("A", "B"), m.ids)
        assertEquals(160, m.player.total(Tally.Xp))
        assertEquals(12, m.player.blitz)
        assertEquals(setOf("lines-10", "a:first_line"), m.player.done)
        assertEquals(2, m.player.streakOn(11))
        val london = m.openings.getValue("london")
        assertEquals(setOf("k", "only-a", "only-b"), london.cards.keys)
        assertEquals(Card(5, 45), london.cards["k"]) // being shown it on the other device proves nothing
        assertEquals(4, london.streak)
        assertEquals(8, london.lines)
        assertTrue("french" in m.openings)
        assertEquals("false", m.settings.values["hard"])
    }

    @Test fun orderAndRepetitionDontMatter() {
        assertEquals(a.merge(b), b.merge(a))
        assertEquals(a.merge(b).merge(c), a.merge(b.merge(c)))
        val m = a.merge(b)
        assertEquals(m, m.merge(a))
        assertEquals(m, m.merge(m))
    }

    @Test fun mergingNeverLosesProgress() {
        for (x in listOf(a, b, c)) for (y in listOf(a, b, c)) {
            val m = x.merge(y)
            assertTrue(m.player.xp >= x.player.xp && m.player.blitz >= x.player.blitz)
            assertTrue(m.player.done.containsAll(x.player.done) && m.player.days.keys.containsAll(x.player.days.keys))
            assertTrue(m.openings.getValue("london").cards.keys.containsAll(x.openings.getValue("london").cards.keys))
        }
    }

    @Test fun aLaterMissCountsButAnOlderSaveNeverUndoesIt() {
        assertEquals(Card(0, 11, 1, 11), a.merge(c).openings.getValue("london").cards["k"])
        // Every answer moves a card up in merge order, so an old copy never beats a newer one.
        var card: Card? = null
        var day = 100L
        for (grade in listOf(Grade.Clean, Grade.Hard, Grade.Clean, Grade.Missed, Grade.Missed, Grade.Clean, Grade.Clean, Grade.Clean, Grade.Clean, Grade.Clean, Grade.Clean, Grade.Clean, Grade.Clean)) {
            val next = review(card, grade, day)
            card?.let { assertTrue(next > it, "$grade: $it to $next") }
            card = next
            day = maxOf(day, next.due)
        }
    }

    @Test fun theSameQuestOnTwoDevicesPaysOnce() {
        val day = PlayerState(days = mapOf(3L to 1))
        assertEquals(Xp.Daily.toLong(), day.merge(day).xp)
    }

    @Test fun savesSurviveTheTrip() {
        val m = a.merge(b)
        assertEquals(m, decodeCloudSave(m.encode()))
        assertEquals(m.player, decodePlayer(encodePlayer(m.player)))
        assertEquals(PlayerState(), decodePlayer(encodePlayer(PlayerState())))
    }

    @Test fun unreadableAndNewerSavesAreLeftAlone() {
        assertNull(decodeCloudSave("nonsense"))
        assertNull(decodeCloudSave("{}"))
        assertNull(decodeCloudSave(a.encode().replace("\"format\":1", "\"format\":2")))
        assertNull(decodePlayer("{"))
    }

    @Test fun cardsFromOlderVersionsStillRead() {
        assertEquals(mapOf("k" to Card(2, 9, 1)), parseCards("k:2:9:1"))
        assertEquals("k:2:9:0", serializeCards(mapOf("k" to Card(2, 9))))
        val missed = mapOf("k" to Card(0, 9, 1, 9))
        assertEquals(missed, parseCards(serializeCards(missed)))
    }

    @Test fun absorbUpdatesLiveProgressAndKeepsAWrongClockOut() {
        var saves = 0
        val memory = Memory(mapOf("k" to Card(1, 5))) { saves++ }
        memory.absorb(SavedMemory(mapOf("k" to Card(0, 5), "j" to Card(3, 9)), 2, 8, 4, 1))
        assertEquals(setOf("k", "j"), memory.cards.keys)
        assertEquals(1, memory.cards.getValue("k").box)
        assertEquals(1, saves)
        memory.absorb(SavedMemory(emptyMap(), 0, Long.MIN_VALUE, 0, 0))
        assertEquals(1, saves)

        val p = Player(PlayerState(), "a")
        p.moved(true, false, 10)
        p.absorb(state("pad", 50, 9_999, 2), 10)
        assertEquals(1, p.state.today(Tally.Moves, 10))
        assertEquals(2, p.state.blitz)
    }

    @Test fun aResetStartsCleanAndLaterXpStillAddsUp() {
        val p = Player(PlayerState(), "old")
        repeat(5) { p.moved(true, false, 1) }
        val cloud = p.state
        p.reset("new")
        assertEquals(PlayerState(), p.state)
        p.moved(true, false, 1)
        val fresh = p.state.total(Tally.Xp)
        assertEquals(cloud.total(Tally.Xp) + fresh, p.state.merge(cloud).total(Tally.Xp))
    }

    @Test fun syncOnlyJoinsSavesItShould() {
        val r = SyncReason.Routine
        val mine = setOf("A")
        assertTrue(maySync(emptySet(), null, r, false)) // first save ever
        assertTrue(maySync(emptySet(), setOf("B"), r, false)) // a new device joins
        assertTrue(maySync(mine, setOf("A", "B"), SyncReason.AccountChange, true)) // back to the known account
        assertTrue(maySync(mine, setOf("B"), SyncReason.ServerChange, false)) // two offline starts meet
        assertFalse(maySync(mine, setOf("B"), SyncReason.AccountChange, false)) // someone else's save
        assertFalse(maySync(mine, setOf("B"), SyncReason.ServerChange, true)) // still someone else's
        assertFalse(maySync(mine, setOf("B"), r, false))
        assertFalse(maySync(mine, null, r, false)) // signed out, or not downloaded yet
    }
}
