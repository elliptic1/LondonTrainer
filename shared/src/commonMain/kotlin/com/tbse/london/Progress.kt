package com.tbse.london

import kotlin.math.pow
import kotlin.random.Random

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

/** How many positions one Branch Drill covers. */
const val BranchSize = 10

/** A Branch Drill only introduces positions that come up in at least 1 of 500 typical games. */
private const val CommonReach = 0.002

/** How often a typical game reaches each node, following Black's reply frequencies. */
fun reach(rep: Repertoire): DoubleArray {
    val chance = DoubleArray(rep.nodes.size)
    fun spread(share: Double, replies: List<Reply>) {
        val total = replies.sumOf { it.weight }
        if (total > 0) for (r in replies) chance[r.next] += share * r.weight / total
    }
    if (rep.playsWhite) chance[0] = 1.0 else spread(1.0, rep.first)
    for (i in rep.nodes.indices) spread(chance[i], rep.nodes[i].replies) // children have higher ids than parents
    return chance
}

/**
 * Positions for a Branch Drill: only ones where Black's last move calls for something other than the standard
 * plan. Common replies come up most, and due and weak positions more than their share. One answer
 * (Bg3 against ...Bd6 comes up in many orders) fills at most two places.
 */
fun branchQueue(rep: Repertoire, cards: Map<String, Card>, today: Long, size: Int = BranchSize, rng: Random = Random): List<Int> {
    val chance = reach(rep)
    val pool = rep.nodes.indices.filter { id ->
        rep.nodes[id].tag != "plan" && (chance[id] >= CommonReach || cards[rep.keys[id]]?.let { it.due <= today || it.lapses > 0 } == true)
    }.toMutableList()
    val weight = DoubleArray(rep.nodes.size)
    for (id in pool) {
        val card = cards[rep.keys[id]]
        // Thousands of rare positions would otherwise crowd out the few common ones.
        weight[id] = chance[id].pow(1.5) * when {
            card == null -> 2.0
            card.lapses > 0 && card.box < MasteredBox -> if (card.due <= today) 40.0 else 12.0
            card.due <= today -> 20.0
            else -> 1.0
        }
    }
    val out = ArrayList<Int>()
    while (out.size < size && pool.isNotEmpty()) {
        var roll = rng.nextDouble() * pool.sumOf { weight[it] }
        val pick = pool.firstOrNull { id -> weight[id].let { roll -= it; roll < 0 } } ?: pool.last()
        out += pick
        pool.remove(pick)
        val san = rep.nodes[pick].san
        if (out.count { rep.nodes[it].san == san } >= 2) pool.removeAll { rep.nodes[it].san == san }
    }
    return out
}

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
