package app.londontrainer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** A position in spaced repetition: `box` 0 means not yet played from memory. */
data class Card(val box: Int, val due: Long, val lapses: Int = 0)

enum class Grade { Clean, Hard, Missed }

/** Days until the next review, by box. Each clean answer moves a card up one. */
private val Intervals = intArrayOf(0, 1, 3, 7, 16, 35, 90)

/** Replaying a line early proves little, so only answers given when a card is due can promote it. */
fun review(card: Card?, grade: Grade, today: Long): Card {
    val box = card?.box ?: 0
    val lapses = card?.lapses ?: 0
    if (grade == Grade.Missed) return Card(0, today, lapses + 1)
    if (card != null && card.due > today) return card
    if (grade == Grade.Hard) return Card(box, today + 1, lapses)
    val up = minOf(box + 1, Intervals.lastIndex)
    return Card(up, today + Intervals[up], lapses)
}

/**
 * What a right move or a finished session adds to the day it happened on, besides the learning itself.
 * `practice`: it makes that a practiced day, which finishing something with every answer wrong doesn't.
 */
class Gain(val day: Long, val xp: Int, val tally: Tally = Tally(), val achievements: Set<Achievement> = emptySet(), val practice: Boolean = false)

class Memory(progress: Progress, private val device: String = LegacyDevice, resetAt: Long = 0, private val persist: (Memory) -> Unit = {}) {
    constructor(cards: Map<String, Card> = emptyMap(), persist: (Memory) -> Unit = {}) : this(Progress(cards), persist = persist)

    /** Everything saved about the opening. Changed only on the main thread. */
    var progress by mutableStateOf(progress)
        private set
    val cards get() = progress.cards
    val streak get() = progress.streak
    val lastDay get() = progress.lastDay
    val lines get() = progress.lines
    val cleanLines get() = progress.cleanLines
    val blitzBest get() = progress.blitzBest

    /** Nothing played in this opening yet: no positions, finished lines or Blitz streak. */
    val untouched get() = cards.isEmpty() && lines == 0 && blitzBest == 0

    /** Told what each thing done on this phone changed. Merges say nothing: that news isn't from here. */
    var listener: ((before: Progress, after: Progress) -> Unit)? = null

    /** The reset this phone's counting id dates from: see [countingId]. */
    var resetAt = resetAt
        private set
    private val id get() = countingId(device, resetAt)

    private fun save(next: Progress) {
        progress = next
        persist(this)
    }

    /** Something learned on this phone. */
    private fun learn(next: Progress) {
        val before = progress
        save(next.settled().withPhone())
        listener?.invoke(before, progress)
    }

    /** Known to every reset from now on. If one has already covered this phone, here or on another, it starts counting under a new id. */
    private fun Progress.withPhone(): Progress {
        // The save that brought the reset may list only an older id of this phone.
        resetAt = maxOf(resetAt, resets.filterKeys { phoneOf(it) == device }.values.maxOrNull() ?: 0)
        while (true) resetAt = maxOf(resetAt + 1, resets[id]?.takeIf { it > 0 } ?: break)
        return if (id in resets) this else copy(resets = resets + (id to 0))
    }

    /** Shown a new position: due right away, since copying an arrow isn't knowing the move. */
    fun teach(key: String, today: Long, gain: Gain? = null) {
        if (key !in cards) learn(progress.copy(cards = cards + (key to Card(0, today))).with(gain)) else earn(gain)
    }

    fun grade(key: String, grade: Grade, today: Long, gain: Gain? = null) =
        learn(progress.copy(cards = cards + (key to review(cards[key], grade, today))).onStreak(today).with(gain))

    fun lineDone(clean: Boolean, gain: Gain? = null) {
        val mine = progress.counts[id] ?: Count()
        learn(progress.copy(counts = progress.counts + (id to mine.copy(lines = mine.lines + 1, clean = mine.clean + if (clean) 1 else 0))).with(gain))
    }

    /** A right move or a finished session with nothing else to save. */
    fun earn(gain: Gain?) {
        if (gain != null) learn(progress.with(gain))
    }

    /** Adds the badges that only the tree can show. `quietly`: earned some other time, so not news. */
    fun settle(rep: Repertoire, quietly: Boolean) {
        val next = progress.settled(rep)
        if (next == progress) return
        if (quietly) save(next) else learn(next)
    }

    /** Saves a Blitz streak if it's the longest yet. */
    fun blitz(streak: Int): Boolean {
        if (streak <= blitzBest) return false
        learn(progress.copy(blitzBest = streak))
        return true
    }

    /** A Blitz run is over. It counts as practice, but never touches a card. */
    fun blitzDone(streak: Int, newBest: Boolean, today: Long) {
        if (streak > 0) learn(progress.onStreak(today).with(Gain(today, blitzXp(streak, newBest), Tally(blitzMoves = streak), practice = true)))
    }

    private fun Progress.onStreak(today: Long) = when (lastDay) {
        // Tomorrow: practiced on a phone in a timezone that's already there. That streak covers today too.
        today, today + 1 -> this
        today - 1 -> copy(streak = streak + 1, lastDay = today)
        else -> copy(streak = 1, lastDay = today)
    }

