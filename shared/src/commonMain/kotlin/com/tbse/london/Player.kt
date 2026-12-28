package com.tbse.london

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Things that are counted. The names are saved: never rename one. */
object Tally {
    const val Xp = "xp"
    const val Moves = "moves" // from memory, first try
    const val Adjustments = "adjustments" // the same, away from the standard plan
    const val Lines = "lines"
    const val CleanLines = "clean"
    const val Branches = "branches"
    const val BlitzMoves = "blitz"
}

/** XP for each thing. Changing a quest reward changes past totals too, because quest XP isn't stored. */
object Xp {
    const val Recalled = 10
    const val Helped = 4 // copied from an arrow, or found after a hint or a mistake
    const val Line = 30
    const val Clean = 20
    const val PerCard = 5
    const val MaxCards = 40
    const val PerStreakDay = 10
    const val MaxStreakDays = 7
    const val BlitzMove = 5
    const val BlitzBest = 25
    const val Daily = 40
}

/** Total XP needed to reach a level: 0, 100, 250, 450, 700... Each level takes 50 more than the last. */
fun xpForLevel(level: Int): Long = 25L * (level - 1) * (level + 2)

fun levelAt(xp: Long): Int {
    var level = 1
    while (xpForLevel(level + 1) <= xp) level++
    return level
}

fun rankName(level: Int) = when {
    level < 5 -> "Pawn"
    level < 10 -> "Knight"
    level < 15 -> "Bishop"
    level < 25 -> "Rook"
    level < 40 -> "Queen"
    else -> "King"
}

/** A short goal for one day. */
class DailyQuest(val title: String, val tally: String, val target: Int)

private val DailySlots = listOf(
    listOf(
        DailyQuest("Play 15 moves from memory", Tally.Moves, 15),
        DailyQuest("Answer 5 of Black’s surprises from memory", Tally.Adjustments, 5),
        DailyQuest("Play 25 moves from memory", Tally.Moves, 25),
    ),
    listOf(DailyQuest("Finish 2 lines", Tally.Lines, 2), DailyQuest("Finish a line with no hints or mistakes", Tally.CleanLines, 1)),
    listOf(DailyQuest("Finish a Branch Drill", Tally.Branches, 1), DailyQuest("Survive 15 Blitz moves", Tally.BlitzMoves, 15)),
)

/** The same three quests on every device, chosen by the date alone. */
fun dailyQuests(day: Long): List<DailyQuest> = listOf(
    DailySlots[0][day.mod(3)],
    DailySlots[1][day.mod(2)],
    DailySlots[2][(day.floorDiv(2)).mod(2)],
)

/** What the longer quests and achievements look at. */
class Facts(val recalled: Int, val mastered: Int, val readiness: Double, val comeback: Boolean)

fun facts(rep: Repertoire, memory: Memory, today: Long): Facts {
    val stats = stats(rep, memory.cards, today)
    return Facts(
        recalled = stats.growing + stats.mastered,
        mastered = stats.mastered,
        readiness = rep.overall(memory.readiness(rep)),
        comeback = memory.cards.values.any { it.lapses > 0 && it.box >= MasteredBox },
    )
}

/** A longer quest: one step of a ladder. The id is saved: never rename one. */
enum class Milestone(val id: String, val track: String, val title: String, val target: Int, val xp: Int) {
    Recall10("recall-10", "recall", "Know 10 positions from memory", 10, 100),
    Recall50("recall-50", "recall", "Know 50 positions from memory", 50, 200),
    Recall150("recall-150", "recall", "Know 150 positions from memory", 150, 400),
    Recall400("recall-400", "recall", "Know 400 positions from memory", 400, 800),
    Long10("long-10", "long", "Make 10 positions long-term", 10, 150),
    Long50("long-50", "long", "Make 50 positions long-term", 50, 300),
    Long200("long-200", "long", "Make 200 positions long-term", 200, 800),
    Lines10("lines-10", "lines", "Finish 10 lines", 10, 100),
    Lines50("lines-50", "lines", "Finish 50 lines", 50, 250),
    Lines200("lines-200", "lines", "Finish 200 lines", 200, 600),
    Adjust50("adjust-50", "adjust", "Answer 50 of Black’s surprises from memory", 50, 200),
    Adjust250("adjust-250", "adjust", "Answer 250 of Black’s surprises from memory", 250, 500),
    Blitz15("blitz-15", "blitz", "Survive 15 moves in one Blitz run", 15, 100),
    Blitz40("blitz-40", "blitz", "Survive 40 moves in one Blitz run", 40, 300),
    Days7("days-7", "days", "Practice on 7 days", 7, 100),
    Days30("days-30", "days", "Practice on 30 days", 30, 300),
    Days100("days-100", "days", "Practice on 100 days", 100, 800);

