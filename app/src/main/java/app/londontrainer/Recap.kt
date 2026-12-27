package app.londontrainer

/** "Moves to remember" after a session: each missed position's right move and the reason for it. */
fun recap(rep: Repertoire, misses: List<Pair<Int, Int>>): String? {
    if (misses.isEmpty()) return null
    val dots = if (rep.playsWhite) "." else "..." // 2.Bf4, or 2...d5 when the player has Black
    return "Moves to remember:\n" + misses.joinToString("\n") { (moveNo, id) -> "• $moveNo$dots${rep.nodes[id].san}: ${rep.nodes[id].why}" }
}

/** Adds the recap to a finished session's summary, so the explanation is there right after the mistakes. */
fun Feedback.withRecap(recap: String?) = if (recap == null) this else copy(text = "$text\n\n$recap")
