package com.tbse.london

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** A position in spaced repetition: `box` 0 means not yet played from memory. */
data class Card(
    val box: Int,
    val due: Long,
    val lapses: Int = 0,
    /** The day of the last miss, or 0 if there's none on record (progress from before 2.3 doesn't say). */
    val missed: Long = 0,
) : Comparable<Card> {
    /**
     * Every answer moves a card up in this order, so of two saves of one card the larger is the later. When two
     * devices went separate ways, the latest miss counts, and after that the most that was proven.
     */
    override fun compareTo(other: Card) = compareValuesBy(this, other, { it.missed }, { it.lapses }, { it.box }, { it.due })
}

fun mergeCards(a: Map<String, Card>, b: Map<String, Card>): Map<String, Card> =
    a + b.mapValues { (key, card) -> a[key]?.let { maxOf(it, card) } ?: card }

enum class Grade { Clean, Hard, Missed }

/** Days until the next review, by box. Each clean answer moves a card up one. */
private val Intervals = intArrayOf(0, 1, 3, 7, 16, 35, 90)

/** Replaying a line early proves little, so only answers given when a card is due can promote it. */
fun review(card: Card?, grade: Grade, today: Long): Card {
    val box = card?.box ?: 0
    val lapses = card?.lapses ?: 0
    if (grade == Grade.Missed) return Card(0, today, lapses + 1, today)
    if (card != null && card.due > today) return card
    if (grade == Grade.Hard) return Card(box, today + 1, lapses, card?.missed ?: 0)
    val up = minOf(box + 1, Intervals.lastIndex)
    return Card(up, today + Intervals[up], lapses, card?.missed ?: 0)
}

class Memory(
    cards: Map<String, Card> = emptyMap(),
    streak: Int = 0,
    lastDay: Long = Long.MIN_VALUE,
    lines: Int = 0,
    cleanLines: Int = 0,
    private val persist: (Memory) -> Unit = {},
) {
    var cards by mutableStateOf(cards)
        private set
    var streak by mutableIntStateOf(streak)
        private set
    var lastDay by mutableLongStateOf(lastDay)
        private set
    var lines by mutableIntStateOf(lines)
        private set
    var cleanLines by mutableIntStateOf(cleanLines)
        private set

    /** Shown a new position: due right away, since copying an arrow isn't knowing the move. */
    fun teach(key: String, today: Long) {
        if (key in cards) return
        cards = cards + (key to Card(0, today))
        persist(this)
    }

    fun grade(key: String, grade: Grade, today: Long) {
        cards = cards + (key to review(cards[key], grade, today))
        if (lastDay != today) {
            streak = if (lastDay == today - 1) streak + 1 else 1
            lastDay = today
        }
        persist(this)
    }

    fun lineDone(clean: Boolean) {
        lines++
        if (clean) cleanLines++
        persist(this)
    }

    fun reset() {
        cards = emptyMap()
        streak = 0
        lastDay = Long.MIN_VALUE
        lines = 0
        cleanLines = 0
        persist(this)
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

    /** Average moves of a line played from memory from each node on, up to the first gap. */
    fun movesKnown(rep: Repertoire) = movesKnown(rep.nodes) { (cards[rep.keys[it]]?.box ?: 0) >= 1 }

    fun movesKnownFromStart(rep: Repertoire) = rep.overall(movesKnown(rep))

    /**
     * The part of a variation's moves known from the first move to the first gap, averaged over its lines.
     * Unlike [groupReadiness], a line learned halfway counts for half.
     */
    fun groupMovesShare(rep: Repertoire, prefix: List<String>, moves: DoubleArray = movesKnown(rep)): Double {
        var id = rep.start
        var before = 0
        var gap = -1
        for (move in prefix) {
            if (id != Repertoire.Before) {
                if (gap < 0 && (cards[rep.keys[id]]?.box ?: 0) < 1) gap = before
                before++
            }
            id = rep.repliesAt(id).first { it.uci == move }.next
        }
        fun from(values: DoubleArray) = if (id == Repertoire.Before) rep.overall(values) else values[id]
        val all = before + from(rep.fullDepth)
        return if (all == 0.0) 0.0 else (if (gap >= 0) gap.toDouble() else before + from(moves)) / all
    }

    fun serialize() = serializeCards(cards)

    fun snapshot() = SavedMemory(cards, streak, lastDay, lines, cleanLines)

    /** Takes in another save of the same progress. */
    fun absorb(other: SavedMemory) {
        val mine = snapshot()
        val merged = mine.merge(other)
        if (merged == mine) return
        cards = merged.cards
        streak = merged.streak
        lastDay = merged.lastDay
        lines = merged.lines
        cleanLines = merged.cleanLines
        persist(this)
    }
}

/** The last miss is a fifth field, left out when there's none; versions before 2.3 ignore it. */
fun serializeCards(cards: Map<String, Card>) = cards.entries.joinToString(",") { (k, c) ->
    "$k:${c.box}:${c.due}:${c.lapses}" + if (c.missed != 0L) ":${c.missed}" else ""
}

/** Skips anything unreadable: a bad entry shouldn't cost the player the rest of their progress. */
fun parseCards(saved: String): Map<String, Card> = saved.split(",").mapNotNull { entry ->
    val p = entry.split(":")
    val box = p.getOrNull(1)?.toIntOrNull()
    val due = p.getOrNull(2)?.toLongOrNull()
    val lapses = p.getOrNull(3)?.toIntOrNull()
    if (box == null || box !in 0..Intervals.lastIndex || due == null || lapses == null || lapses < 0 || p[0].isBlank()) null else p[0] to Card(box, due, lapses, p.getOrNull(4)?.toLongOrNull() ?: 0)
}.toMap()

/** Old node ids are meaningful only alongside the exact repertoire that created them. */
fun migrateCards(keys: List<String>, seen: Set<String>, missed: Set<String>, today: Long): Map<String, Card> =
    (seen + missed).mapNotNull { raw ->
        val key = raw.toIntOrNull()?.let { keys.getOrNull(it) } ?: return@mapNotNull null
        key to Card(if (raw in missed) 0 else 1, today, if (raw in missed) 1 else 0)
    }.groupBy({ it.first }, { it.second }).mapValues { (_, cards) ->
        cards.minBy { it.box } // preserve a lapse when two old nodes reached the same position
    }

/** Settings (sound, teaching, board, chosen opening) live here, and so does London's progress, from before other openings. */
const val SettingsFile = "trainer"

/**
 * Where an opening's progress is saved. Every opening has its own file with the same keys, so nothing is shared
 * between openings. London keeps the file and keys that 2.0 and 2.1 wrote: an upgrade migrates nothing.
 * Never rename a shipped opening's id: its progress is found by it.
 */
fun progressFile(openingId: String) = if (openingId == LondonId) SettingsFile else "$SettingsFile-$openingId"
