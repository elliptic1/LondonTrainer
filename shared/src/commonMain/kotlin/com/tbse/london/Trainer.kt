package com.tbse.london

import kotlinx.serialization.json.*
import kotlin.random.Random

class Reply(val uci: String, val san: String, val weight: Int, val next: Int)

/** What Black does to a plan move played at the wrong moment. */
class Refutation(val san: String?, val loss: Int, val uci: String?)

class Threat(val san: String, val uci: String)

class Node(
    val uci: String,
    val san: String,
    val tag: String,
    val why: String,
    val alternatives: Set<String>,
    val rejected: Map<String, Refutation>,
    val replies: List<Reply>,
    val threat: Threat?,
)

class Group(val name: String, val blurb: String, val prefix: List<String>)

class Ply(val uci: String, val san: String, val why: String?)

/**
 * A move tree. Each node is a position with the player to move. With White the first node is the starting
 * position; with Black, `first` holds the opponent's opening moves and the nodes they lead to.
 */
class Repertoire(val nodes: List<Node>, val groups: List<Group>, val first: List<Reply> = emptyList()) {
    val playsWhite get() = first.isEmpty()

    /** Where a line starts: node 0 with White, [Before] (the opponent's first move to come) with Black. */
    val start get() = if (playsWhite) 0 else Before

    private val parent = IntArray(nodes.size) { -1 }
    private val before = arrayOfNulls<Position>(nodes.size)

    init {
        if (playsWhite) before[0] = Position.start()
        for (r in first) if (before[r.next] == null) before[r.next] = Position.start().play(r.uci)
        // Generated breadth-first, so children always have higher ids than parents.
        for (i in nodes.indices) {
            val after = before[i]!!.play(nodes[i].uci)
            for (r in nodes[i].replies) if (before[r.next] == null) {
                before[r.next] = after.play(r.uci)
                parent[r.next] = i
            }
        }
    }

    val keys = List(nodes.size) { before[it]!!.key() }

    /** One node per position: the same position can be reached at different move numbers. */
    val idByKey: Map<String, Int> = HashMap<String, Int>().also { m -> keys.forEachIndexed { i, k -> if (k !in m) m[k] = i } }

    /** Average moves of a line that exist from each node on: the most a player could know. */
    val fullDepth = movesKnown(nodes) { true }

    fun positionAt(id: Int) = if (id == Before) Position.start() else before[id]!!

    /** The opponent's choices after the player's move at `id`; at [Before], their first moves. */
    fun repliesAt(id: Int) = if (id == Before) first else nodes[id].replies

    /** The moves that lead to `id`, from the starting position, ending with the opponent's move into it. */
    fun path(id: Int): List<Ply> {
        val out = ArrayDeque<Ply>()
        var n = id
        while (parent[n] >= 0) {
            val p = parent[n]
            val reply = nodes[p].replies.first { it.next == n }
            out.addFirst(Ply(reply.uci, reply.san, null))
            out.addFirst(Ply(nodes[p].uci, nodes[p].san, nodes[p].why))
            n = p
        }
        first.firstOrNull { it.next == n }?.let { out.addFirst(Ply(it.uci, it.san, null)) }
        return out
    }

    /** The node after the opponent has played `prefix`, each move answered by the repertoire. */
    fun entry(prefix: List<String>) = prefix.fold(start) { id, move -> repliesAt(id).first { it.uci == move }.next }

    /** A per-node figure for the whole tree: node 0's with White, with Black averaged over the opponent's first moves. */
    fun overall(values: DoubleArray): Double {
        if (playsWhite) return values[0]
        val total = first.sumOf { it.weight }
        return if (total == 0) 0.0 else first.sumOf { it.weight * values[it.next] } / total
    }

    companion object {
        /** Not a node: the starting position of a tree played as Black, with the opponent to move. */
        const val Before = -1
    }
}

private fun parseReply(entry: JsonElement): Reply {
    val r = entry.jsonArray
    return Reply(r[0].jsonPrimitive.content, r[1].jsonPrimitive.content, r[2].jsonPrimitive.int, r[3].jsonPrimitive.int)
}

fun parseRepertoire(json: String, allowLegacyFormat: Boolean = true): Repertoire {
    val root = Json.parseToJsonElement(json).jsonObject
    require((allowLegacyFormat && "format" !in root) || root.getValue("format").jsonPrimitive.int == OpeningFormat) {
        "Unsupported repertoire format"
    }
    val nodes = root.getValue("nodes").jsonArray
    require(nodes.isNotEmpty()) { "Empty repertoire" }
    return Repertoire(
        nodes.map { entry ->
            val n = entry.jsonObject
            Node(
                uci = n.getValue("u").jsonPrimitive.content,
                san = n.getValue("s").jsonPrimitive.content,
                tag = n.getValue("t").jsonPrimitive.content,
                why = n.getValue("w").jsonPrimitive.content,
                alternatives = (n["a"] as? JsonArray).orEmpty().map { it.jsonPrimitive.content }.toSet(),
                rejected = (n["r"] as? JsonObject).orEmpty().mapValues { (_, value) ->
                    val r = value.jsonArray
                    Refutation(r[0].jsonPrimitive.contentOrNull, r[1].jsonPrimitive.int, r.getOrNull(2)?.jsonPrimitive?.contentOrNull)
                },
                replies = n.getValue("b").jsonArray.map(::parseReply),
                threat = (n["h"] as? JsonArray)?.let { Threat(it[0].jsonPrimitive.content, it[1].jsonPrimitive.content) },
            )
        },
        root.getValue("groups").jsonArray.map { entry ->
            val g = entry.jsonObject
            val prefix = g.getValue("p").jsonArray.map { it.jsonPrimitive.content }
            Group(g.getValue("n").jsonPrimitive.content, g.getValue("d").jsonPrimitive.content, prefix)
        },
        (root["first"] as? JsonArray).orEmpty().map(::parseReply),
    )
}

