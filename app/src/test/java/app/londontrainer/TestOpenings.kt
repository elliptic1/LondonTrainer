package app.londontrainer

import java.io.File
import kotlin.random.Random

/** Reads an asset from the source tree, the way the app reads it from the APK. */
fun asset(path: String) = File("src/main/assets/$path").readText()

val OPENINGS by lazy { Openings(::asset) }
val LONDON by lazy { OPENINGS.byId(LondonId)!! }
val LONDON_REP by lazy { OPENINGS.tree(LONDON) }

/** London's setup as (uci, label), as tests written before openings expect. */
val PLAN get() = LONDON.plan.map { it.uci to it.label }
val PLAN_PIECE get() = LONDON.planPiece

/** Judges a move in the London, as tests written before openings expect. */
fun judge(node: Node, move: String, piece: Char? = null) = judge(node, move, piece, LONDON)

/** A London drill, with the constructor tests written before openings use. */
fun Drill(rep: Repertoire, memory: Memory, session: Session, teach: Boolean, today: Long, fx: (Fx) -> Unit = {}, rng: Random = Random, hard: Boolean = false) =
    Drill(Course(LONDON, rep, memory), session, teach, today, fx, rng, hard)

/** Two moves, both from the plan. */
fun planOnly() = Repertoire(
    listOf(
        Node("d2d4", "d4", "plan", "Why.", emptySet(), emptyMap(), listOf(Reply("d7d5", "d5", 1, 1)), null),
        Node("c1f4", "Bf4", "plan", "Why.", emptySet(), emptyMap(), emptyList(), null),
    ),
    emptyList(),
)