    fun progress(player: PlayerState, facts: Facts): Int = when (track) {
        "recall" -> facts.recalled
        "long" -> facts.mastered
        "lines" -> player.total(Tally.Lines).toInt()
        "adjust" -> player.total(Tally.Adjustments).toInt()
        "blitz" -> player.blitz
        else -> player.days.size
    }
}

/** `gameCenterId` must match App Store Connect: tools/game_center.mjs creates them from this list. */
enum class Achievement(val id: String, val points: Int, val title: String, val detail: String) {
    FirstLine("first_line", 25, "First London", "Finish your first line."),
    FullSetup("full_setup", 50, "The Whole Setup", "Get all eight setup moves on the board in one line."),
    CleanLine("clean_line", 50, "By Heart", "Finish a line with no hints or mistakes."),
    HardLine("hard_line", 75, "No Training Wheels", "Finish a line in Hard mode with no mistakes."),
    CleanBranch("clean_branch", 75, "No Surprises", "Finish a Branch Drill with no hints or mistakes."),
    Adjust50("adjust_50", 75, "Flexible", "Answer 50 of Black’s surprises from memory."),
    Recall50("recall_50", 75, "Fifty Positions", "Know 50 positions from memory."),
    Mastered25("long_term_25", 100, "It Sticks", "Make 25 positions long-term."),
    Comeback("comeback", 75, "Lesson Learned", "Turn a position you once got wrong into a long-term one."),
    Ready50("ready_50", 100, "Halfway Ready", "Reach 50% London readiness."),
    Blitz10("blitz_10", 50, "Quick Thinking", "Survive 10 moves in Blitz Survival."),
    Blitz30("blitz_30", 100, "Second Nature", "Survive 30 moves in Blitz Survival."),
    Streak7("streak_7", 50, "A Week of London", "Practice seven days in a row."),
    Streak30("streak_30", 100, "Habit Formed", "Practice 30 days in a row.");

    val gameCenterId get() = "com.tbse.london.$id"

    /** Achievements about a single run are awarded when it ends; this covers the ones that can be worked out any time. */
    internal fun earned(player: PlayerState, facts: Facts): Boolean = when (this) {
        FirstLine -> player.total(Tally.Lines) >= 1
        CleanLine -> player.total(Tally.CleanLines) >= 1
        FullSetup, HardLine, CleanBranch -> false
        Adjust50 -> player.total(Tally.Adjustments) >= 50
        Recall50 -> facts.recalled >= 50
        Mastered25 -> facts.mastered >= 25
        Comeback -> facts.comeback
        Ready50 -> facts.readiness >= 0.5
        Blitz10 -> player.blitz >= 10
        Blitz30 -> player.blitz >= 30
        Streak7 -> player.bestStreak >= 7
        Streak30 -> player.bestStreak >= 30
    }
}

object Leaderboards {
    const val Blitz = "com.tbse.london.blitz_best"
    const val TotalXp = "com.tbse.london.total_xp"
}

/** Counts per install, then per [Tally]. Each install only raises its own, so two devices' work adds up. */
typealias Counts = Map<String, Map<String, Long>>

internal fun Counts.total(tally: String) = values.sumOf { it[tally] ?: 0L }

internal fun Counts.plus(device: String, tally: String, n: Long): Counts {
    val mine = this[device].orEmpty()
    return this + (device to mine + (tally to (mine[tally] ?: 0L) + n))
}

internal fun mergeCounts(a: Counts, b: Counts): Counts = (a.keys + b.keys).associateWith { device ->
    val x = a[device].orEmpty()
    val y = b[device].orEmpty()
    (x.keys + y.keys).associateWith { maxOf(x[it] ?: 0L, y[it] ?: 0L) }
}

