package app.londontrainer

import android.content.Context
import android.os.Bundle
import com.google.firebase.analytics.FirebaseAnalytics
import com.tbse.london.Drill
import com.tbse.london.LondonId
import com.tbse.london.Session

/** Anonymous usage events for Google Analytics for Firebase. Never pass anything personal. */
class Analytics(context: Context) {
    private val fa = FirebaseAnalytics.getInstance(context)

    /** The opening being studied (its id, such as "london"): a user property, and a parameter on every event. */
    var opening: String = LondonId
        set(value) {
            field = value
            fa.setUserProperty("opening", value)
        }

    private fun log(event: String, vararg params: Pair<String, Any>) = fa.logEvent(event, Bundle().apply {
        putString("opening", opening)
        for ((k, v) in params) when (v) {
            is String -> putString(k, v.take(100)) // GA truncates longer values
            is Int -> putLong(k, v.toLong())
            is Boolean -> putLong(k, if (v) 1 else 0) // GA has no boolean type
        }
    })

    fun screen(name: String) = log(FirebaseAnalytics.Event.SCREEN_VIEW, FirebaseAnalytics.Param.SCREEN_NAME to name, FirebaseAnalytics.Param.SCREEN_CLASS to name)

    fun openingSelected(id: String) {
        opening = id
        log("opening_select")
    }

    fun lessonStart(session: Session) =
        log("lesson_start", "line" to session.title, "mode" to if (session is Session.Review) "review" else "line")

    /** `hinted`: a correct answer that needed a hint first. */
    fun quizAnswer(correct: Boolean, hinted: Boolean = false) = log("quiz_answer", "correct" to correct, "hinted" to hinted)

    /** A line ends in lesson_complete; a review session in drill_complete with its score. */
    fun finished(drill: Drill) {
        if (drill.session is Session.Review) {
            log("drill_complete", "score" to maxOf(0, drill.total - drill.mistakes), "positions" to drill.total, "mistakes" to drill.mistakes, "clean" to (drill.mistakes == 0 && !drill.assisted))
        } else {
            log("lesson_complete", "line" to drill.session.title, "mistakes" to drill.mistakes, "learned" to drill.learned, "clean" to (drill.mistakes == 0 && drill.learned == 0 && !drill.assisted))
        }
    }
}
