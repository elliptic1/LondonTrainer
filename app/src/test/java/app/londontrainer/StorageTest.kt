package app.londontrainer

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class StorageTest {
    private val files = mutableMapOf<String, MutableMap<String, Any?>>()
    private val store = ProgressStore(::prefs, ::asset)
    private val french = OPENINGS.byId("french")!!
    private val today = 100L

    @Test fun upgradingFromTwentyOneKeepsLondonProgressInTheOriginalFile() {
        val old = mutableMapOf<String, Any?>(
            "cards" to "${LONDON_REP.keys[0]}:4:120:2",
            "streak" to 12, "lastDay" to 99L, "lines" to 17, "cleanLines" to 9,
            "migratedV1" to true, "teach" to false,
        )
        files["trainer"] = old.toMutableMap()
        val launchOpening = OPENINGS.choose(prefs("trainer").getString(OpeningKey, null), OPENINGS.offered(true))
        val progress = store.memory(launchOpening, today)
        assertEquals(LONDON, launchOpening)
        assertEquals(old["cards"], progress.serialize())
        assertEquals(12, progress.streak)
        assertEquals(99L, progress.lastDay)
        assertEquals(17, progress.lines)
        assertEquals(9, progress.cleanLines)
        assertEquals("nothing is rewritten just by loading", old, files["trainer"])
        assertEquals(0, progress.blitzBest)
        assertEquals("the streak's own days", (88L..99L).associateWith { 0 }, progress.progress.days)
        assertFalse(Settings(prefs("trainer")).hard)
        progress.grade(LONDON_REP.keys[1], Grade.Clean, today, Gain(today, answerXp(recalled = true), practice = true))
        assertEquals("a longer streak pays more, up to a week", 10L + 70, progress.progress.counts.getValue(LegacyDevice).xp - (17 * 30 + 9 * 20 + 10))
        val upgraded = store.memory(LONDON, today)
        assertEquals(progress.progress, upgraded.progress)
        assertEquals(13, upgraded.streak)
        assertEquals(13, upgraded.progress.days.size)
        assertEquals(17, upgraded.lines)
        assertTrue(store.memory(french, today).cards.isEmpty())
    }

    @Test fun oldNodeIdsMigrateOnlyOnceAndOnlyIntoLondon() {
        files["progress-2551"] = mutableMapOf("seen" to setOf("0", "1"), "missed" to setOf("1"), "runs" to 7, "clean" to 4)
        assertTrue(store.memory(french, today).cards.isEmpty())
        val progress = store.memory(LONDON, today)
        assertEquals(2, progress.cards.size)
        assertEquals(1, progress.cards.values.count { it.lapses == 1 && it.box == 0 })
        assertEquals(7, progress.lines)
        assertEquals(4, progress.cleanLines)
        progress.reset()
        assertTrue(store.memory(LONDON, today).cards.isEmpty())
    }

    @Test fun cardsRunsAndStreaksPersistInSeparateFilesEvenWhenPositionKeysOverlap() {
        val key = LONDON_REP.keys[0]
        val london = store.memory(LONDON, today)
        london.grade(key, Grade.Clean, today - 1)
        london.grade(key, Grade.Clean, today)
        london.lineDone(clean = true)
        val other = store.memory(french, today)
        other.grade(key, Grade.Missed, today)
        other.lineDone(clean = false)
        val reopenedLondon = store.memory(LONDON, today)
        val reopenedFrench = store.memory(french, today)
        assertEquals(today + 3, reopenedLondon.cards.getValue(key).due)
        assertEquals(today, reopenedFrench.cards.getValue(key).due)
        assertEquals(2, reopenedLondon.streak)
        assertEquals(1, reopenedFrench.streak)
        assertEquals(1, reopenedLondon.cleanLines)
        assertEquals(0, reopenedFrench.cleanLines)
        reopenedFrench.reset()
        assertEquals(1, store.memory(LONDON, today).lines)
        assertTrue(store.memory(french, today).cards.isEmpty())
    }

    @Test fun oldLineTotalsBecomeTheSharedLegacyCountAndNewLinesCountUnderThisPhone() {
        files["trainer"] = mutableMapOf("lines" to 17, "cleanLines" to 9, "migratedV1" to true)
        val phone = ProgressStore(::prefs, ::asset, "phone")
        val progress = phone.memory(LONDON, today)
        progress.lineDone(clean = true)
        val expected = mapOf(LegacyDevice to Count(17, 9, xp = 17 * 30 + 9 * 20), "phone" to Count(1, 1))
        assertEquals(expected, progress.progress.counts)
        assertEquals(expected, phone.memory(LONDON, today).progress.counts)
        assertEquals(18, files.getValue("trainer")["lines"])
        assertEquals(10, files.getValue("trainer")["cleanLines"])
    }

    @Test fun aResetIsRememberedAndOldTotalsStayGone() {
        files["trainer"] = mutableMapOf("lines" to 17, "cleanLines" to 9, "migratedV1" to true)
        store.memory(LONDON, today).reset(now = 5000)
        // Even if something put the old totals back, a saved (empty) set of counts takes precedence.
        files.getValue("trainer")["lines"] = 17
        assertEquals(Progress(resets = mapOf(LegacyDevice to 5000, "$LegacyDevice~5000" to 0)), store.memory(LONDON, today).progress)
    }

    @Test fun phonesRestoredFromOneBackupSeedTheSameDaysAndAResetSeedsNone() {
        val old = mapOf("cards" to "x:2:109:0,y:0:99:0", "streak" to 3, "lastDay" to 99L, "lines" to 3, "cleanLines" to 1, "migratedV1" to true)
        files["trainer"] = old.toMutableMap()
        val a = ProgressStore(::prefs, ::asset, "a").memory(LONDON, today)
        assertEquals(3L * 30 + 20 + 10, totalXp(a.progress))
        a.earn(Gain(today, 10, practice = true))
        val saved = a.progress
        files["trainer"] = old.toMutableMap()
        val b = ProgressStore(::prefs, ::asset, "b").memory(LONDON, today)
        b.merge(saved)
        assertEquals(mapOf(97L to 0, 98L to 0, 99L to 0, 100L to 0), b.progress.days)
        assertEquals("the old practice is credited once", 120L + 10 + 40, totalXp(b.progress))
        b.reset()
        assertTrue(ProgressStore(::prefs, ::asset, "b").memory(LONDON, today).progress.days.isEmpty())
        assertEquals(Progress(resets = b.progress.resets), ProgressStore(::prefs, ::asset, "b").memory(LONDON, today).progress)
        assertTrue("a silly streak", Progress(streak = Int.MAX_VALUE, lastDay = 100).seeded().days.size < 4000)
        assertEquals(Progress(), Progress().seeded())
    }

    @Test fun theNewFieldsAreSavedPerOpening() {
        val london = store.memory(LONDON, today)
        london.blitz(16)
        london.blitzDone(16, newBest = true, today = today)
        val reopened = store.memory(LONDON, today)
        assertEquals(london.progress, reopened.progress)
        assertEquals(16, reopened.blitzBest)
        assertTrue("a:blitz_10" in reopened.progress.badges)
        assertEquals(0, store.memory(french, today).blitzBest)
        reopened.reset()
        assertEquals(0, store.memory(LONDON, today).blitzBest)
        assertTrue(store.memory(LONDON, today).progress.badges.isEmpty())
    }

    @Test fun hardModeIsOffUntilTurnedOnAndThenRemembered() {
        val settings = Settings(prefs("trainer"))
        assertFalse(settings.hard)
        settings.update(hard = true)
        assertTrue(settings.teach)
        assertEquals(true, files.getValue("trainer")["hardMode"])
        assertTrue(Settings(prefs("trainer")).hard)
        settings.merge(SavedSettings(at = settings.saved.at + 1))
        assertFalse(settings.hard)
    }

    @Test fun theDeviceIdIsMadeOnceAndReplacedIfDamaged() {
        val file = File.createTempFile("device", null)
        try {
            val id = deviceId(file)
            assertEquals(id, deviceId(file))
            file.writeText("not an id")
            assertNotEquals(id, deviceId(file))
        } finally {
            file.delete()
        }
    }

    @Test fun settingsChangedBeforeTheyWereDatedOutrankOnlyDefaults() {
        assertEquals(0L, Settings(prefs("new")).saved.at)
        files["old"] = mutableMapOf("sound" to false, "teach" to true, "board" to 1)
        val old = Settings(prefs("old"))
        assertEquals(SavedSettings(sound = false, teach = true, board = 1, at = 1), old.saved)
        old.update(sound = true)
        assertTrue(old.saved.at > 1)
        assertEquals(old.saved, Settings(prefs("old")).saved)
        old.merge(SavedSettings(at = 5))
        assertEquals(1, old.board)
    }

    @Test fun aBoardThisVersionDoesNotHaveIsKeptButShownAsOneItDoes() {
        val settings = Settings(prefs("trainer"))
        settings.merge(SavedSettings(board = 99, at = 5))
        assertTrue(settings.board in BoardThemes.indices)
        assertEquals(99, Settings(prefs("trainer")).saved.board)
    }

    private fun prefs(name: String) = fakePrefs(files.getOrPut(name) { mutableMapOf() })

    @Test fun countingAfreshAfterAResetSurvivesAReload() {
        val phone = ProgressStore(::prefs, ::asset, "a")
        val memory = phone.memory(LONDON, today)
        memory.lineDone(false, Gain(today, 1000))
        val old = memory.progress.copy(resets = mapOf("elsewhere" to 0))
        memory.reset(now = 5000)
        phone.memory(LONDON, today).lineDone(false, Gain(today, 300))
        val reopened = phone.memory(LONDON, today)
        reopened.lineDone(false, Gain(today, 5))
        assertEquals("one id since the reset", 1, reopened.progress.counts.size)
        reopened.merge(old)
        assertEquals(1305L, reopened.progress.counts.values.sumOf { it.xp })
        // The same backup on another phone counts under its own id.
        val restored = ProgressStore(::prefs, ::asset, "b").memory(LONDON, today)
        restored.lineDone(false, Gain(today, 1))
        assertEquals(1, (restored.progress.counts.keys - reopened.progress.counts.keys).size)
    }
}
