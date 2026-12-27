package com.tbse.london

import java.io.File
import kotlin.random.Random

/** Reads an asset from the source tree, the way the app reads it from the APK. */
fun asset(path: String) = File(System.getProperty("openingAssets"), path).readText()

val OPENINGS by lazy { Openings(::asset) }
val LONDON by lazy { OPENINGS.byId(LondonId)!! }
val LONDON_REP by lazy { OPENINGS.tree(LONDON) }

/** London's setup as (uci, label), as tests written before openings expect. */
val PLAN get() = LONDON.plan.map { it.uci to it.label }
val PLAN_PIECE get() = LONDON.planPiece

/** Judges a move in the London, as tests written before openings expect. */
fun judge(node: Node, move: String, piece: Char? = null) = judge(node, move, piece, LONDON)

/** A London drill, with the constructor tests written before openings use. */
fun Drill(rep: Repertoire, memory: Memory, session: Session, teach: Boolean, today: Long, fx: (Fx) -> Unit = {}, rng: Random = Random) =
    Drill(Course(LONDON, rep, memory), session, teach, today, fx, rng)
