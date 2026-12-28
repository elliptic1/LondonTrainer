package app.londontrainer

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.random.Random

/** Play Games' side, in memory: one save per player, and as many conflicts as a test asks for. */
private class FakeCloud(var user: Player? = Player("p1", "Pat")) : Cloud {
    val saves = mutableMapOf<String, ByteArray>()
    val conflicts = ArrayDeque<Pair<ByteArray, ByteArray>>()
    val unlocked = mutableListOf<Achievement>()
    val scores = mutableListOf<Pair<Leaderboard, Long>>()
    var failScores = false
    var opens = 0
    var commits = 0
    var resolved = 0
    var held = 0 // opened and neither committed, resolved nor closed
    var failOpen: Exception? = null
    var failCommit: Exception? = null
    var whileReading: suspend () -> Unit = {}
    var beforeCommit: suspend () -> Unit = {}
    var whileClosing: suspend () -> Unit = {}

    override suspend fun player() = user

    override suspend fun open(): Opened {
        opens++
        failOpen?.let { throw it }
        return next(user!!.id)
    }

    override suspend fun unlock(achievement: Achievement) {
        unlocked += achievement
    }

    override suspend fun submit(board: Leaderboard, score: Long) {
        if (failScores) throw IOException("offline")
        scores += board to score
    }

    private fun next(id: String): Opened {
        held++
        val conflict = conflicts.removeFirstOrNull() ?: return object : Opened.Save {
            override suspend fun read(): ByteArray {
                whileReading()
                return saves[id] ?: ByteArray(0)
            }

            override suspend fun commit(data: ByteArray, description: String) {
                beforeCommit()
                failCommit?.let { throw it }
                saves[id] = data
                commits++
                held--
            }

            override suspend fun close() {
                whileClosing()
                held--
            }
        }
        return object : Opened.Conflict {
            override suspend fun read() = conflict

            override suspend fun resolve(data: ByteArray, description: String): Opened {
                saves[id] = data
                resolved++
                held--
                return next(id)
            }

            override suspend fun close() {
                held--
                throw IOException("Closing is best effort")
            }
        }
    }

    fun saved(id: String = "p1") = (decodeSave(saves.getValue(id)) as Decoded.Ok).save
}

class SyncTest {
    private val cloud = FakeCloud()

    private class Phone(id: String) {
        val london = Memory(Progress(), id)
        val french = Memory(Progress(), id)
        val prefs = fakePrefs(mutableMapOf())
        val settings = Settings(prefs)
        val local = LocalSave(mapOf(LondonId to london, "french" to french), settings, prefs)
        fun engine(cloud: Cloud, scope: CoroutineScope, trees: Map<String, Repertoire> = emptyMap(), patience: Long = 60_000) =
            Sync(cloud, local, scope, { trees }, patience = patience)
    }

    private val a = Phone("a")
    private val b = Phone("b")
    private fun save(vararg cards: Pair<String, Card>, resets: Map<String, Long> = emptyMap()) =
        SaveFile(mapOf(LondonId to Progress(mapOf(*cards), resets = resets)))

    /** Runs one request to the end. */
    private fun sync(phone: Phone): Sync = runBlocking { coroutineScope { phone.engine(cloud, this).also { it.request() } } }

    @Test fun twoPhonesEndUpWithEverythingEitherLearned() {
        a.london.grade("k", Grade.Clean, 100)
        a.london.lineDone(clean = true)
        a.settings.update(board = 1)
        b.london.grade("j", Grade.Missed, 100)
        b.french.lineDone(clean = false)
        for (phone in listOf(a, b, a, b)) assertEquals(SyncStatus.Saved, sync(phone).status)
        assertEquals(a.local.save(), b.local.save())
        assertEquals(a.local.save(), cloud.saved())
        assertEquals(setOf("k", "j"), a.london.cards.keys)
        assertEquals(1, b.settings.board)
        assertEquals("p1", b.local.player)
        assertEquals(0, cloud.held)
    }

