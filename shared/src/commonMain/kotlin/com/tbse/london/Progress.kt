package com.tbse.london

/** Box 4 means the next review is at least 16 days out: the move has stuck. */
const val MasteredBox = 4

/** How many weak spots one "drill my weak spots" session covers. */
const val WeakSpotSize = 12

class Stats(
    /** Positions met so far, including ones only shown by an arrow. */
    val seen: Int,
    /** Shown but not yet played from memory. */
    val toProve: Int,
    /** Played from memory at least once, not yet long-term. */
    val growing: Int,
    /** Next review two weeks or more away. */
    val mastered: Int,
    /** Reviews due on each of the next seven days; index 0 includes anything overdue. */
    val week: IntArray,
)

fun stats(rep: Repertoire, cards: Map<String, Card>, today: Long): Stats {
    val known = cards.filterKeys { it in rep.idByKey }.values
    val week = IntArray(7)
    for (c in known) {
        val day = (c.due - today).coerceAtLeast(0)
        if (day < week.size) week[day.toInt()]++
    }
    return Stats(
        seen = known.size,
        toProve = known.count { it.box == 0 },
        growing = known.count { it.box in 1 until MasteredBox },
        mastered = known.count { it.box >= MasteredBox },
        week = week,
    )
}

/**
 * Positions you've got wrong and haven't yet made long-term: the least settled and most-missed first.
 * Practicing them early never promotes them, so this can't inflate the schedule.
 */
fun weakSpots(rep: Repertoire, cards: Map<String, Card>, limit: Int = WeakSpotSize): List<Int> = cards.entries
    .filter { it.value.lapses > 0 && it.value.box < MasteredBox }
    .mapNotNull { (key, card) -> rep.idByKey[key]?.let { it to card } }
    .sortedWith(compareBy({ it.second.box }, { -it.second.lapses }, { it.first }))
    .take(limit)
    .map { it.first }

/** "1.d4 d5 2.Bf4 c5": the moves leading to a node, numbered. */
fun moveText(plies: List<Ply>, last: Int = plies.size): String {
    val shown = plies.takeLast(last)
    val skipped = plies.size - shown.size
    return shown.mapIndexed { i, ply ->
        val index = skipped + i
        when {
            index % 2 == 0 -> "${index / 2 + 1}.${ply.san}"
            i == 0 -> "${index / 2 + 1}...${ply.san}"
            else -> ply.san
        }
    }.joinToString(" ").let { if (skipped > 0) "… $it" else it }
}

/**
 * Openings with positions due, most first, as (opening, due). Each opening on its own: one practiced
 * today stays quiet, the others can still be due. `progress` gives an opening's cards and last practice day.
 */
fun pendingReviews(
    openings: List<Opening>,
    progress: (Opening) -> Pair<Map<String, Card>, Long>,
    tree: (Opening) -> Repertoire,
    today: Long,
): List<Pair<Opening, Int>> = openings.mapNotNull { opening ->
    val (cards, lastDay) = progress(opening)
    if (cards.isEmpty() || lastDay == today) return@mapNotNull null
    val due = Memory(cards).dueIds(tree(opening), today).size // the same count the home screen shows
    if (due > 0) opening to due else null
}.sortedByDescending { it.second }

/** What the reminder says about `pending`, each opening's short name and positions due, or null to stay quiet. */
fun reminderText(pending: List<Pair<String, Int>>): String? {
    val due = pending.filter { it.second > 0 }
    if (due.isEmpty()) return null
    val counts = due.map { (name, n) -> "$n $name position${if (n == 1) "" else "s"}" }
    val list = if (counts.size == 1) counts[0] else counts.dropLast(1).joinToString(", ") + " and " + counts.last()
    return when {
        due.sumOf { it.second } == 1 -> "$list is ready for review. It only takes a minute."
        due.size == 1 -> "$list are ready for review. A few minutes keeps the ${due[0].first} fresh."
        else -> "$list are ready for review. A few minutes keeps them fresh."
    }
}
