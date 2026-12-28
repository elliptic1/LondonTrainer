package app.londontrainer

/**
 * All for London, the only finished opening. `id` is shared by the saved badges ("a:" + id), games.xml ("achievement_" + id) and
 * the iPhone app. Never change one.
 */
enum class Achievement(val id: String, val points: Int, val title: String, val description: String) {
    FirstLine("first_line", 25, "First London", "Finish your first line."),
    FullSetup("full_setup", 50, "The Whole Setup", "Get all eight setup moves on the board in one line."),
    CleanLine("clean_line", 50, "By Heart", "Finish a line with no hints or mistakes."),
    HardLine("hard_line", 75, "No Training Wheels", "Finish a line in Hard mode with no mistakes."),
    CleanBranch("clean_branch", 75, "No Surprises", "Finish a Branch Drill with no hints or mistakes."),
    Adjust50("adjust_50", 75, "Flexible", "Answer 50 of Black’s surprises from memory."),
    Recall50("recall_50", 75, "Fifty Positions", "Know 50 positions from memory."),
    LongTerm25("long_term_25", 100, "It Sticks", "Make 25 positions long-term."),
    Comeback("comeback", 75, "Lesson Learned", "Turn a position you once got wrong into a long-term one."),
    Ready50("ready_50", 100, "Halfway Ready", "Reach 50% London readiness."),
    Blitz10("blitz_10", 50, "Quick Thinking", "Survive 10 moves in Blitz Survival."),
    Blitz30("blitz_30", 100, "Second Nature", "Survive 30 moves in Blitz Survival."),
    Streak7("streak_7", 50, "A Week of London", "Practice seven days in a row."),
    Streak30("streak_30", 100, "Habit Formed", "Practice 30 days in a row.");

    /** How it's saved among [Progress.badges]. */
    val badge get() = "a:$id"
}

/**
 * Everything earned so far: badges, which stay earned, and what saved progress alone shows, so that what was learned
 * before achievements existed counts. Asking again changes nothing. What goes by known positions waits until the tree is loaded.
 */
fun earned(progress: Progress, rep: Repertoire? = null): Set<Achievement> = Achievement.entries.filterTo(LinkedHashSet()) { a ->
    a.badge in progress.badges || when (a) {
        Achievement.FirstLine -> progress.lines >= 1
        Achievement.CleanLine -> progress.cleanLines >= 1
        Achievement.Adjust50 -> progress.adjustments >= 50
        Achievement.Recall50 -> rep != null && progress.known(rep) >= 50
        Achievement.LongTerm25 -> rep != null && progress.known(rep, MasteredBox) >= 25
        Achievement.Comeback -> progress.cards.values.any { it.lapses > 0 && it.box >= MasteredBox }
        Achievement.Ready50 -> rep != null && progress.cards.isNotEmpty() && rep.overall(Memory(progress).readiness(rep)) >= 0.5
        Achievement.Blitz10 -> progress.blitzBest >= 10
        Achievement.Blitz30 -> progress.blitzBest >= 30
        Achievement.Streak7 -> progress.bestStreak >= 7
        Achievement.Streak30 -> progress.bestStreak >= 30
        // Only the moment itself shows these: see Drill.
        Achievement.FullSetup, Achievement.HardLine, Achievement.CleanBranch -> false
    }
}

/** Positions of this tree known from memory. Ones only an older tree had don't count. */
fun Progress.known(rep: Repertoire, box: Int = 1) = cards.count { (key, card) -> card.box >= box && key in rep.idByKey }
