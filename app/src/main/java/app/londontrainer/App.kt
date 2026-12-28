package app.londontrainer

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.media.AudioAttributes
import android.media.SoundPool
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

fun epochDay() = LocalDate.now().toEpochDay()

/** Debug builds also offer openings whose content is still being written. */
fun Context.isDebuggable() = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

fun Context.readAsset(path: String) = assets.open(path).bufferedReader().use { it.readText() }

class Settings(private val prefs: SharedPreferences, private val changed: () -> Unit = {}) {
    var saved by mutableStateOf(
        SavedSettings(
            prefs.getBoolean("sound", true),
            prefs.getBoolean("teach", true),
            prefs.getInt("board", 0),
            // Changed before changes were dated: older than any dated change, but newer than a phone's defaults.
            prefs.getLong("settingsAt", if (prefs.contains("board")) 1 else 0),
            prefs.getBoolean("hardMode", false),
        ),
    )
        private set
    val sound get() = saved.sound
    val teach get() = saved.teach
    val hard get() = saved.hard
    val board get() = saved.board.coerceIn(BoardThemes.indices) // a newer version on another phone may have more boards

    private fun save(next: SavedSettings) {
        saved = next
        prefs.edit().putBoolean("sound", next.sound).putBoolean("teach", next.teach).putInt("board", next.board).putLong("settingsAt", next.at).putBoolean("hardMode", next.hard).apply()
    }

    fun update(sound: Boolean = this.sound, teach: Boolean = this.teach, board: Int = this.board, hard: Boolean = this.hard) {
        if (sound == this.sound && teach == this.teach && board == this.board && hard == this.hard) return
        save(SavedSettings(sound, teach, board, maxOf(saved.at + 1, System.currentTimeMillis()), hard))
        changed()
    }

    /** Whichever phone changed them last decides. */
    fun merge(other: SavedSettings) {
        if (other.at > saved.at) save(other)
    }
}

/** One per process: built once off the main thread, and its SoundPool is never duplicated by an activity restart. */
class App private constructor(context: Context) {
    companion object {
        @Volatile private var instance: App? = null
        /** The app if it has finished loading: never waits. */
        val loaded: App? get() = instance
        fun get(context: Context): App = instance ?: synchronized(this) {
            instance ?: App(context.applicationContext).also { instance = it }
        }
    }

    val openings = Openings(context::readAsset)
    private val prefs = context.getSharedPreferences(SettingsFile, Context.MODE_PRIVATE)
    val settings: Settings = Settings(prefs) { games?.sync?.request() }
    val analytics = Analytics(context)
    private val store = ProgressStore(
        { context.getSharedPreferences(it, Context.MODE_PRIVATE) }, context::readAsset, deviceId(File(context.noBackupFilesDir, "device")),
    )

    /** Every opening's progress, one live copy each: sync and the screens change the same one, so neither can overwrite the other. */
    private val memories = openings.all.associate { it.id to store.memory(it, epochDay()) }

    /** The picker's choices: finished openings, plus unfinished ones in debug builds. */
    val offered = openings.offered(withIncomplete = context.isDebuggable())

    /** The opening being studied, remembered between launches. */
    var opening by mutableStateOf(openings.choose(prefs.getString(OpeningKey, null), offered))
        private set

    init {
        analytics.opening = opening.id
    }

    fun select(choice: Opening) {
        if (choice == opening || choice !in offered) return
        opening = choice
        prefs.edit().putString(OpeningKey, choice.id).apply()
        analytics.openingSelected(choice.id)
    }

    private val courses = ConcurrentHashMap<String, Course>()

    val rewards = Rewards(memories.filterKeys { id -> offered.any { it.id == id } }, { courses.mapValues { it.value.rep } }, analytics::reward)

    fun setHard(on: Boolean) {
        if (on == settings.hard) return
        settings.update(hard = on)
        analytics.hardMode(on)
    }

    /** A line, a round or a run is over. True if it brought news to celebrate. */
    fun finished(): Boolean = rewards.finish(opening.id).also { games?.finished() }

    /** The opening's course if it's already loaded, so switching back to it needs no loading screen. */
    fun loaded(opening: Opening): Course? = courses[opening.id]

    /** Null until the Play Console ids are filled in: see docs/PLAY_GAMES.md. */
    val games: Games? = if (context.hasPlayGames()) Games(context, LocalSave(memories, settings, prefs, { rewards.beforeMerge() }, { rewards.catchUp() })) { courses.mapValues { it.value.rep } } else null

    /** An opening's tree and the player's progress in it. The tree is loaded once. London's tree is large: call this off the main thread. */
    fun course(opening: Opening): Course =
        courses.computeIfAbsent(opening.id) { Course(opening, openings.tree(opening), memories.getValue(opening.id)) }

    private val pool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        .build()
    private val sounds = mapOf(
        Fx.Move to R.raw.fx_move, Fx.Capture to R.raw.fx_capture, Fx.Castle to R.raw.fx_castle,
        Fx.Wrong to R.raw.fx_wrong, Fx.Right to R.raw.fx_right, Fx.Done to R.raw.fx_done,
    ).mapValues { pool.load(context, it.value, 1) }

    fun play(fx: Fx) {
        if (settings.sound) pool.play(sounds.getValue(fx), 1f, 1f, 1, 0, 1f)
    }
}