internal expect fun formatPawnLoss(centipawns: Int): String

/**
 * Picks Black's reply: as often as real players choose it, but steered toward positions that are
 * due for review, then ones you haven't met.
 */
fun chooseReply(nodes: List<Node>, node: Node, due: (Int) -> Boolean, new: (Int) -> Boolean, rng: Random = Random) =
    chooseReply(nodes, node.replies, due, new, rng)

/** The same choice among any of the opponent's options, such as their first moves when the player has Black. */
fun chooseReply(nodes: List<Node>, replies: List<Reply>, due: (Int) -> Boolean, new: (Int) -> Boolean, rng: Random = Random): Reply {
    val reachesDue = BooleanArray(nodes.size)
    val reachesNew = BooleanArray(nodes.size)
    for (i in nodes.indices.reversed()) {
        reachesDue[i] = due(i) || nodes[i].replies.any { reachesDue[it.next] }
        reachesNew[i] = new(i) || nodes[i].replies.any { reachesNew[it.next] }
    }
    fun weight(r: Reply) = r.weight * if (reachesDue[r.next]) 20 else if (reachesNew[r.next]) 3 else 1
    var roll = rng.nextInt(replies.sumOf { weight(it) })
    return replies.first { r -> (roll - weight(r)).also { roll = it } < 0 }
}

/** How many moves of a typical line, from each node on, are known before the first gap. */
fun movesKnown(nodes: List<Node>, known: (Int) -> Boolean): DoubleArray {
    val moves = DoubleArray(nodes.size)
    for (i in nodes.indices.reversed()) {
        if (!known(i)) continue
        val total = nodes[i].replies.sumOf { it.weight }
        moves[i] = 1.0 + if (total == 0) 0.0 else nodes[i].replies.sumOf { it.weight * moves[it.next] } / total
    }
    return moves
}

sealed interface Attempt {
    data object Correct : Attempt

    /** Not the move, but sound or the right idea: no punishment, just try again. */
    data class Close(val text: String) : Attempt

    /** `punish` is Black's answer, for showing on the board. */
    data class Wrong(val text: String, val punish: String? = null) : Attempt
}

/**
 * `piece` is the moving piece as it stands on the board (e.g. 'Q', or 'q' for Black); a queen on c1 going to f4
 * is not the plan's Bf4. Null skips that check. The opening supplies the setup and how to name the opponent.
 */
fun judge(node: Node, move: String, piece: Char?, opening: Opening): Attempt {
    if (move == node.uci) return Attempt.Correct
    val planPiece = piece == null || opening.planPiece[move] == piece
    node.rejected[move]?.let { r ->
        val pawns = formatPawnLoss(r.loss)
        val lead = if (planPiece) "Normally the plan, but not now" else "Not here"
        return Attempt.Wrong(
            if (r.san != null) "$lead: ${opening.opponent.label} answers ${opening.opponentMove(r.san)} costing about $pawns pawns compared with the right move."
            else "$lead: it costs about $pawns pawns.",
            r.uci,
        )
    }
    opening.plan.firstOrNull { it.uci == move && planPiece }?.let { step ->
        return Attempt.Close(
            opening.orderNotes.firstOrNull { it.played == move && it.expected == node.uci }?.text ?: when {
                node.tag == "plan" -> "${step.label} is part of the setup, but ${node.san} comes first here."
                else -> "${step.label} is part of the setup, but something needs your attention first."
            },
        )
    }
    if (move in node.alternatives) return Attempt.Close("Playable, but it's not the ${opening.short} move here. Stick to the recipe.")
    return Attempt.Wrong("That's not part of the plan here. What does the setup still need, and is anything under attack?")
}

/** A gap anywhere on a path makes that whole line unready. */
fun lineReadiness(nodes: List<Node>, known: (Int) -> Boolean): DoubleArray {
    val chances = DoubleArray(nodes.size)
    for (i in nodes.indices.reversed()) {
        if (!known(i)) continue
        val replies = nodes[i].replies
        val total = replies.sumOf { it.weight }
        chances[i] = if (total == 0) 1.0 else replies.sumOf { it.weight * chances[it.next] } / total
    }
    return chances
}
