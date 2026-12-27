package app.londontrainer

import com.tbse.london.LondonId
import com.tbse.london.Openings
import java.io.File

fun asset(path: String) = File("src/main/assets/$path").readText()

val OPENINGS by lazy { Openings(::asset) }
val LONDON by lazy { OPENINGS.byId(LondonId)!! }
val LONDON_REP by lazy { OPENINGS.tree(LONDON) }