    @Test fun nothingIsWrittenWhenNothingIsNew() {
        sync(a)
        assertEquals("a phone with no progress has nothing to save", 0, cloud.commits)
        a.london.grade("k", Grade.Clean, 100)
        sync(a)
        sync(a)
        assertEquals(1, cloud.commits)
        sync(b)
        assertEquals("a new phone makes itself known", 2, cloud.commits)
        for (phone in listOf(a, b, a, b)) sync(phone)
        assertEquals(2, cloud.commits)
        assertEquals(0, cloud.held)
    }

    @Test fun aResetReachesTheOtherPhone() {
        a.london.grade("k", Grade.Clean, 100)
        a.french.grade("f", Grade.Clean, 100)
        for (phone in listOf(a, b, a)) sync(phone)
        a.london.reset()
        sync(a)
        b.london.grade("k", Grade.Missed, 100)
        sync(b)
        assertTrue(b.london.cards.isEmpty())
        assertEquals(setOf("f"), b.french.cards.keys)
        assertTrue(cloud.saved().openings.getValue(LondonId).cards.isEmpty())
    }

    @Test fun aResetBeforeEverSigningInLeavesTheSaveAlone() {
        cloud.saves["p1"] = encodeSave(save("k" to Card(4, 120), resets = mapOf("other" to 0)))
        a.london.reset()
        a.london.grade("new", Grade.Clean, 100)
        sync(a)
        assertEquals(setOf("k", "new"), a.london.cards.keys)
        assertEquals(setOf("k", "new"), cloud.saved().openings.getValue(LondonId).cards.keys)
    }

    @Test fun answersGivenDuringASyncAreKeptAndSaved() = runBlocking {
        cloud.saves["p1"] = encodeSave(save("k" to Card(4, 120)))
        val drill = Drill(LONDON_REP, a.london, Session.Line(), true, 100, rng = Random(1))
        lateinit var sync: Sync
        cloud.whileReading = {
            cloud.whileReading = {}
            assertTrue(drill.tryMove(drill.node.uci))
        }
        cloud.beforeCommit = {
            cloud.beforeCommit = {}
            drill.blackMoves()
            assertTrue(drill.tryMove(drill.node.uci))
            assertTrue(sync.unsynced)
        }
        coroutineScope {
            sync = a.engine(cloud, this)
            sync.request()
        }
        assertEquals(3, a.london.cards.size)
        assertEquals("the second answer came after the save was put together", 2, cloud.saved().openings.getValue(LondonId).cards.size)
        assertTrue(sync.unsynced)
        coroutineScope { a.engine(cloud, this).request() }
        assertEquals(3, cloud.saved().openings.getValue(LondonId).cards.size)
    }

    @Test fun aLineInProgressCarriesOnThroughAMergeAndAReset() {
        val drill = Drill(LONDON_REP, a.london, Session.Line(), true, 100, rng = Random(1))
        drill.tryMove(drill.node.uci)
        a.london.merge(Progress(LONDON_REP.keys.associateWith { Card(3, 100) }))
        drill.blackMoves()
        drill.tryMove(drill.node.uci)
        a.london.merge(Progress(resets = a.london.progress.resets.mapValues { 1000 }))
        while (drill.phase != Phase.Done) {
            drill.blackMoves()
            assertTrue(drill.tryMove(drill.node.uci))
        }
        assertEquals(1, a.london.lines)
    }

