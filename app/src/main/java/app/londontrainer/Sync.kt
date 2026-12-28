package app.londontrainer

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID

/** Resolving one conflict can uncover another. This many in a row means something is wrong. */
const val MaxConflicts = 10

/** Play Games can fail to answer at all. Giving up lets the next sync have a go. */
private const val PatienceMs = 60_000L

class Player(val id: String, val name: String)

/** The part of Play Games that sync needs, small enough to fake in tests. */
interface Cloud {
    /** Who is signed in, or null. */
    suspend fun player(): Player?

    /** Opens the player's one saved game, creating it if there isn't one. */
    suspend fun open(): Opened

    suspend fun unlock(achievement: Achievement)

    suspend fun submit(board: Leaderboard, score: Long)
}

sealed interface Opened {
    /** Lets go without changing anything. */
    suspend fun close()

    interface Save : Opened {
        suspend fun read(): ByteArray

        /** Saves and closes. */
        suspend fun commit(data: ByteArray, description: String)
    }

    /** Two phones saved without seeing each other's version. */
    interface Conflict : Opened {
        suspend fun read(): Pair<ByteArray, ByteArray>
        suspend fun resolve(data: ByteArray, description: String): Opened
    }
}

/** This phone's side of a sync: the live progress and settings. Main thread only. */
class LocalSave(private val memories: Map<String, Memory>, private val settings: Settings, private val prefs: SharedPreferences, private val merging: () -> Unit = {}, private val merged: () -> Unit = {}) {
    /** The player whose save this phone's progress belongs to. */
    var player: String?
        get() = prefs.getString("player", null)
        set(value) = prefs.edit().putString("player", value).apply()

    fun save() = SaveFile(memories.mapValues { it.value.progress }.filterValues { it != Progress() }, settings.saved)

    fun detach(id: String) = memories.values.forEach { it.detach(id) }

    fun merge(save: SaveFile) {
        merging()
        for ((id, memory) in memories) save.openings[id]?.let(memory::merge)
        settings.merge(save.settings)
        merged()
    }
}

enum class SyncStatus {
    SignedOut,

    /** Signed in as someone other than the player this progress was last synced with: nothing happens until they ask. */
    OtherPlayer,
    Saving, Saved, Failed,

    /** The save was written by a newer version of the app, or can't be read. Either way it's left alone. */
    Newer, Unreadable,
}

/**
 * Keeps this phone and the player's saved game the same. The phone's own storage comes first: the save is merged into it,
 * then written back if this phone knew something new. Call from the main thread, which is also where `scope` runs.
 */
