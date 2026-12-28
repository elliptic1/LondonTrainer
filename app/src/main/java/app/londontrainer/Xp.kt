package app.londontrainer

import kotlin.math.sqrt

// The iPhone app uses the same figures: change both or neither.
const val RecalledXp = 10
const val HelpedXp = 4
const val LineXp = 30
const val CleanLineXp = 20
const val CardXp = 5
const val MaxCardsXp = 40
const val MaxCleanCardsXp = 20
const val StreakDayXp = 10
const val MaxStreakDays = 7
const val BlitzMoveXp = 5
const val BlitzBestXp = 25
const val DailyXp = 40

/** `recalled`: from memory at the first try. Otherwise it was copied from an arrow, or found after a hint, mistake or slip. */
fun answerXp(recalled: Boolean) = if (recalled) RecalledXp else HelpedXp

fun lineXp(clean: Boolean) = LineXp + if (clean) CleanLineXp else 0

/** For finishing a review or a Branch Drill. */
fun cardsXp(positions: Int, clean: Boolean) =
    minOf(positions * CardXp, MaxCardsXp) + if (clean) minOf(positions * CardXp, MaxCleanCardsXp) else 0

fun blitzXp(score: Int, newBest: Boolean) = score * BlitzMoveXp + if (newBest) BlitzBestXp else 0

/** Paid once, for the first right answer of a day: more the longer the streak it continues. */
fun streakXp(streak: Int) = StreakDayXp * minOf(streak, MaxStreakDays)

/**
 * One opening's XP. Quests and milestones are worked out from what's marked done, not counted, so finishing one on two
 * phones pays once. Everything here only grows, so merging never lowers it.
 */
fun totalXp(progress: Progress): Long = progress.counts.values.sumOf { it.xp } +
    progress.days.values.sumOf { Integer.bitCount(it) }.toLong() * DailyXp +
    Milestones.sumOf { if (it.id in progress.badges) it.reward else 0 }

/** The XP a level starts at. */
fun xpForLevel(level: Int): Long = 25L * (level - 1) * (level + 2)

fun levelAt(xp: Long): Int {
    var level = ((sqrt(9 + 4 * (xp.coerceAtLeast(0) / 25.0)) - 1) / 2).toInt().coerceAtLeast(1)
    while (xpForLevel(level + 1) <= xp) level++ // in case the square root was rounded
    while (level > 1 && xpForLevel(level) > xp) level--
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