    @Test fun requestsDuringASyncBecomeExactlyOneMore() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        cloud.whileReading = { gate.await() }
        coroutineScope {
            val sync = a.engine(cloud, this)
            sync.request()
            yield()
            a.london.grade("k", Grade.Clean, 100)
            repeat(5) { sync.request() }
            assertEquals(1, cloud.opens)
            gate.complete(Unit)
        }
        assertEquals(2, cloud.opens)
        assertEquals(1, cloud.saved().openings.size)
    }

    @Test fun conflictsMergeBothVersionsWithThePhone() {
        cloud.conflicts += encodeSave(save("one" to Card(1, 100))) to encodeSave(save("two" to Card(2, 100)))
        cloud.conflicts += encodeSave(save("one" to Card(1, 100), "two" to Card(2, 100))) to encodeSave(save("three" to Card(3, 100)))
        a.london.grade("mine", Grade.Clean, 100)
        assertEquals(SyncStatus.Saved, sync(a).status)
        assertEquals(2, cloud.resolved)
        assertEquals(setOf("one", "two", "three", "mine"), a.london.cards.keys)
        assertEquals(a.local.save(), cloud.saved())
        assertEquals(0, cloud.held)
    }

    @Test fun endlessConflictsGiveUp() {
        repeat(MaxConflicts + 1) { cloud.conflicts += ByteArray(0) to ByteArray(0) }
        assertEquals(SyncStatus.Failed, sync(a).status)
        assertEquals(MaxConflicts, cloud.resolved)
        assertEquals(0, cloud.held)
    }

    @Test fun aSaveThisVersionCannotReadIsNeverTouched() {
        a.london.grade("k", Grade.Clean, 100)
        val good = encodeSave(save("x" to Card(1, 100)))
        for ((bytes, status) in listOf("""{"format":2}""" to SyncStatus.Newer, "garbage" to SyncStatus.Unreadable).map { it.first.toByteArray() to it.second }) {
            cloud.saves["p1"] = bytes
            assertEquals(status, sync(a).status)
            assertArrayEquals(bytes, cloud.saves["p1"])
            for (pair in listOf(good to bytes, bytes to good)) {
                cloud.conflicts += pair
                assertEquals(status, sync(a).status)
            }
        }
        assertEquals(0, cloud.commits + cloud.resolved)
        assertEquals(setOf("k"), a.london.cards.keys)
        assertEquals(0, cloud.held)
    }

    @Test fun aFailureLosesNothingAndTheNextSyncCatchesUp() = runBlocking {
        a.london.grade("k", Grade.Clean, 100)
        cloud.saves["p1"] = encodeSave(save("x" to Card(1, 100)))
        cloud.failOpen = IOException("offline")
        coroutineScope {
            val sync = a.engine(cloud, this)
            sync.request()
            while (sync.status != SyncStatus.Failed) yield()
            cloud.failOpen = null
            cloud.failCommit = IllegalStateException("closed")
            sync.request()
            while (cloud.opens < 2 || sync.status == SyncStatus.Saving) yield()
            assertEquals(SyncStatus.Failed, sync.status)
            assertTrue(sync.unsynced)
            assertEquals(0, cloud.held)
            cloud.failCommit = null
            sync.request()
            while (sync.status != SyncStatus.Saved) yield()
            assertFalse(sync.unsynced)
        }
        assertEquals(setOf("k", "x"), cloud.saved().openings.getValue(LondonId).cards.keys)
    }

    @Test fun cancellingClosesTheSaveAndIsNotReportedAsAFailure() = runBlocking {
        val reading = CompletableDeferred<Unit>()
        cloud.whileReading = {
            reading.complete(Unit)
            CompletableDeferred<Unit>().await()
        }
        val job = Job()
        val sync = a.engine(cloud, CoroutineScope(coroutineContext + job))
        sync.request()
        reading.await()
        job.cancelAndJoin()
        assertEquals(SyncStatus.Saving, sync.status)
        assertEquals(0, cloud.held)
    }

    @Test fun anotherPlayersSaveIsLeftAloneUntilAsked() = runBlocking {
        a.london.grade("k", Grade.Clean, 100)
        a.london.lineDone(clean = true)
        coroutineScope { a.engine(cloud, this).request() }
        cloud.user = Player("p2", "Sam")
        cloud.saves["p2"] = encodeSave(save("theirs" to Card(2, 100), resets = mapOf("c" to 1000)))
        cloud.unlocked.clear()
        val before = cloud.saves.getValue("p2")
        coroutineScope {
            val sync = a.engine(cloud, this)
            sync.request()
            while (sync.status != SyncStatus.OtherPlayer) yield()
            assertFalse(sync.linked)
            sync.award()
            assertTrue(cloud.unlocked.isEmpty())
            assertArrayEquals(before, cloud.saves["p2"])
            assertEquals(setOf("k"), a.london.cards.keys)
            assertEquals(1, cloud.opens)

            sync.adopt(cloud.user!!)
            while (sync.status != SyncStatus.Saved) yield()
            assertTrue(sync.linked)
        }
        assertEquals("p2", a.local.player)
        assertEquals("a reset in one profile doesn't erase progress brought from another", setOf("k", "theirs"), a.london.cards.keys)
        assertEquals(setOf("k", "theirs"), cloud.saved("p2").openings.getValue(LondonId).cards.keys)
        assertEquals(setOf("k"), cloud.saved("p1").openings.getValue(LondonId).cards.keys)
        assertEquals(listOf(Achievement.FirstLine, Achievement.CleanLine), cloud.unlocked)
    }

    /** Every way a new phone's first sync can meet a reset made elsewhere, including as a conflict after its first commit. */
    @Test fun aResetElsewhereNeverErasesAPhoneItDidNotKnow() {
        a.london.grade("old", Grade.Clean, 100)
        sync(a)
        a.london.reset()
        a.london.grade("a", Grade.Clean, 100)
        b.london.grade("b", Grade.Clean, 100)
        val stale = cloud.saves.remove("p1")!! // b's first open finds nothing
        sync(b)
        val fromB = cloud.saves.getValue("p1")
        cloud.saves["p1"] = stale
        sync(a)
        cloud.conflicts += cloud.saves.getValue("p1") to fromB
        sync(b)
        assertEquals(setOf("a", "b"), b.london.cards.keys)
        sync(a)
        assertEquals(setOf("a", "b"), a.london.cards.keys)
        // Now they know each other, a reset reaches both.
        a.london.reset()
        sync(a)
        sync(b)
        assertTrue(b.london.cards.isEmpty())
    }

    /** The reset was combined with a phone it never knew. What that phone learned since its last sync has to survive too. */
    @Test fun aPhoneAResetDidNotKnowKeepsWhatItLearnsAfterwards() {
        b.london.grade("b1", Grade.Clean, 100)
        sync(b)
        a.london.grade("old", Grade.Clean, 100)
        a.london.reset(now = 1000)
        a.london.grade("a1", Grade.Clean, 100)
        sync(a)
        b.london.grade("b2", Grade.Clean, 100)
        b.london.lineDone(clean = true)
        for (phone in listOf(b, a, b)) sync(phone)
        for (phone in listOf(a, b)) {
            assertEquals(setOf("a1", "b1", "b2"), phone.london.cards.keys)
            assertEquals(1, phone.london.lines)
        }
        // They know each other now.
        a.london.reset(now = 2000)
        b.london.grade("b3", Grade.Clean, 100)
        sync(a)
        sync(b)
        assertTrue(b.london.cards.isEmpty())
        val commits = cloud.commits
        for (phone in listOf(a, b, a, b)) sync(phone)
        assertEquals(commits, cloud.commits)
    }

    @Test fun aLineFinishedBetweenAFirstCommitAndItsConflictIsKept() {
        a.london.reset(now = 1000)
        a.london.grade("a1", Grade.Clean, 100)
        sync(a)
        val fromA = cloud.saves.remove("p1")!!
        b.london.grade("b1", Grade.Clean, 100)
        sync(b)
        cloud.conflicts += fromA to cloud.saves.getValue("p1")
        b.london.grade("b2", Grade.Clean, 100)
        sync(b)
        assertEquals(setOf("a1", "b1", "b2"), b.london.cards.keys)
        assertEquals(setOf("a1", "b1", "b2"), cloud.saved().openings.getValue(LondonId).cards.keys)
    }

    @Test fun addingAPhoneWithAnOldResetDoesNotClearTheOtherPlayersPhones() {
        b.london.grade("b1", Grade.Clean, 100)
        sync(b)
        a.local.player = "p0"
        a.london.reset(now = 1000)
        a.london.grade("a1", Grade.Clean, 100)
        runBlocking { coroutineScope { a.engine(cloud, this).adopt(cloud.user!!) } }
        b.london.grade("b2", Grade.Clean, 100)
        sync(b)
        assertEquals(setOf("a1", "b1", "b2"), b.london.cards.keys)
    }

    @Test fun aSaveWithABadEntryIsUnreadable() {
        val bytes = encodeSave(save("k" to Card(1, 101))).decodeToString()
        assertTrue(decodeSave(bytes.toByteArray()) is Decoded.Ok)
        assertEquals(Decoded.Unreadable, decodeSave(bytes.replace("k:1:101:0", "k:1:101:0,j:99:1:0").toByteArray()))
    }

    @Test fun aPlayerWhoSwitchesWhileTheSaveOpensGetsNothingMixed() {
        a.london.grade("k", Grade.Clean, 100)
        cloud.whileReading = { cloud.user = Player("p2", "Sam"); cloud.whileReading = {} }
        cloud.saves["p1"] = encodeSave(save("other" to Card(1, 101)))
        assertEquals(SyncStatus.Failed, sync(a).status)
        assertEquals(setOf("k"), a.london.cards.keys)
        assertNull(a.local.player)
        assertEquals(0, cloud.held)
    }

    @Test fun aCloseThatNeverAnswersDoesNotStopLaterSyncs() = runBlocking {
        a.london.grade("k", Grade.Clean, 100)
        cloud.failCommit = IOException("no")
        cloud.whileClosing = { CompletableDeferred<Unit>().await() }
        lateinit var engine: Sync
        coroutineScope { engine = a.engine(cloud, this, patience = 50).also { it.request() } }
        assertEquals(SyncStatus.Failed, engine.status)
        cloud.failCommit = null
        assertEquals(SyncStatus.Saved, sync(a).status)
    }

    @Test fun aCallThatNeverAnswersDoesNotStopLaterSyncs() = runBlocking {
        a.london.grade("k", Grade.Clean, 100)
        cloud.whileReading = { CompletableDeferred<Unit>().await() }
        lateinit var engine: Sync
        coroutineScope { engine = a.engine(cloud, this, patience = 50).also { it.request() } }
        assertEquals(SyncStatus.Failed, engine.status)
        assertEquals(0, cloud.held)
        cloud.whileReading = {}
        assertEquals(SyncStatus.Saved, sync(a).status)
        assertEquals(setOf("k"), cloud.saved().openings.getValue(LondonId).cards.keys)
    }

    @Test fun signedOutDoesNothing() {
        cloud.user = null
        a.london.lineDone(clean = true)
        val sync = sync(a)
        assertEquals(SyncStatus.SignedOut, sync.status)
        assertNull(sync.player)
        assertNull(a.local.player)
        assertEquals(0, cloud.opens)
        assertTrue(cloud.unlocked.isEmpty())
    }

    @Test fun achievementsComeFromMergedProgressAndUnlockOnce() = runBlocking {
        cloud.saves["p1"] = encodeSave(SaveFile(mapOf(LondonId to Progress(days = (94L..100L).associateWith { 0 }))))
        a.london.lineDone(clean = false)
        coroutineScope {
            val sync = a.engine(cloud, this)
            sync.request()
            while (sync.status != SyncStatus.Saved) yield()
            sync.request()
        }
        assertEquals(listOf(Achievement.FirstLine, Achievement.Streak7), cloud.unlocked)
    }

    @Test fun scoresAreSubmittedWhenLinkedAndOnlyWhenTheyGoUp() = runBlocking {
        a.london.blitz(9)
        a.french.blitz(50)
        a.french.earn(Gain(100, 5000))
        coroutineScope {
            val sync = a.engine(cloud, this)
            sync.award()
            assertTrue("nobody is signed in yet", cloud.scores.isEmpty())
            sync.request()
            while (sync.status != SyncStatus.Saved) yield()
            repeat(5) { yield() }
            sync.award()
            sync.award()
            assertEquals("London only, and never a zero", listOf(Leaderboard.BlitzBest to 9L), cloud.scores)
            a.london.blitz(12)
            a.london.blitzDone(12, newBest = true, today = 100)
            cloud.failScores = true
            sync.award()
            assertEquals(1, cloud.scores.size)
            cloud.failScores = false
            sync.award()
            assertEquals(listOf(Leaderboard.BlitzBest to 12L, Leaderboard.TotalXp to totalXp(a.london.progress)), cloud.scores.drop(1))
            a.london.reset()
            sync.award()
            assertEquals(3, cloud.scores.size)
        }
    }

    @Test fun anotherPlayerGetsNoScoresAndNeitherDoesNobody() = runBlocking {
        a.london.blitz(9)
        a.local.player = "p0"
        assertEquals(SyncStatus.OtherPlayer, sync(a).status)
        cloud.user = null
        b.london.blitz(9)
        assertEquals(SyncStatus.SignedOut, sync(b).status)
        assertTrue(cloud.scores.isEmpty())
        assertEquals(9, b.london.blitzBest)
    }

    @Test fun aQuestFinishedOnTwoPhonesIsPaidOnce() {
        val day = 100L // today's second quest: finish 2 lines
        for (phone in listOf(a, b)) repeat(2) { phone.london.lineDone(false, Gain(day, 0, Tally(lines = 1))) }
        assertTrue(a.london.progress.questDone(day, 1))
        val alone = totalXp(a.london.progress)
        assertEquals(DailyXp.toLong(), alone)
        for (phone in listOf(a, b, a, b)) sync(phone)
        assertEquals(a.london.progress, b.london.progress)
        assertEquals(alone, totalXp(a.london.progress))
        assertEquals(4, a.london.progress.tallyOn(day).lines)
    }

    @Test fun halfAQuestOnEachPhoneAddsUpToOne() {
        for (phone in listOf(a, b)) phone.london.lineDone(false, Gain(100, 0, Tally(lines = 1)))
        for (phone in listOf(a, b, a)) sync(phone)
        assertTrue(a.london.progress.questDone(100, 1) && b.london.progress.questDone(100, 1))
    }

    @Test fun daysFromAWrongClockLeaveTheSaveAndDontCrowdOutRealOnes() {
        val today = epochDay()
        val wrong = (100L..102L).associate { today + it to mapOf("w" to Tally(lines = 9)) }
        val garbage = encodeSave(SaveFile(mapOf(LondonId to Progress(tallies = wrong), "from-the-future" to Progress(tallies = wrong))))
        cloud.saves["p1"] = garbage
        a.london.lineDone(false, Gain(today, 1, Tally(lines = 1)))
        sync(a)
        assertEquals(setOf(today), cloud.saved().openings.getValue(LondonId).tallies.keys)
        assertTrue(cloud.saved().openings.getValue("from-the-future").tallies.isEmpty())
        assertEquals(1, cloud.commits)
        repeat(3) { sync(a) }
        assertEquals("cleaned once", 1, cloud.commits)
        cloud.conflicts += garbage to cloud.saves.getValue("p1")
        sync(a)
        assertEquals(setOf(today), cloud.saved().openings.getValue(LondonId).tallies.keys)
        // A phone whose own clock was wrong and has been put right.
        val london = Memory(Progress(tallies = wrong), "b")
        val prefs = fakePrefs(mutableMapOf())
        val local = LocalSave(mapOf(LondonId to london), Settings(prefs), prefs)
        runBlocking { coroutineScope { Sync(cloud, local, this).request() } }
        assertEquals(setOf(today), cloud.saved().openings.getValue(LondonId).tallies.keys)
        assertEquals(setOf(today), london.progress.tallies.keys)
    }
}
