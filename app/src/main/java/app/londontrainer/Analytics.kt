package app.londontrainer

import android.content.Context
import android.os.Bundle
import com.google.firebase.analytics.FirebaseAnalytics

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

    fun lessonStart(title: String, mode: String, hard: Boolean) = log("lesson_start", "line" to title, "mode" to mode, "hard_mode" to hard)

    /** `hinted`: a correct answer that needed a hint first. */
    fun quizAnswer(correct: Boolean, hinted: Boolean = false) = log("quiz_answer", "correct" to correct, "hinted" to hinted)

    /** A line ends in lesson_complete; a review or Branch Drill in drill_complete with its score. */
    fun finished(drill: Drill) {
        if (drill.session is Session.Cards) {
            log("drill_complete", "mode" to drill.session.mode, "hard_mode" to drill.hard, "score" to maxOf(0, drill.total - drill.mistakes), "positions" to drill.total, "mistakes" to drill.mistakes, "clean" to (drill.mistakes == 0 && !drill.assisted))
        } else {
            log("lesson_complete", "hard_mode" to drill.hard, "line" to drill.session.title, "mistakes" to drill.mistakes, "learned" to drill.learned, "clean" to (drill.mistakes == 0 && drill.learned == 0 && !drill.assisted))
        }
    }

    fun blitzFinished(end: BlitzEnd, hard: Boolean) =
        log("blitz_complete", "streak" to end.streak, "best" to end.best, "reason" to end.reason.id, "new_best" to end.newBest, "hard_mode" to hard)

    fun hardMode(on: Boolean) = log("hard_mode_set", "enabled" to on)

    fun reward(reward: Reward) = when (reward) {
        is Reward.LevelUp -> log("level_up", "level" to reward.level)
        is Reward.QuestDone -> log("quest_complete", "id" to reward.id, "kind" to reward.kind)
        is Reward.Unlocked -> log("achievement_unlock", "id" to reward.achievement.id)
    }

    /** Only whether it worked: never who signed in. */
    fun playGamesSignIn(success: Boolean) = log("play_games_sign_in", "success" to success)
}

/** The "mode" of lesson events. */
val Session.mode get() = when (this) {
    is Session.Line -> "line"
    is Session.Review -> "review"
    is Session.Branch -> "branch"
}
const val BlitzMode = "blitz"
