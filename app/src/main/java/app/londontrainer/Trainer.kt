package app.londontrainer

import org.json.JSONObject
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
    val idByKey: Map<String, Int> = HashMap<String, Int>().also { m -> keys.forEachIndexed { i, k -> m.putIfAbsent(k, i) } }

    /** Average moves of a line that exist from each node on: the most a player could know. */
    val fullDepth = movesKnown(nodes) { true }

    /** How likely a line is to pass through each node, from how often the opponent picks each reply. */
    val reach: DoubleArray by lazy {
        val odds = DoubleArray(nodes.size)
        fun spread(from: Double, replies: List<Reply>) {
            val total = replies.sumOf { it.weight }
            if (total > 0) for (r in replies) odds[r.next] += from * r.weight / total
        }
        if (playsWhite) odds[0] = 1.0 else spread(1.0, first)
        for (i in nodes.indices) spread(odds[i], nodes[i].replies)
        odds
    }

    /** What Branch Drill can ask: positions where the opponent's last move calls for more than the plan, each one once. */
    val branches: List<Int> by lazy {
        val seen = HashSet<String>()
        nodes.indices.filter { isAdjustment(nodes[it]) && into(it) != null && seen.add(keys[it]) }
    }

    /** The opponent's move into `id`, or null where the player opens the game. */
    fun into(id: Int): Reply? = repliesAt(parent[id]).firstOrNull { it.next == id }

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

fun parseRepertoire(json: String, allowLegacyFormat: Boolean = true): Repertoire {
    val root = JSONObject(json)
    require((allowLegacyFormat && !root.has("format")) || root.getInt("format") == OpeningFormat) {
        "Unsupported repertoire format"
    }
    val nodes = root.getJSONArray("nodes")
    val groups = root.getJSONArray("groups")
    val first = root.optJSONArray("first")
    require(nodes.length() > 0) { "Empty repertoire" }
    return Repertoire(
        List(nodes.length()) { i ->
            val n = nodes.getJSONObject(i)
            val alts = n.optJSONArray("a")
            val rej = n.optJSONObject("r")
            val replies = n.getJSONArray("b")
            val threat = n.optJSONArray("h")
            Node(
                uci = n.getString("u"),
                san = n.getString("s"),
                tag = n.getString("t"),
                why = n.getString("w"),
                alternatives = List(alts?.length() ?: 0) { alts!!.getString(it) }.toSet(),
                rejected = rej?.keys()?.asSequence()?.associateWith {
                    val r = rej.getJSONArray(it)
                    Refutation(if (r.isNull(0)) null else r.getString(0), r.getInt(1), if (r.isNull(2)) null else r.getString(2))
                } ?: emptyMap(),
                replies = List(replies.length()) {
                    val r = replies.getJSONArray(it)
                    Reply(r.getString(0), r.getString(1), r.getInt(2), r.getInt(3))
                },
                threat = threat?.let { Threat(it.getString(0), it.getString(1)) },
            )
        },
        List(groups.length()) { i ->
            val g = groups.getJSONObject(i)
            val prefix = g.getJSONArray("p")
            Group(g.getString("n"), g.getString("d"), List(prefix.length()) { prefix.getString(it) })
        },
        List(first?.length() ?: 0) {
            val r = first!!.getJSONArray(it)
            Reply(r.getString(0), r.getString(1), r.getInt(2), r.getInt(3))
        },
    )
}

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

    /**
     * Not the move, but sound or the right idea: no punishment, just try again.
     * `early`: a setup move out of order, where the text can name the right move.
     */
    data class Close(val text: String, val early: Boolean = false) : Attempt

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
        val pawns = "%.1f".format(r.loss / 100.0)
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
            early = true,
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
