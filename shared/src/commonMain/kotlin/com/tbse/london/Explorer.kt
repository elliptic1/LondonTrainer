package com.tbse.london


import kotlin.math.roundToLong
/** One of Black's answers at a node, with how often real players chose it. */
class Branch(val reply: Reply, val share: Double)

/** The opponent's replies, most popular first, as shares of the games that reached this node. */
fun branches(node: Node): List<Branch> = branches(node.replies)

fun branches(replies: List<Reply>): List<Branch> {
    val total = replies.sumOf { it.weight }.coerceAtLeast(1)
    return replies.sortedByDescending { it.weight }.map { Branch(it, it.weight.toDouble() / total) }
}

/** An opponent's move as a list entry after `plies`: "…Nf6" for Black, "3.e5" for White. */
fun replyLabel(plies: List<Ply>, atNode: Boolean, reply: Reply): String {
    val ply = plies.size + if (atNode) 1 else 0 // the player's move at the node comes first
    return if (ply % 2 == 0) "${ply / 2 + 1}.${reply.san}" else "…${reply.san}"
}

/** "3.e3" or "2...d5": the player's move at a node reached by `plies`. */
fun playerMoveLabel(plies: List<Ply>, san: String) = "${plies.size / 2 + 1}${if (plies.size % 2 == 0) "." else "..."}$san"

/** Rounds to a whole percent, but never shows a real (if rare) reply as 0%. */
fun percentLabel(share: Double): String = when {
    share <= 0.0 -> "0%"
    share < 0.01 -> "<1%"
    else -> "${(share * 100).roundToLong()}%"
}

/** The plies played to reach the node after the opponent's `prefix`, including the player's own moves. */
fun explorePlies(rep: Repertoire, prefix: List<String>): List<Ply> {
    val out = ArrayList<Ply>()
    var id = rep.start
    for (move in prefix) {
        if (id != Repertoire.Before) rep.nodes[id].let { out += Ply(it.uci, it.san, it.why) }
        val reply = rep.repliesAt(id).first { it.uci == move }
        out += Ply(reply.uci, reply.san, null)
        id = reply.next
    }
    return out
}

/** Where the explorer starts: before the opponent's first move, unless they only have one (1.e4 for the French). */
fun exploreOrigin(rep: Repertoire): List<String> = if (rep.first.size == 1) listOf(rep.first[0].uci) else emptyList()

/** Session name for practicing from an explored position. */
fun practiceTitle(rep: Repertoire, prefix: List<String>): String =
    if (prefix.isEmpty()) "Play a line" else moveText(explorePlies(rep, prefix), 4)
