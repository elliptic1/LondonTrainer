package app.londontrainer

import kotlin.random.Random

const val BranchSize = 10

/** A position where Black's last move calls for something other than the plan. */
fun isAdjustment(node: Node) = node.tag != "plan"

/**
 * Positions for a round of Branch Drill. Up to half are ones that need work (weak or due); the rest are the ones the
 * opponent's common replies lead to, mostly not yet known. Shuffled; empty if the opening has no adjustments.
 */
fun branchQueue(rep: Repertoire, cards: Map<String, Card>, today: Long, size: Int = BranchSize, rng: Random = Random): List<Int> {
    val picked = mutableListOf<Int>()
    val left = rep.branches.toMutableList()
    val same = HashMap<Pair<String, String>, Double>()
    fun lesson(id: Int) = rep.into(id)!!.san to rep.nodes[id].san

    /** Draws without replacement, avoiding a second helping of the same reply and answer. */
    fun draw(from: MutableList<Int>, count: Int, weight: (Int) -> Double) {
        val lessons = from.mapTo(ArrayList(from.size), ::lesson)
        val weights = from.mapTo(ArrayList(from.size), weight)
        repeat(minOf(count, from.size)) {
            fun odds(i: Int) = weights[i] * (same[lessons[i]] ?: 1.0)
            var roll = rng.nextDouble() * from.indices.sumOf(::odds)
            var at = 0
            while (at < from.lastIndex && roll >= odds(at)) roll -= odds(at++)
            same.merge(lessons[at], 0.15, Double::times)
            picked += from.removeAt(at)
            weights.removeAt(at)
            lessons.removeAt(at)
        }
    }

    val shaky = left.filterTo(mutableListOf()) { id ->
        cards[rep.keys[id]].let { it != null && (it.lapses > 0 && it.box < MasteredBox || it.due <= today) }
    }
    draw(shaky, size / 2) { rep.reach[it] * (1 + (cards[rep.keys[it]]?.lapses ?: 0)) }
    left -= picked.toSet()
    draw(left, size - picked.size) { id -> rep.reach[id] * if ((cards[rep.keys[id]]?.due ?: today) > today) 0.2 else 1.0 }
    return picked.shuffled(rng)
}
