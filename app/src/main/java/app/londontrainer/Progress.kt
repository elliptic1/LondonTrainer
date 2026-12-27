package app.londontrainer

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
