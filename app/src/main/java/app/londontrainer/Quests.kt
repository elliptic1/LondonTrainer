package app.londontrainer

/** One of the day's three. `id` is only for analytics: a finished quest is saved as a bit for its day. */
class Quest(val id: String, val title: String, val goal: Int, val done: (Tally) -> Int)

private val Moves = listOf(
    Quest("recall_15", "Play 15 moves from memory", 15) { it.recalled },
    Quest("adjust_5", "Answer 5 of Black’s surprises from memory", 5) { it.adjustments },
    Quest("recall_25", "Play 25 moves from memory", 25) { it.recalled },
)
private val Lines = listOf(
    Quest("lines_2", "Finish 2 lines", 2) { it.lines },
    Quest("clean_line", "Finish a line with no hints or mistakes", 1) { it.cleanLines },
)
private val Challenges = listOf(
    Quest("branch_drill", "Finish a Branch Drill", 1) { it.branches },
    Quest("blitz_15", "Survive 15 Blitz moves", 15) { it.blitzMoves },
)

/** The day's quests: the same on every phone, and never dependent on having reviews due. */
fun dailyQuests(day: Long): List<Quest> = listOf(Moves[day.mod(3)], Lines[day.mod(2)], Challenges[day.floorDiv(2).mod(2)])

/** What every phone did that day. */
fun Progress.tallyOn(day: Long) = tallies[day]?.values?.fold(Tally(), Tally::plus) ?: Tally()

fun Progress.questDone(day: Long, slot: Int) = (days[day] ?: 0) shr slot and 1 != 0

/** A long-term goal within one opening. Reaching it earns a badge that stays. `count` is null while the tree it needs isn't loaded. */
class Milestone(val id: String, val title: String, val goal: Int, val reward: Int, val count: (Progress, Repertoire?) -> Int?)

/** Tiers are (goal, XP). */
private fun ladder(id: String, title: (Int) -> String, vararg tiers: Pair<Int, Int>, count: (Progress, Repertoire?) -> Int?) =
    tiers.map { (goal, xp) -> Milestone("$id-$goal", title(goal), goal, xp, count) }

/** By kind, each with its tiers in order. Never change an id: the badge is saved under it. */
val MilestoneLadders: List<List<Milestone>> = listOf(
    ladder("recall", { "Know $it positions from memory" }, 10 to 100, 50 to 200, 150 to 400, 400 to 800) { p, rep -> rep?.let { p.known(it) } },
    ladder("long", { "Make $it positions long-term" }, 10 to 150, 50 to 300, 200 to 800) { p, rep -> rep?.let { p.known(it, MasteredBox) } },
    ladder("lines", { "Finish $it lines" }, 10 to 100, 50 to 250, 200 to 600) { p, _ -> p.lines },
    ladder("adjust", { "Answer $it of Black’s surprises from memory" }, 50 to 200, 250 to 500) { p, _ -> p.adjustments },
    ladder("blitz", { "Survive $it moves in one Blitz run" }, 15 to 100, 40 to 300) { p, _ -> p.blitzBest },
    ladder("days", { "Practice on $it days" }, 7 to 100, 30 to 300, 100 to 800) { p, _ -> p.days.size },
)

val Milestones = MilestoneLadders.flatten()

/**
 * Marks every quest, milestone and achievement this progress shows is done. They stay done, so it runs on every change,
 * before anything (a streak, a card) can slip back. Paid by being marked, so doing it again pays nothing.
 */
fun Progress.settled(rep: Repertoire? = null): Progress {
    val quests = tallies.keys.mapNotNull { day ->
        val tally = tallyOn(day)
        val old = days[day] ?: 0
        val mask = dailyQuests(day).foldIndexed(old) { slot, m, quest -> if (quest.done(tally) >= quest.goal) m or (1 shl slot) else m }
        if (mask == old) null else day to mask
    }
    val new = Milestones.filter { it.id !in badges && (it.count(this, rep) ?: 0) >= it.goal }.map { it.id } +
        earned(this, rep).map { it.badge }.filter { it !in badges }
    return if (quests.isEmpty() && new.isEmpty()) this else copy(days = days + quests, badges = badges + new)
}