/** Everything about the player that isn't one opening's review schedule. Every part only grows, so merging loses nothing. */
data class PlayerState(
    val counts: Counts = emptyMap(),
    /** Days practiced, each with a bit set for every daily quest finished. */
    val days: Map<Long, Int> = emptyMap(),
    /** Counts for [tallyDay] only, for that day's quests. */
    val tallyDay: Long = Long.MIN_VALUE,
    val tally: Counts = emptyMap(),
    /** Ids of finished milestones and achievements ("a:" first). Unknown ones, from a newer version, are kept. */
    val done: Set<String> = emptySet(),
    /** Longest Blitz Survival run. */
    val blitz: Int = 0,
) {
    fun total(tally: String) = counts.total(tally)

    /** Quest XP is worked out rather than counted, so finishing one quest on two devices pays once. */
    val xp: Long get() = total(Tally.Xp) +
        days.values.sumOf { it.countOneBits() }.toLong() * Xp.Daily +
        Milestone.entries.filter { it.id in done }.sumOf { it.xp }

    val level get() = levelAt(xp)

    fun has(achievement: Achievement) = "a:${achievement.id}" in done

    fun today(tally: String, day: Long): Long = if (tallyDay == day) this.tally.total(tally) else 0

    /** Days in a row up to today. A streak survives until a full day is skipped. */
    fun streakOn(today: Long): Int {
        var day = if (today in days) today else today - 1
        var n = 0
        while (day-- in days) n++
        return n
    }

    val bestStreak: Int get() {
        var best = 0
        var run = 0
        var last = Long.MIN_VALUE
        for (day in days.keys.sorted()) {
            run = if (day == last + 1) run + 1 else 1
            best = maxOf(best, run)
            last = day
        }
        return best
    }

    fun merge(other: PlayerState): PlayerState {
        val newer = if (other.tallyDay > tallyDay) other else this
        return PlayerState(
            counts = mergeCounts(counts, other.counts),
            days = (days.keys + other.days.keys).associateWith { (days[it] ?: 0) or (other.days[it] ?: 0) },
            tallyDay = newer.tallyDay,
            tally = if (tallyDay == other.tallyDay) mergeCounts(tally, other.tally) else newer.tally,
            done = done + other.done,
            blitz = maxOf(blitz, other.blitz),
        )
    }
}

/** Something to celebrate once a run is over. `id` is empty for a level-up. */
class News(val kind: Kind, val title: String, val detail: String, val id: String = "") {
    enum class Kind { Level, Quest, Achievement }
}

/** `device` names this install in the counters. It is random and never leaves the player's own saves. */
class Player(state: PlayerState, private var device: String, private val persist: (PlayerState, String) -> Unit = { _, _ -> }) {
    var state by mutableStateOf(state)
        private set

    private val unread = ArrayList<News>()
    val news: List<News> get() = unread.toList()

    fun clearNews() = unread.clear()

    /** Applies a change, then pays for any daily quest it finished. Returns the XP gained. */
    private fun change(today: Long, next: PlayerState): Int {
        val before = state
        var after = next
        dailyQuests(today).forEachIndexed { i, quest ->
            val bits = after.days[today] ?: 0
            if (bits and (1 shl i) == 0 && after.today(quest.tally, today) >= quest.target) {
                after = after.copy(days = after.days + (today to (bits or (1 shl i))))
                unread += News(News.Kind.Quest, "Daily quest done", "${quest.title} · +${Xp.Daily} XP", "daily")
            }
        }
        state = after
        val level = after.level
        if (level > before.level) {
            unread.removeAll { it.kind == News.Kind.Level }
            unread.add(0, News(News.Kind.Level, "Level $level", if (rankName(level) != rankName(before.level)) "You’re a ${rankName(level)} now." else "${rankName(level)} rank"))
        }
        persist(after, device)
        return (after.xp - before.xp).toInt()
    }

    private fun PlayerState.add(today: Long, tally: String, n: Int): PlayerState {
        val sameDay = if (tallyDay == today) this.tally else emptyMap()
        return copy(counts = counts.plus(device, tally, n.toLong()), tallyDay = today, tally = sameDay.plus(device, tally, n.toLong()))
    }

    private fun PlayerState.xp(today: Long, n: Int) = add(today, Tally.Xp, n)

