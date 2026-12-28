package app.londontrainer

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import com.google.android.gms.games.AchievementsClient
import com.google.android.gms.games.GamesSignInClient
import com.google.android.gms.games.LeaderboardsClient
import com.google.android.gms.games.PlayGames
import com.google.android.gms.games.PlayGamesSdk
import com.google.android.gms.games.PlayersClient
import com.google.android.gms.games.SnapshotsClient
import com.google.android.gms.games.snapshot.Snapshot
import com.google.android.gms.games.snapshot.SnapshotMetadataChange
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.coroutines.resumeWithException

/** The saved game's name. Never change it: progress is found by it. */
private const val SnapshotName = "progress"

/** False until the ids in res/values/games.xml are filled in: then nothing here touches Play Games. */
fun Context.hasPlayGames() = isProjectId(getString(R.string.game_services_project_id))

/** Digits only: blank, or a placeholder such as YOUR_ID, means Play Games is off. */
fun isProjectId(id: String) = id.isNotEmpty() && id.all { it in '0'..'9' }

private val GameId = Regex("[A-Za-z0-9_-]{10,}")

/** An achievement's or leaderboard's id, such as CgkI..., rather than nothing or a placeholder. */
fun isGameId(id: String) = GameId.matches(id) && !id.startsWith("YOUR", ignoreCase = true)

class TrainerApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Before any activity starts, because the SDK signs in by itself when it sees one.
        if (hasPlayGames()) PlayGamesSdk.initialize(this)
    }
}

/**
 * A cancelled task becomes a failure: this coroutine wasn't cancelled, and whoever waits should hear about it.
 * `late` gets a result nobody is waiting for any more.
 */
suspend fun <T> Task<T>.await(late: (T) -> Unit = {}): T = suspendCancellableCoroutine { waiting ->
    addOnCompleteListener(Runnable::run) { task ->
        val problem = task.exception ?: if (task.isCanceled) IOException("Play Games cancelled the request") else null
        if (problem != null) waiting.resumeWithException(problem) else waiting.resume(task.result) { _, value, _ -> late(value) }
    }
}

/** Play Games for the whole process: sync outlives the activity, so a save started on the way out can finish. */
class Games(private val context: Context, local: LocalSave, trees: () -> Map<String, Repertoire>) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val cloud = PlayCloud(context)
    val sync = Sync(cloud, local, scope, trees)

    /** The app is in front: whoever is signed in may have changed, and so may the save. */
    fun resume(activity: Activity) {
        cloud.attach(activity)
        sync.request()
    }

    fun stop() {
        if (sync.unsynced) sync.request()
    }

    /** A line or review is over. */
    fun finished() {
        scope.launch { sync.award() }
        sync.request()
    }

    /** The player pressed the button. False if they changed their mind or it didn't work. */
    suspend fun signIn(): Boolean = attempt { cloud.signIn() }.also { if (it == true) sync.request() } == true

    suspend fun achievements(): Intent? = attempt { cloud.achievements() }

    val hasLeaderboards = Leaderboard.entries.any { isGameId(context.getString(it.resource)) }

    suspend fun leaderboards(): Intent? = attempt { cloud.leaderboards() }
}

private val Achievement.resource get() = when (this) {
    Achievement.FirstLine -> R.string.achievement_first_line
    Achievement.FullSetup -> R.string.achievement_full_setup
    Achievement.CleanLine -> R.string.achievement_clean_line
    Achievement.HardLine -> R.string.achievement_hard_line
    Achievement.CleanBranch -> R.string.achievement_clean_branch
    Achievement.Adjust50 -> R.string.achievement_adjust_50
    Achievement.Recall50 -> R.string.achievement_recall_50
    Achievement.LongTerm25 -> R.string.achievement_long_term_25
    Achievement.Comeback -> R.string.achievement_comeback
    Achievement.Ready50 -> R.string.achievement_ready_50
    Achievement.Blitz10 -> R.string.achievement_blitz_10
    Achievement.Blitz30 -> R.string.achievement_blitz_30
    Achievement.Streak7 -> R.string.achievement_streak_7
    Achievement.Streak30 -> R.string.achievement_streak_30
}

private val Leaderboard.resource get() = when (this) {
    Leaderboard.BlitzBest -> R.string.leaderboard_blitz_best
    Leaderboard.TotalXp -> R.string.leaderboard_total_xp
}

