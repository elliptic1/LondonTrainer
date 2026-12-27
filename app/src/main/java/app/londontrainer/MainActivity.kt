package app.londontrainer

import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.Alignment
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.tbse.london.Drill
import com.tbse.london.Fx
import com.tbse.london.Session
import com.tbse.london.practiceTitle

private const val ReviewSize = 12

private sealed interface Screen {
    data object Home : Screen
    data object Guide : Screen
    data object Settings : Screen
    data object Progress : Screen
    data object Explore : Screen
    class Drilling(val drill: Drill) : Screen
}

/** Guide and Settings survive process death; a drill in progress returns home (its answers are already saved). */
private val ScreenSaver = Saver<Screen, String>(
    save = { when (it) { Screen.Guide -> "guide"; Screen.Settings -> "settings"; Screen.Progress -> "progress"; Screen.Explore -> "explore"; else -> "home" } },
    restore = { when (it) { "guide" -> Screen.Guide; "settings" -> Screen.Settings; "progress" -> Screen.Progress; "explore" -> Screen.Explore; else -> Screen.Home } },
)

/** Intent extra naming the opening a review reminder belongs to. */
const val OpeningExtra = "opening"

class MainActivity : ComponentActivity() {
    private val today = mutableLongStateOf(epochDay())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only a fresh launch: a recreated activity keeps whatever was picked since.
        val requested = if (savedInstanceState == null) intent.getStringExtra(OpeningExtra) else null
        // No enableEdgeToEdge(): it calls the system-bar color APIs Android 15 deprecated. Targeting 35+,
        // the system draws edge to edge by itself and every screen pads by WindowInsets.safeDrawing;
        // older versions keep classic opaque bars (status bar color = colorPrimaryDark in the theme).
        volumeControlStream = AudioManager.STREAM_MUSIC // volume keys set the move sounds, not the ringer
        setContent {
            val ctx = LocalContext.current
            val colors = darkColorScheme(
                primary = Palette.Green,
                background = Palette.Felt,
                surface = Palette.Felt,
                surfaceContainerHigh = Palette.Raised, // dialogs: the app's grey, not Material's default purple tint
                onSurfaceVariant = Palette.Muted,
                onBackground = Palette.Text,
                onSurface = Palette.Text,
            )
            MaterialTheme(colorScheme = colors) {
                Surface(Modifier.fillMaxSize()) {
                    val app by produceState<App?>(null) {
                        value = withContext(Dispatchers.IO) { App.get(ctx) }.also { app ->
                            val context = ctx.applicationContext
                            app.openings.all.forEach { Reminders(context, it.id).reschedule(it in app.offered) }
                            requested?.let(app.openings::byId)?.let(app::select)
                        }
                    }
                    val loaded = app
                    if (loaded == null) Loading() else Root(loaded, today.longValue)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        today.longValue = epochDay() // the app can sit open past midnight
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = Palette.Green)
    }
}

@Composable
private fun Root(app: App, today: Long) {
    var screen by rememberSaveable(stateSaver = ScreenSaver) { mutableStateOf<Screen>(Screen.Home) }
    val opening = app.opening
    // Each opening's tree loads once, off the main thread; going back to one already loaded is instant.
    val loading by produceState(app.loaded(opening), opening) {
        value = app.loaded(opening) ?: withContext(Dispatchers.IO) { app.course(opening) }
    }
    val course = app.loaded(opening) ?: loading?.takeIf { it.opening == opening } ?: return Loading()
    val due = remember(course, course.memory.cards, today) { course.memory.dueIds(course.rep, today) }
    val picker = @Composable { OpeningPicker(course.opening, app.offered, app::select) }

    fun start(session: Session) {
        app.analytics.lessonStart(session)
        var taught = 0
        lateinit var drill: Drill
        // The drill's sound cues double as its analytics hooks; a move copied from a teaching arrow isn't an answer.
        drill = Drill(course, session, app.settings.teach, today, fx = { fx ->
            app.play(fx)
            when (fx) {
                Fx.Right -> if (drill.learned == taught) app.analytics.quizAnswer(true, hinted = drill.hints > 0) else taught = drill.learned
                Fx.Wrong -> app.analytics.quizAnswer(false)
                Fx.Done -> app.analytics.finished(drill)
                else -> {}
            }
        })
        screen = Screen.Drilling(drill)
    }
    fun review() = start(Session.Review(due.take(ReviewSize)))

    BackHandler(screen != Screen.Home) { screen = Screen.Home }
    LaunchedEffect(screen) {
        app.analytics.screen(when (screen) { Screen.Home -> "Home"; Screen.Guide -> "Guide"; Screen.Settings -> "Settings"; Screen.Progress -> "Progress"; Screen.Explore -> "Explore"; is Screen.Drilling -> "Drill" })
    }

    Crossfade(screen, animationSpec = tween(140), label = "screen") { shown ->
        when (shown) {
            Screen.Home -> HomeScreen(
                course, app.offered, app::select, today, due.size,
                onReview = ::review,
                onLine = { start(it?.let { g -> Session.Line(g.name, g.prefix) } ?: Session.Line()) },
                onGuide = { screen = Screen.Guide },
                onSettings = { screen = Screen.Settings },
                onProgress = { screen = Screen.Progress },
                onExplore = { screen = Screen.Explore },
            )
            Screen.Progress -> ProgressScreen(course, today, picker, onDrill = { start(Session.Review(it, "Weak spots")) }) { screen = Screen.Home }
            Screen.Explore -> ExplorerScreen(
                course, today, BoardThemes[app.settings.board], picker,
                onPractice = { start(Session.Line(practiceTitle(course.rep, it), it)) },
            ) { screen = Screen.Home }
            Screen.Guide -> GuideScreen(course, BoardThemes[app.settings.board]) { screen = Screen.Home }
            Screen.Settings -> SettingsScreen(app.settings, course) { screen = Screen.Home }
            is Screen.Drilling -> DrillScreen(
                shown.drill,
                BoardThemes[app.settings.board],
                due.size,
                onBack = { screen = Screen.Home },
                onRestart = { start(shown.drill.session) },
                onReview = ::review,
                onNextLine = { start(shown.drill.session) },
            )
        }
    }
}