    /** The first right answer of the day keeps the streak going, and a longer streak pays more. */
    private fun PlayerState.practiced(today: Long): PlayerState {
        if (today in days) return this
        val marked = copy(days = days + (today to 0))
        return marked.xp(today, Xp.PerStreakDay * minOf(marked.streakOn(today), Xp.MaxStreakDays))
    }

    /** A right move. `recalled` if it was found first time with no help. */
    fun moved(recalled: Boolean, adjustment: Boolean, today: Long): Int {
        var next = state.practiced(today).xp(today, if (recalled) Xp.Recalled else Xp.Helped)
        if (recalled) next = next.add(today, Tally.Moves, 1)
        if (recalled && adjustment) next = next.add(today, Tally.Adjustments, 1)
        return change(today, next)
    }

    fun lineDone(clean: Boolean, hard: Boolean, fullSetup: Boolean, today: Long): Int {
        var next = state.add(today, Tally.Lines, 1).xp(today, Xp.Line + if (clean) Xp.Clean else 0)
        if (clean) next = next.add(today, Tally.CleanLines, 1)
        val gained = change(today, next)
        if (fullSetup) award(Achievement.FullSetup)
        if (clean && hard) award(Achievement.HardLine)
        return gained
    }

    fun cardsDone(positions: Int, clean: Boolean, branch: Boolean, today: Long): Int {
        var next = state.xp(today, minOf(positions * Xp.PerCard, Xp.MaxCards) + if (clean) minOf(positions * Xp.PerCard, Xp.Clean) else 0)
        if (branch) next = next.add(today, Tally.Branches, 1)
        val gained = change(today, next)
        if (branch && clean) award(Achievement.CleanBranch)
        return gained
    }

    fun blitzDone(score: Int, today: Long): Int {
        if (score == 0) return 0
        val best = score > state.blitz
        return change(
            today,
            state.practiced(today).add(today, Tally.BlitzMoves, score)
                .xp(today, score * Xp.BlitzMove + if (best) Xp.BlitzBest else 0)
                .copy(blitz = maxOf(score, state.blitz)),
        )
    }

    private fun award(achievement: Achievement) {
        if (state.has(achievement)) return
        state = state.copy(done = state.done + "a:${achievement.id}")
        unread += News(News.Kind.Achievement, achievement.title, achievement.detail, achievement.id)
        persist(state, device)
    }

    /** Finishes any milestone or achievement that's been reached. Returns the XP gained. */
    fun check(facts: Facts, today: Long): Int {
        val reached = Milestone.entries.filter { it.id !in state.done && it.progress(state, facts) >= it.target }
        var gained = 0
        if (reached.isNotEmpty()) {
            for (m in reached) unread += News(News.Kind.Quest, "Quest done", "${m.title} · +${m.xp} XP", m.id)
            gained = change(today, state.copy(done = state.done + reached.map { it.id }))
        }
        Achievement.entries.filter { it.earned(state, facts) }.forEach(::award)
        return gained
    }

    /** Takes in another save of the same player. A day tally from the future (a wrong clock) is left out. */
    fun absorb(other: PlayerState, today: Long) {
        val safe = if (other.tallyDay > today + 1) other.copy(tallyDay = Long.MIN_VALUE, tally = emptyMap()) else other
        val merged = state.merge(safe)
        if (merged == state) return
        state = merged
        persist(state, device)
    }

    /** Starts over as a new install, so XP earned from here isn't hidden behind the old count in a cloud save. */
    fun reset(newDevice: String) {
        device = newDevice
        unread.clear()
        state = PlayerState()
        persist(state, device)
    }
}

/** First launch of 2.3: credit for practice done before there was XP, and the streak carried over. */
fun seedPlayer(memory: Memory, device: String): PlayerState {
    val known = memory.cards.values.count { it.box >= 1 }
    val xp = memory.lines * Xp.Line + memory.cleanLines * Xp.Clean + known * Xp.Recalled
    if (xp == 0 && memory.streak == 0) return PlayerState()
    val mine = mapOf(Tally.Xp to xp, Tally.Lines to memory.lines, Tally.CleanLines to memory.cleanLines)
    return PlayerState(
        counts = mapOf(device to mine.filterValues { it > 0 }.mapValues { it.value.toLong() }),
        days = if (memory.streak <= 0) emptyMap() else (0 until memory.streak).associate { memory.lastDay - it to 0 },
    )
}
