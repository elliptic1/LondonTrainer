package com.tbse.london

/** Supplies Kotlin defaults and exposes primitive board data to the Swift presentation layer. */
fun iosDrill(course: Course, session: Session, teach: Boolean, today: Long, hard: Boolean, player: Player, fx: (Fx) -> Unit) =
    Drill(course, session, teach, today, fx, hard = hard, player = player)

fun iosBranchQueue(course: Course, today: Long): List<Int> = branchQueue(course.rep, course.memory.cards, today)

fun boardText(position: Position): String = position.board.concatToString()

fun boardSlides(before: String, after: String): Map<Int, Int> =
    diffBoards(before.toCharArray(), after.toCharArray()).first.associate { (from, to) -> to to from }