private suspend fun <T> attempt(call: suspend () -> T): T? = try {
    call()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

private class PlayCloud(private val context: Context) : Cloud {
    private class Clients(val signIn: GamesSignInClient, val players: PlayersClient, val snapshots: SnapshotsClient, val achievements: AchievementsClient, val leaderboards: LeaderboardsClient)

    /** The SDK asks for an activity but its clients keep only the application, so holding on to them leaks nothing. */
    private var clients: Clients? = null

    fun attach(activity: Activity) {
        if (clients != null) return
        PlayGamesSdk.initialize(context) // again, because a process started for a backup skips TrainerApplication
        clients = Clients(
            PlayGames.getGamesSignInClient(activity),
            PlayGames.getPlayersClient(activity),
            PlayGames.getSnapshotsClient(activity),
            PlayGames.getAchievementsClient(activity),
            PlayGames.getLeaderboardsClient(activity),
        )
    }

    private fun ready() = clients ?: throw IOException("No activity yet")

    suspend fun signIn(): Boolean = ready().signIn.signIn().await().isAuthenticated

    suspend fun achievements(): Intent = ready().achievements.achievementsIntent.await()

    suspend fun leaderboards(): Intent = ready().leaderboards.allLeaderboardsIntent.await()

    override suspend fun player(): Player? {
        val games = clients ?: return null
        if (!games.signIn.isAuthenticated().await().isAuthenticated) return null
        return games.players.currentPlayer.await().let { Player(it.playerId, it.displayName) }
    }

    override suspend fun open(): Opened =
        opened(ready().snapshots.open(SnapshotName, true, SnapshotsClient.RESOLUTION_POLICY_MANUAL).await(::discard))

    // For both, the SDK keeps what it can't deliver and sends it later.
    override suspend fun unlock(achievement: Achievement) {
        val id = context.getString(achievement.resource)
        if (isGameId(id)) ready().achievements.unlock(id)
    }

    override suspend fun submit(board: Leaderboard, score: Long) {
        val id = context.getString(board.resource)
        if (isGameId(id)) ready().leaderboards.submitScore(id, score)
    }

    private fun opened(result: SnapshotsClient.DataOrConflict<Snapshot>): Opened =
        result.conflict?.let(::PlayConflict) ?: PlaySave(result.data ?: throw IOException("Play Games returned no saved game"))

    /** An answer that came after sync gave up on it: let go of what it opened. */
    private fun discard(result: SnapshotsClient.DataOrConflict<Snapshot>) {
        val open = result.conflict?.let { listOf(it.snapshot, it.conflictingSnapshot) } ?: listOfNotNull(result.data)
        open.forEach { runCatching { ready().snapshots.discardAndClose(it) } }
    }

    private fun change(description: String) = SnapshotMetadataChange.Builder().setDescription(description).build()

    private suspend fun Snapshot.contents(): ByteArray = withContext(Dispatchers.IO) { snapshotContents.readFully() }

    private inner class PlaySave(private val snapshot: Snapshot) : Opened.Save {
        override suspend fun read() = snapshot.contents()

        override suspend fun commit(data: ByteArray, description: String) {
            withContext(Dispatchers.IO) {
                if (!snapshot.snapshotContents.writeBytes(data)) throw IOException("Couldn't write the saved game")
            }
            ready().snapshots.commitAndClose(snapshot, change(description)).await()
        }

        override suspend fun close() {
            ready().snapshots.discardAndClose(snapshot).await()
        }
    }

    private inner class PlayConflict(private val conflict: SnapshotsClient.SnapshotConflict) : Opened.Conflict {
        override suspend fun read() = conflict.snapshot.contents() to conflict.conflictingSnapshot.contents()

        override suspend fun resolve(data: ByteArray, description: String): Opened {
            val merged = conflict.resolutionSnapshotContents
            withContext(Dispatchers.IO) {
                if (!merged.writeBytes(data)) throw IOException("Couldn't write the merged saved game")
            }
            return opened(
                ready().snapshots.resolveConflict(conflict.conflictId, conflict.snapshot.metadata.snapshotId, change(description), merged).await(::discard),
            )
        }

        override suspend fun close() {
            runCatching { conflict.resolutionSnapshotContents.parcelFileDescriptor.close() }
            val closing = listOf(conflict.snapshot, conflict.conflictingSnapshot).map { ready().snapshots.discardAndClose(it) }
            closing.forEach { attempt { it.await() } }
        }
    }
}