    private fun Progress.with(gain: Gain?): Progress {
        if (gain == null) return this
        val today = gain.day
        // The first right answer of the day keeps the streak going, and a longer streak pays more.
        val first = gain.practice && today !in days
        val practiced = if (first) copy(days = days + (today to 0)) else this
        val bonus = if (first) streakXp(practiced.streakOn(today)) else 0
        val t = gain.tally
        val mine = counts[id] ?: Count()
        val phones = tallies[today].orEmpty()
        return practiced.copy(
            // Lines are counted in lineDone, which knows of them even when there's nothing to gain.
            counts = counts + (id to mine.copy(
                xp = mine.xp + gain.xp + bonus,
                recalled = mine.recalled + t.recalled,
                adjustments = mine.adjustments + t.adjustments,
                branches = mine.branches + t.branches,
                blitzMoves = mine.blitzMoves + t.blitzMoves,
            )),
            badges = badges + gain.achievements.map { it.badge },
            tallies = (upTo(today).tallies + (today to phones + (id to (phones[id] ?: Tally()) + t))).latest(),
        )
    }

    /** Later than every reset before it, for every phone known here, so it reaches those phones instead of being undone. */
    fun reset(now: Long = System.currentTimeMillis()) {
        val known = progress.resets + (id to 0)
        val at = maxOf(known.maxOf { (id, at) -> maxOf(at, idSince(id)) } + 1, now)
        save(Progress(resets = known.mapValues { at }).withPhone())
    }

    /**
     * Takes in the player's save, on top of whatever has been learned here by now. From then on this phone is known to the save,
     * even with nothing learned yet: a reset made later on another phone applies here too.
     */
    fun merge(save: Progress, today: Long = epochDay()) {
        val merged = progress.upTo(today).merge(save.upTo(today)).settled().withPhone()
        if (merged != progress) save(merged)
    }

    /** Moving to another player's save, whose resets have nothing to do with this progress: neither side's clear the other. */
    fun detach(id: String) {
        if (progress != Progress()) save(progress.copy(resets = mapOf(id to 0, this.id to 0)))
    }

    /** A streak survives until a full day is skipped. */
    fun streakOn(today: Long) = if (lastDay >= today - 1) streak else 0

    /** Nodes to review, the shakiest and earliest in the opening first. */
    fun dueIds(rep: Repertoire, today: Long): List<Int> = cards.entries
        .filter { it.value.due <= today }
        .mapNotNull { (key, card) -> rep.idByKey[key]?.let { it to card } }
        .sortedWith(compareBy({ it.second.box }, { -it.second.lapses }, { it.first }))
        .map { it.first }

    /** Chance of knowing every White move in a line, weighted by Black's reply frequencies. */
    fun readiness(rep: Repertoire) = lineReadiness(rep.nodes) { (cards[rep.keys[it]]?.box ?: 0) >= 1 }

    fun groupReadiness(rep: Repertoire, prefix: List<String>, ready: DoubleArray = readiness(rep)): Double {
        var id = rep.start
        for (move in prefix) {
            if (id != Repertoire.Before && (cards[rep.keys[id]]?.box ?: 0) < 1) return 0.0
            id = rep.repliesAt(id).first { it.uci == move }.next
        }
        return if (id == Repertoire.Before) rep.overall(ready) else ready[id]
    }

    fun movesKnownFromStart(rep: Repertoire) = rep.overall(movesKnown(rep.nodes) { (cards[rep.keys[it]]?.box ?: 0) >= 1 })

    fun serialize() = serializeCards(cards)
}

fun serializeCards(cards: Map<String, Card>) = cards.entries.joinToString(",") { (k, c) -> "$k:${c.box}:${c.due}:${c.lapses}" }

/** Skips anything unreadable: a bad entry shouldn't cost the player the rest of their progress. */
fun parseCards(saved: String): Map<String, Card> = saved.split(",").mapNotNull { entry ->
    val p = entry.split(":")
    val box = p.getOrNull(1)?.toIntOrNull()
    val due = p.getOrNull(2)?.toLongOrNull()
    val lapses = p.getOrNull(3)?.toIntOrNull()
    if (box == null || box !in 0..Intervals.lastIndex || due == null || lapses == null || lapses < 0 || p[0].isBlank()) null else p[0] to Card(box, due, lapses)
}.toMap()

/** Old node ids are meaningful only alongside the exact repertoire that created them. */
fun migrateCards(keys: List<String>, seen: Set<String>, missed: Set<String>, today: Long): Map<String, Card> =
    (seen + missed).mapNotNull { raw ->
        val key = raw.toIntOrNull()?.let { keys.getOrNull(it) } ?: return@mapNotNull null
        key to Card(if (raw in missed) 0 else 1, today, if (raw in missed) 1 else 0)
    }.groupBy({ it.first }, { it.second }).mapValues { (_, cards) ->
        cards.minBy { it.box } // preserve a lapse when two old nodes reached the same position
    }
