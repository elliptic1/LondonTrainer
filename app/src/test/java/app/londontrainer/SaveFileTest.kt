package app.londontrainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SaveFileTest {
    private fun decoded(bytes: ByteArray) = (decodeSave(bytes) as Decoded.Ok).save

    private fun some(rng: Random) = Progress(
        cards = List(rng.nextInt(6)) { "k${rng.nextInt(8)}" to Card(rng.nextInt(7), rng.nextLong(90, 110), rng.nextInt(3)) }.toMap(),
        streak = rng.nextInt(6),
        lastDay = if (rng.nextInt(5) == 0) Long.MIN_VALUE else rng.nextLong(95, 105),
        counts = List(rng.nextInt(3)) { "d${rng.nextInt(3)}" to Count(rng.nextInt(9), rng.nextInt(9), rng.nextLong(500), rng.nextInt(9), rng.nextInt(9), rng.nextInt(9), rng.nextInt(9)) }.toMap(),
        resets = List(rng.nextInt(4)) { "d${rng.nextInt(3)}${listOf("", "~1", "~2").random(rng)}" to rng.nextLong(4) }.toMap(),
        blitzBest = rng.nextInt(40),
        badges = List(rng.nextInt(5)) { listOf("a:streak_7", "lines-10", "days-7", "from-the-future").random(rng) }.toSet(),
        days = List(rng.nextInt(9)) { rng.nextLong(95, 110) to rng.nextInt(8) }.toMap(),
        tallies = List(rng.nextInt(6)) { rng.nextLong(98, 104) to List(1 + rng.nextInt(3)) { "d${rng.nextInt(3)}" to tally(rng) }.toMap() }.toMap().latest(),
    )

    private fun tally(rng: Random) = Tally(rng.nextInt(9), rng.nextInt(9), rng.nextInt(9), rng.nextInt(9), rng.nextInt(9), rng.nextInt(9))

    @Test fun reviewingOnlyEverMovesACardUpTheMergeOrder() {
        val today = 100L
        for (grade in Grade.entries) {
            for (box in 0..6) for (due in today - 3..today + 95) for (lapses in 0..2) {
                val card = Card(box, due, lapses)
                val next = review(card, grade, today)
                assertTrue("$grade $card -> $next", CardOrder.compare(next, card) >= 0)
                if (next != card) assertTrue(CardOrder.compare(next, card) > 0)
            }
        }
    }

    @Test fun mergingTwiceOrTheOtherWayRoundChangesNothing() {
        val rng = Random(1)
        repeat(5000) {
            val a = some(rng)
            val b = some(rng)
            val merged = a.merge(b)
            assertEquals(a, a.merge(a))
            assertEquals("$a\n$b", merged, b.merge(a))
            assertEquals("$a\n$b", merged, merged.merge(a))
            assertEquals("$a\n$b", merged, merged.merge(b))
            if (a.resets.isEmpty() && b.resets.isEmpty()) assertTrue("$a\n$b", totalXp(merged) >= maxOf(totalXp(a), totalXp(b)))
            assertEquals(merged, decoded(encodeSave(SaveFile(mapOf("x" to merged)))).openings["x"])
        }
        // Without resets the order of three phones doesn't matter either.
        repeat(2000) {
            val (a, b, c) = List(3) { some(rng).copy(resets = emptyMap(), streak = 0, lastDay = Long.MIN_VALUE) }
            assertEquals(a.merge(b).merge(c), a.merge(b.merge(c)))
        }
        repeat(1000) {
            val a = SaveFile(mapOf("x" to some(rng), "y" to some(rng)), SavedSettings(board = 1, at = 1))
            val b = SaveFile(mapOf("y" to some(rng), "z" to some(rng)), SavedSettings(board = 2, at = 2))
            val merged = a.merge(b)
            assertEquals(merged, b.merge(a))
            assertEquals(merged, merged.merge(a))
            assertEquals(2, merged.settings.board)
        }
    }

    @Test fun theCardThatHasSeenMoreWins() {
        val a = Progress(mapOf("missed" to Card(0, 100, 1), "ahead" to Card(3, 120), "mine" to Card(1, 101)))
        val b = Progress(mapOf("missed" to Card(6, 190), "ahead" to Card(3, 110), "theirs" to Card(2, 103)))
        assertEquals(
            mapOf("missed" to Card(0, 100, 1), "ahead" to Card(3, 120), "mine" to Card(1, 101), "theirs" to Card(2, 103)),
            a.merge(b).cards,
        )
    }

    private fun streak(a: Pair<Int, Long>, b: Pair<Int, Long>): Pair<Int, Long> {
        val merged = Progress(streak = a.first, lastDay = a.second).merge(Progress(streak = b.first, lastDay = b.second))
        assertEquals(merged, Progress(streak = b.first, lastDay = b.second).merge(Progress(streak = a.first, lastDay = a.second)))
        return merged.streak to merged.lastDay
    }

    @Test fun streaksThatTouchJoinAndOtherwiseTheLaterOneIsCurrent() {
        assertEquals(8 to 107L, streak(5 to 104L, 5 to 107L)) // 100-104 and 103-107
        assertEquals(5 to 104L, streak(3 to 102L, 2 to 104L)) // 100-102 and 103-104
        assertEquals(1 to 104L, streak(3 to 102L, 1 to 104L)) // 103 was skipped
        assertEquals(9 to 104L, streak(9 to 104L, 2 to 103L)) // one inside the other
        assertEquals(4 to 104L, streak(4 to 104L, 0 to Long.MIN_VALUE))
        assertEquals(0 to Long.MIN_VALUE, streak(0 to Long.MIN_VALUE, 0 to Long.MIN_VALUE))
        assertEquals(1 to Long.MAX_VALUE, streak(1 to Long.MAX_VALUE, 1 to Long.MIN_VALUE)) // nonsense, but no overflow
    }

    @Test fun eachPhoneCountsItsOwnLines() {
        val shared = Progress(counts = mapOf(LegacyDevice to Count(17, 9)))
        val a = Memory(shared, "a")
        val b = Memory(shared, "b") // restored from the same backup
        repeat(3) { a.lineDone(clean = true) }
        repeat(2) { b.lineDone(clean = false) }
        a.merge(b.progress)
        b.merge(a.progress)
        assertEquals(a.progress, b.progress)
        assertEquals(22, a.lines)
        assertEquals(12, a.cleanLines)
        a.lineDone(clean = false)
        b.merge(a.progress)
        b.merge(a.progress)
        assertEquals(23, b.lines)
    }

    @Test fun aResetReachesOtherPhonesAndLearningGoesOnFromThere() {
        val a = Memory(Progress(mapOf("k" to Card(4, 120)), 5, 100, mapOf("a" to Count(3, 1)), resets = mapOf("a" to 0)), "a")
        val b = Memory(Progress(), "b")
        b.merge(a.progress)
        a.merge(b.progress)
        a.reset(now = 1000)
        b.grade("k", Grade.Missed, 100)
        b.merge(a.progress)
        assertEquals("both count under new ids from here", Progress(resets = mapOf("a" to 1000, "b" to 1000, "a~1000" to 0, "b~1000" to 0)), b.progress)
        b.grade("k", Grade.Clean, 100)
        a.merge(b.progress)
        assertEquals(1, a.cards.getValue("k").box)
        a.reset(now = 10) // the clock went back: still newer than what it clears
        assertEquals(mapOf("a" to 1001L, "b" to 1001L, "a~1000" to 1001L, "b~1000" to 1001L, "a~1001" to 0L), a.progress.resets)
    }

    @Test fun aResetClearsOnlyThePhonesItCovered() {
        val old = Progress(mapOf("k" to Card(4, 120)), resets = mapOf("a" to 0))
        val reset = Progress(mapOf("new" to Card(1, 101)), resets = mapOf("b" to 1000))
        for (merged in listOf(old.merge(reset), reset.merge(old))) {
            assertEquals("the reset never knew about phone a", setOf("k", "new"), merged.cards.keys)
            assertEquals(mapOf("a" to 0L, "b" to 1000L), merged.resets)
        }
        val knowing = reset.copy(resets = mapOf("a" to 1000, "b" to 1000))
        assertEquals(knowing, old.merge(knowing))
        assertEquals(knowing, knowing.merge(old))
    }

    @Test fun practicingInAnEarlierTimezoneKeepsAStreakFromALaterOne() {
        val memory = Memory(Progress(streak = 10, lastDay = 101))
        memory.grade("k", Grade.Clean, 100)
        assertEquals(10 to 101L, memory.streak to memory.lastDay)
        memory.grade("k", Grade.Missed, 102)
        assertEquals(11, memory.streak)
    }

    @Test fun aSaveSurvivesEncodingIncludingOpeningsThisVersionDoesNotKnow() {
        val save = SaveFile(
            mapOf(
                LondonId to Progress(mapOf("ab12" to Card(4, 20500, 2)), 12, 20484, mapOf(LegacyDevice to Count(17, 9), "a-b" to Count(1, 0, 340, 12, 3, 1, 30)), mapOf(LegacyDevice to 0, "a-b" to 1766600000000)),
                "from-the-future" to Progress(mapOf("cd34" to Card(1, 20485))),
                "untouched" to Progress(),
            ),
            SavedSettings(sound = false, teach = false, board = 2, at = 1766600000001, hard = true),
        )
        assertEquals(save, decoded(encodeSave(save)))
        val merged = save.merge(SaveFile(mapOf(LondonId to Progress(resets = mapOf(LegacyDevice to 1766600000002, "a-b" to 1766600000002)))))
        assertEquals(save.openings["from-the-future"], decoded(encodeSave(merged)).openings["from-the-future"])
    }

    @Test fun aSaveWithoutTheNewerFieldsReadsAsNoneOfThem() {
        val old = """{"format":1,"openings":{"london":{"cards":"k:1:101:0","counts":"a:2:1","resets":"a:0","streak":3,"lastDay":100}},"settings":{"sound":true,"teach":false,"board":1,"at":5}}"""
        val save = decoded(old.toByteArray())
        assertEquals(Progress(mapOf("k" to Card(1, 101)), 3, 100, mapOf("a" to Count(2, 1)), mapOf("a" to 0)), save.openings[LondonId])
        assertEquals(SavedSettings(teach = false, board = 1, at = 5, hard = false), save.settings)
        val bad = decodeSave(old.replace("\"streak\":3", "\"streak\":3,\"tallies\":\"100:a:1:2\"").toByteArray())
        assertSame("a day this can't read is never overwritten", Decoded.Unreadable, bad)
    }

    @Test fun phonesInDifferentTimezonesKeepBothDays() {
        val tokyo = Memory(Progress(), "tokyo")
        val boston = Memory(Progress(), "boston")
        boston.earn(Gain(100, 10, Tally(recalled = 9), practice = true))
        tokyo.earn(Gain(101, 10, Tally(recalled = 4)))
        boston.merge(tokyo.progress)
        assertEquals(9, boston.progress.tallyOn(100).recalled)
        boston.earn(Gain(100, 10, Tally(recalled = 1)))
        tokyo.merge(boston.progress)
        assertEquals(10, tokyo.progress.tallyOn(100).recalled)
        assertEquals(4, tokyo.progress.tallyOn(101).recalled)
    }

    @Test fun aDayTallyFromAWrongClockIsLeftOut() {
        val memory = Memory(Progress(), "a")
        memory.earn(Gain(10, 0, Tally(recalled = 1)))
        memory.merge(Progress(blitzBest = 2, tallies = mapOf(9_999L to mapOf("b" to Tally(recalled = 50)), 11L to mapOf("b" to Tally(lines = 1)))), today = 10)
        assertEquals(setOf(10L, 11L), memory.progress.tallies.keys)
        assertEquals(1, memory.progress.tallyOn(10).recalled)
        assertEquals(2, memory.blitzBest)
    }

    @Test fun aResetClearsTheNewFieldsOnEveryPhoneItCovers() {
        val a = Memory(Progress(), "a")
        val b = Memory(Progress(), "b")
        a.blitz(12)
        a.blitzDone(12, newBest = true, today = 100)
        b.merge(a.progress)
        a.merge(b.progress)
        assertTrue(totalXp(b.progress) > 0)
        a.reset(now = 1000)
        b.merge(a.progress)
        assertEquals(Progress(resets = mapOf("a" to 1000, "b" to 1000, "a~1000" to 0, "b~1000" to 0)), b.progress)
        assertEquals(0L, totalXp(b.progress))
        val stranger = Memory(Progress(), "c")
        stranger.blitz(5)
        stranger.merge(a.progress)
        assertEquals("the reset never knew about this phone", 5, stranger.blitzBest)
    }

    @Test fun anEmptySaveIsNewAndAnythingUnreadableIsNotMistakenForOne() {
        assertEquals(SaveFile(), decoded(ByteArray(0)))
        assertSame(Decoded.Newer, decodeSave("""{"format":${SaveFormat + 1},"something":"else"}""".toByteArray()))
        for (bad in listOf(" ", "hello", "{}", "[]", """{"format":0,"openings":{}}""", """{"format":1}""", """{"format":1,"openings":{"london":{}}}""", """{"format":1,"openings":{"london":5}}""")) {
            assertSame(bad, Decoded.Unreadable, decodeSave(bad.toByteArray()))
        }
        val whole = encodeSave(SaveFile(mapOf(LondonId to Progress(mapOf("a" to Card(1, 2))))))
        assertSame(Decoded.Unreadable, decodeSave(whole.copyOf(whole.size / 2)))
    }

    @Test fun ifSettingsChangedAtTheSameMomentThisSideKeepsIts() {
        val mine = SaveFile(settings = SavedSettings(board = 1, at = 5))
        assertEquals(1, mine.merge(SaveFile(settings = SavedSettings(board = 2, at = 5))).settings.board)
    }

    private fun Memory.play(xp: Int) = lineDone(false, Gain(100, xp, Tally(lines = 1, recalled = 2)))

    @Test fun whatIsEarnedAfterAResetAddsToOldProgressThatComesBack() {
        val a = Memory(Progress(), "a")
        a.play(1000)
        val cloud = a.progress
        val c = Memory(Progress(), "c") // joins without a ever hearing of it
        c.merge(cloud)
        c.play(1)
        a.reset(now = 5000)
        a.play(300)
        a.merge(c.progress)
        c.merge(a.progress)
        for (phone in listOf(a, c)) {
            assertEquals(1301L, phone.progress.counts.values.sumOf { it.xp })
            assertEquals(3, phone.lines)
            assertEquals(6, phone.progress.tallyOn(100).recalled)
        }
        assertEquals(a.progress, c.progress)
    }

    @Test fun aPhoneClearedByAnothersResetAlsoCountsAfresh() {
        val a = Memory(Progress(), "a")
        val b = Memory(Progress(), "b")
        b.play(1000)
        a.merge(b.progress)
        val c = Memory(Progress(), "c")
        c.merge(b.progress)
        b.merge(a.progress)
        a.reset(now = 5000)
        b.merge(a.progress)
        assertEquals(0L, totalXp(b.progress))
        b.play(300)
        b.merge(c.progress)
        assertEquals(1300L, b.progress.counts.values.sumOf { it.xp })
        assertEquals(2, b.lines)
    }

    @Test fun aSecondResetCoversAPhoneThatStartedCountingAfresh() {
        val a = Memory(Progress(), "a")
        val b = Memory(Progress(), "b")
        b.play(10)
        a.merge(b.progress)
        b.merge(a.progress)
        a.reset(now = 5000)
        b.merge(a.progress)
        b.play(20)
        val r = Memory(b.progress, "r", b.resetAt) // restored from b's backup
        r.play(1)
        a.reset(now = 6000) // before hearing how b counts now
        b.merge(a.progress)
        assertEquals(0L, totalXp(b.progress))
        a.merge(b.progress)
        assertEquals(0L, totalXp(a.progress))
        // r brings back what b had counted, and b's new moves add to it.
        repeat(5) { b.play(1) }
        b.merge(r.progress)
        r.merge(b.progress)
        for (phone in listOf(b, r)) {
            assertEquals(20L + 1 + 5, phone.progress.counts.values.sumOf { it.xp })
            assertEquals(7, phone.lines)
            assertEquals(14, phone.progress.tallyOn(100).recalled)
        }
    }

    @Test fun movingToAnotherPlayerAndBackAfterAResetKeepsBothAmounts() {
        val a = Memory(Progress(), "a")
        a.play(1000)
        val first = a.progress
        a.reset(now = 5000)
        a.play(300)
        a.detach("x")
        a.merge(Progress(resets = mapOf("other" to 0)))
        a.play(20)
        a.detach("y")
        a.merge(first)
        assertEquals(1320L, a.progress.counts.values.sumOf { it.xp })
        assertEquals(3, a.lines)
        val before = a.progress
        a.reset(now = 1) // a clock that went back must not bring an old counting id back into use
        a.play(7)
        a.merge(before)
        assertEquals(7L, a.progress.counts.values.sumOf { it.xp })
    }
}
