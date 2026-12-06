package app.londontrainer

/** One of Black's answers at a node, with how often real players chose it. */
class Branch(val reply: Reply, val share: Double)

/** Black's replies, most popular first, as shares of the games that reached this node. */
fun branches(node: Node): List<Branch> {
    val total = node.replies.sumOf { it.weight }.coerceAtLeast(1)
    return node.replies.sortedByDescending { it.weight }.map { Branch(it, it.weight.toDouble() / total) }
}

/** Rounds to a whole percent, but never shows a real (if rare) reply as 0%. */
fun percentLabel(share: Double): String = when {
    share <= 0.0 -> "0%"
    share < 0.01 -> "<1%"
    else -> "${Math.round(share * 100)}%"
}

/** The plies played to reach the node after Black's `prefix`, including White's moves. */
fun explorePlies(rep: Repertoire, prefix: List<String>): List<Ply> {
    val out = ArrayList<Ply>()
    var id = 0
    for (move in prefix) {
        val node = rep.nodes[id]
        val reply = node.replies.first { it.uci == move }
        out += Ply(node.uci, node.san, node.why)
        out += Ply(reply.uci, reply.san, null)
        id = reply.next
    }
    return out
}

/** Session name for practicing from an explored position. */
fun practiceTitle(rep: Repertoire, prefix: List<String>): String =
    if (prefix.isEmpty()) "Play a line" else moveText(explorePlies(rep, prefix), 4)
