package app.londontrainer

import org.json.JSONArray
import org.json.JSONObject

/** The version of the opening data this build reads. See docs/OPENING_DATA_FORMAT.md. */
const val OpeningFormat = 1

/** The first opening, and still the default. Its progress keeps the storage it had before there were others. */
const val LondonId = "london"

enum class Side(val label: String) {
    White("White"),
    Black("Black");

    val other get() = if (this == White) Black else White
    val boardFlipped get() = this == Black
}

/** One move of an opening's usual setup. `piece` is as it stands on the board: 'B' for White's bishop, 'b' for Black's. */
class PlanMove(val uci: String, val label: String, val piece: Char, val why: String?)

/** What the coach says when setup move `played` is tried while `expected` has to come first. */
class OrderNote(val played: String, val expected: String, val text: String)

class GuideTest(val move: String, val answer: String, val why: String)

class GuideIdea(val title: String, val text: String)

class GuideTrap(val title: String, val line: List<Ply>, val why: String)

class Guide(
    val setup: String,
    val line: List<String>,
    val tests: List<GuideTest>,
    val ideas: List<GuideIdea>,
    val traps: List<GuideTrap>,
)

/** An opening's manifest, openings/<id>/opening.json. Its move tree is a separate file, loaded only when needed. */
class Opening(
    val id: String,
    val name: String,
    /** The name inside a sentence: "Play the London", "Caro-Kann readiness". */
    val short: String,
    val side: Side,
    /** False while the content is still being written: release builds don't offer it. */
    val complete: Boolean,
    /** ARGB. */
    val accent: Long,
    val summary: String,
    /** Asset path of the move tree. */
    val tree: String,
    /** Asset path of the v1 node keys, for openings that had progress before 2.0 (London only). */
    val legacy: String?,
    val plan: List<PlanMove>,
    val orderNotes: List<OrderNote>,
    val guide: Guide,
) {
    val opponent get() = side.other

    /** The piece that makes each setup move. A castling step also counts castling the other way. */
    val planPiece: Map<String, Char> = buildMap {
        for (m in plan) {
            put(m.uci, m.piece)
            longCastle(m)?.let { put(it, m.piece) }
        }
    }

    /** An opponent's move inside a sentence: "...Nf6" when the opponent has Black, "Nf3" when White. */
    fun opponentMove(san: String) = if (opponent == Side.Black) "...$san" else san

    override fun toString() = id
}

/** Castling queenside instead of the plan's kingside castling: the setup chip shows O-O-O. */
fun longCastle(m: PlanMove): String? = when {
    m.piece.uppercaseChar() != 'K' -> null
    m.uci == "e1g1" -> "e1c1"
    m.uci == "e8g8" -> "e8c8"
    else -> null
}

/** An opening's manifest, its move tree and the player's progress in it: everything a screen needs. */
class Course(val opening: Opening, val rep: Repertoire, val memory: Memory)

private val Uci = Regex("[a-h][1-8][a-h][1-8][qrbn]?")
private val Accent = Regex("#[0-9A-Fa-f]{6}")
private val OpeningSlug = Regex("[a-z]+(?:-[a-z]+)*")
private val JsonFile = Regex("[a-z][a-z0-9-]*\\.json")

private fun JSONObject.text(key: String): String = getString(key).also { require(it.isNotBlank()) { "\"$key\" is blank" } }

private fun <T> JSONArray?.items(item: (JSONObject) -> T): List<T> = if (this == null) emptyList() else List(length()) { item(getJSONObject(it)) }

private fun checkedUci(uci: String): String = uci.also { require(Uci.matches(it)) { "Invalid UCI move: $it" } }

private fun assetFile(id: String, file: String): String {
    require(JsonFile.matches(file)) { "$id: invalid asset file $file" }
    return "openings/$id/$file"
}

