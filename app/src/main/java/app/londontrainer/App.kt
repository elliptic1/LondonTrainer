package app.londontrainer

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.media.AudioAttributes
import android.media.SoundPool
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import com.tbse.london.Course
import com.tbse.london.Fx
import com.tbse.london.Opening
import com.tbse.london.Openings
import com.tbse.london.SettingsFile

fun epochDay() = LocalDate.now().toEpochDay()

/** Debug builds also offer openings whose content is still being written. */
fun Context.isDebuggable() = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

fun Context.readAsset(path: String) = assets.open(path).bufferedReader().use { it.readText() }

class Settings(private val prefs: SharedPreferences) {
    var sound by mutableStateOf(prefs.getBoolean("sound", true))
        private set
    var teach by mutableStateOf(prefs.getBoolean("teach", true))
        private set
    var board by mutableIntStateOf(prefs.getInt("board", 0).coerceIn(BoardThemes.indices))
        private set

    fun update(sound: Boolean = this.sound, teach: Boolean = this.teach, board: Int = this.board) {
        this.sound = sound
        this.teach = teach
        this.board = board
        prefs.edit().putBoolean("sound", sound).putBoolean("teach", teach).putInt("board", board).apply()
    }
}

/** One per process: built once off the main thread, and its SoundPool is never duplicated by an activity restart. */
class App private constructor(context: Context) {
    companion object {
        @Volatile private var instance: App? = null
        fun get(context: Context): App = instance ?: synchronized(this) {
            instance ?: App(context.applicationContext).also { instance = it }
        }
    }

    val openings = Openings(context::readAsset)
    private val prefs = context.getSharedPreferences(SettingsFile, Context.MODE_PRIVATE)
    val settings = Settings(prefs)
    val analytics = Analytics(context)
    private val store = ProgressStore({ context.getSharedPreferences(it, Context.MODE_PRIVATE) }, context::readAsset)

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

    /** The opening's course if it's already loaded, so switching back to it needs no loading screen. */
    fun loaded(opening: Opening): Course? = courses[opening.id]

    /** An opening's tree and the player's progress in it, loaded once. London's tree is large: call this off the main thread. */
    fun course(opening: Opening): Course =
        courses.computeIfAbsent(opening.id) { Course(opening, openings.tree(opening), store.memory(opening, epochDay())) }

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