class Sync(
    private val cloud: Cloud,
    private val local: LocalSave,
    private val scope: CoroutineScope,
    private val trees: () -> Map<String, Repertoire> = { emptyMap() },
    private val work: CoroutineDispatcher = Dispatchers.Default,
    private val patience: Long = PatienceMs,
    private val today: () -> Long = ::epochDay,
) {
    var status by mutableStateOf(SyncStatus.SignedOut)
        private set
    var player by mutableStateOf<Player?>(null)
        private set

    /** Signed in, as the player this progress belongs to. */
    val linked get() = player.let { it != null && it.id == local.player }

    /** Something here hasn't reached the save yet. */
    val unsynced get() = local.save() != synced

    private var synced: SaveFile? = null
    private var adopting: String? = null
    private var running = false
    private var wanted = false
    private var awarded = emptySet<Achievement>()
    private var submitted = emptyMap<Leaderboard, Long>()

    /** Syncs now, or once more after the sync in progress, which may already have read what just changed. */
    fun request() {
        wanted = true
        if (running) return
        running = true
        scope.launch {
            try {
                while (wanted) {
                    wanted = false
                    pass()
                    award()
                }
            } finally {
                running = false
            }
        }
    }

    /** The player asked to add this phone's progress to `player`'s save, and to keep it there from now on. */
    fun adopt(player: Player) {
        adopting = player.id
        request()
    }

    /**
     * Unlocks whatever London has earned and hasn't been unlocked since the app started, and submits its scores if they've
     * gone up. Doing either twice is harmless, and failing leaves it for the next time.
     */
    suspend fun award() {
        val to = player?.takeIf { linked } ?: return
        val london = local.save().openings[LondonId] ?: return
        val tree = trees()[LondonId]
        val earned = withContext(work) { earned(london, tree) }
        for (achievement in earned) {
            if (player?.id != to.id) return
            if (achievement in awarded) continue
            awarded = awarded + achievement
            if (!attempted { cloud.unlock(achievement) }) awarded = awarded - achievement
        }
        for ((board, score) in leaderboardScores(london)) {
            if (player?.id != to.id) return
            val before = submitted[board] ?: 0
            if (score <= before) continue
            submitted = submitted + (board to score)
            if (!attempted { cloud.submit(board, score) }) submitted = submitted + (board to before)
        }
    }

    private suspend fun attempted(call: suspend () -> Unit): Boolean = try {
        call()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    private suspend fun pass() {
        val now = try {
            // Wrapped, because nobody being signed in is an answer too.
            (withTimeoutOrNull(patience) { listOf(cloud.player()) } ?: throw IOException("No answer from Play Games")).single()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (player == null) status = SyncStatus.SignedOut else if (status != SyncStatus.OtherPlayer) status = SyncStatus.Failed
            return
        }
        if (now?.id != player?.id) {
            awarded = emptySet()
            submitted = emptyMap()
        }
        player = now
        if (now == null) {
            status = SyncStatus.SignedOut
            return
        }
        if (local.player != null && local.player != now.id && adopting != now.id) {
            status = SyncStatus.OtherPlayer
            return
        }
        status = SyncStatus.Saving
        status = try {
            withTimeoutOrNull(patience) { exchange(now) } ?: throw IOException("No answer from Play Games")
            SyncStatus.Saved
        } catch (e: CancellationException) {
            throw e
        } catch (e: Blocked) {
            e.status
        } catch (_: Exception) {
            SyncStatus.Failed
        }
    }

    private class Blocked(val status: SyncStatus) : Exception()

    private fun decode(bytes: ByteArray): SaveFile = when (val decoded = decodeSave(bytes)) {
        is Decoded.Ok -> decoded.save
        Decoded.Newer -> throw Blocked(SyncStatus.Newer)
        Decoded.Unreadable -> throw Blocked(SyncStatus.Unreadable)
    }

    private suspend fun exchange(player: Player) {
        var opened: Opened? = cloud.open()
        try {
            var conflicts = 0
            while (true) {
                val conflict = opened as? Opened.Conflict ?: break
                if (conflicts++ == MaxConflicts) throw IOException("Still in conflict after $MaxConflicts merges")
                val (a, b) = conflict.read()
                val (data, about) = withContext(work) { decode(a).upTo(today()).merge(decode(b).upTo(today())).let { encodeSave(it) to describe(it) } }
                opened = conflict.resolve(data, about)
            }
            val save = opened as Opened.Save
            val bytes = save.read()
            val raw = withContext(work) { decode(bytes) }
            val theirs = raw.upTo(today()) // days from a wrong clock would crowd out real ones
            // Into whatever the phone holds at this moment: answers given while the save was loading are in it.
            if (cloud.player()?.id != player.id) throw IOException("The player changed while the save was opening")
            if (local.player != null && local.player != player.id) local.detach(UUID.randomUUID().toString())
            local.merge(theirs)
            local.player = player.id
            adopting = null
            val ours = local.save()
            val data = withContext(work) { theirs.merge(ours.upTo(today())).let { if (it == raw) null else encodeSave(it) to describe(it) } }
            if (data != null) {
                save.commit(data.first, data.second)
                opened = null
            }
            synced = ours
        } finally {
            opened?.let { withContext(NonCancellable) { withTimeoutOrNull(minOf(patience, 5_000)) { runCatching { it.close() } } } }
        }
    }
}

/** Shown beside the saved game in the Play Games app. */
private fun describe(save: SaveFile): String {
    val known = save.openings.values.sumOf { p -> p.cards.values.count { it.box >= 1 } }
    return "$known position${if (known == 1) "" else "s"} learned"
}