/** Parses and checks openings/`folder`/opening.json. A bad manifest fails loudly: they ship inside the app and are tested. */
fun parseOpening(json: String, folder: String): Opening {
    val o = JSONObject(json)
    val format = o.getInt("format")
    require(format == OpeningFormat) { "$folder: opening format $format, this app reads $OpeningFormat" }
    val id = o.text("id")
    require(id == folder) { "$folder: manifest id is \"$id\"" }
    val side = when (val s = o.getString("side")) {
        "white" -> Side.White
        "black" -> Side.Black
        else -> throw IllegalArgumentException("$id: side \"$s\" is not white or black")
    }
    val accent = o.getString("accent")
    require(Accent.matches(accent)) { "$id: accent \"$accent\" is not #RRGGBB" }
    val plan = o.getJSONArray("plan").items { m ->
        val uci = checkedUci(m.getString("uci"))
        val piece = m.getString("piece")
        require(piece.length == 1 && piece[0] in "PNBRQK") { "$id: plan piece \"$piece\" for $uci is not one of PNBRQK" }
        PlanMove(uci, m.text("label"), if (side == Side.White) piece[0] else piece[0].lowercaseChar(), m.optString("why").ifBlank { null })
    }
    require(plan.isNotEmpty()) { "$id: empty plan" }
    require(plan.map { it.uci }.toSet().size == plan.size) { "$id: a plan move is listed twice" }
    val guide = o.getJSONObject("guide")
    val line = guide.optJSONArray("line")?.let { moves -> List(moves.length()) { checkedUci(moves.getString(it)) } }.orEmpty()
    return Opening(
        id = id,
        name = o.text("name"),
        short = o.text("short"),
        side = side,
        complete = o.getBoolean("complete"),
        accent = 0xFF000000 or accent.substring(1).toLong(16),
        summary = o.text("summary"),
        tree = assetFile(id, o.text("tree")),
        legacy = o.optString("legacy").takeIf { it.isNotBlank() }?.let {
            require(id == LondonId) { "$id: only London has legacy progress" }
            assetFile(id, it)
        },
        plan = plan,
        orderNotes = o.optJSONArray("orderNotes").items { OrderNote(checkedUci(it.getString("played")), checkedUci(it.getString("expected")), it.text("text")) },
        guide = Guide(
            guide.text("setup"),
            line,
            guide.optJSONArray("tests").items { GuideTest(it.text("move"), it.text("answer"), it.text("why")) },
            guide.optJSONArray("ideas").items { GuideIdea(it.text("title"), it.text("text")) },
            guide.optJSONArray("traps").items { trap ->
                val moves = trap.getJSONArray("line")
                require(moves.length() > 0) { "$id: trap line is empty" }
                val plies = List(moves.length()) { i ->
                    val move = moves.getJSONArray(i)
                    Ply(checkedUci(move.getString(0)), move.getString(1), null)
                }
                GuideTrap(trap.text("title"), plies, trap.text("why"))
            },
        ),
    )
}

/**
 * The opening registry: openings/index.json lists every opening in picker order and names the default.
 * `read` returns an asset's text by path, so tests can read the source tree the same way the app reads its APK.
 */
class Openings(private val read: (String) -> String) {
    private val index = JSONObject(read("openings/index.json")).also {
        require(it.getInt("format") == OpeningFormat) { "openings/index.json: format ${it.getInt("format")}, this app reads $OpeningFormat" }
    }

    val all: List<Opening> = index.getJSONArray("openings").let { ids ->
        List(ids.length()) { ids.getString(it) }.map {
            require(OpeningSlug.matches(it)) { "openings/index.json: invalid opening id $it" }
            parseOpening(read("openings/$it/opening.json"), it)
        }
    }

    val default: Opening = byId(index.getString("default")) ?: error("openings/index.json: the default isn't listed")

    init {
        require(all.map { it.id }.toSet().size == all.size) { "openings/index.json lists an opening twice" }
    }

    fun byId(id: String?): Opening? = all.firstOrNull { it.id == id }

    /** The picker's choices. Unfinished openings only with `withIncomplete` (debug builds); the default always. */
    fun offered(withIncomplete: Boolean) = all.filter { it.complete || withIncomplete || it == default }

    /** The saved choice if it's still offered, otherwise the default: a first launch, or an upgrade from 2.1, lands on London. */
    fun choose(saved: String?, offered: List<Opening>): Opening = offered.firstOrNull { it.id == saved } ?: default

    /** Parses the opening's move tree (London's is a few megabytes: call this off the main thread). */
    fun tree(opening: Opening): Repertoire = parseRepertoire(read(opening.tree), allowLegacyFormat = opening.id == LondonId).also {
        require(it.playsWhite == (opening.side == Side.White)) {
            "${opening.id}: the manifest says ${opening.side.label}, but the tree ${if (it.playsWhite) "has no" else "has"} opponent first moves"
        }
    }
}
