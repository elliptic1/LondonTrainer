package app.londontrainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Pins the figures the Android and iPhone apps share. */
class XpTest {
    private val today = 100L

    @Test fun answersLinesAndRunsPayWhatBothAppsAgreed() {
        assertEquals(10, answerXp(recalled = true))
        assertEquals(4, answerXp(recalled = false))
        assertEquals(30, lineXp(clean = false))
        assertEquals(50, lineXp(clean = true))
        assertEquals(listOf(5, 20, 40, 40), listOf(1, 4, 8, 12).map { cardsXp(it, clean = false) })
        assertEquals(listOf(10, 40, 60, 60), listOf(1, 4, 8, 12).map { cardsXp(it, clean = true) })
        assertEquals(35, blitzXp(7, newBest = false))
        assertEquals(60, blitzXp(7, newBest = true))
    }

    @Test fun levelsStartWhereTheCurveSays() {
        assertEquals(listOf(0L, 100L, 250L, 450L), (1..4).map(::xpForLevel))
        for (level in 1..200) {
            assertEquals(level, levelAt(xpForLevel(level)))
            assertEquals(level, levelAt(xpForLevel(level + 1) - 1))
        }
        assertEquals(1, levelAt(0))
        assertTrue(levelAt(Long.MAX_VALUE / 8) > 1000)
    }

    @Test fun ranksChangeAtTheirLevels() {
        val changes = (1..60).map { it to rankName(it) }.distinctBy { it.second }
        assertEquals(listOf(1 to "Pawn", 5 to "Knight", 10 to "Bishop", 15 to "Rook", 25 to "Queen", 40 to "King"), changes)
    }

    @Test fun aStreakPaysMoreEachDayUpToAWeekAndOnceADay() {
        assertEquals(listOf(10, 20, 60, 70, 70, 70), listOf(1, 2, 6, 7, 8, 100).map(::streakXp))
        val memory = Memory()
        var before = 0L
        val paid = (1L..9L).map { day ->
            repeat(3) { memory.earn(Gain(day, 0, practice = true)) }
            (totalXp(memory.progress) - before).also { before = totalXp(memory.progress) }
        }
        assertEquals("the seventh day is also a milestone", listOf(10L, 20, 30, 40, 50, 60, 70 + 100, 70, 70), paid)
    }

    @Test fun streaksSurviveUntilADayIsSkipped() {
        val p = Progress(days = listOf(1L, 2, 3, 7, 8).associateWith { 0 })
        assertEquals(listOf(2, 2, 0), listOf(8L, 9, 10).map(p::streakOn))
        assertEquals(3, p.bestStreak)
        assertEquals(0, Progress().bestStreak)
    }

    /** XP from answers and sessions, without the day's streak bonus. */
    private fun Memory.played() = progress.counts.values.sumOf { it.xp } - if (progress.days.isEmpty()) 0 else 10

    private fun drill(memory: Memory, session: Session = Session.Line(), teach: Boolean = true, hard: Boolean = false) =
        Drill(LONDON_REP, memory, session, teach, today, rng = Random(1), hard = hard)

    @Test fun aRightMovePaysByHowItWasFound() {
        fun after(memory: Memory, play: (Drill) -> Unit): Long = drill(memory).let { play(it); memory.played() }
        fun known() = Memory(mapOf(LONDON_REP.keys[0] to Card(1, today)))
        assertEquals("copied", 4L, after(Memory()) { it.tryMove("d2d4") })
        assertEquals("recalled", 10L, after(known()) { it.tryMove("d2d4") })
        assertEquals("hinted", 4L, after(known()) { it.hint(); it.tryMove("d2d4") })
        assertEquals("second try", 4L, after(known()) { it.tryMove("a2a3"); it.tryMove("d2d4") })
        assertEquals("wrong", 0L, after(known()) { it.tryMove("a2a3") })
    }

    @Test fun hardModePaysTheSame() {
        val memory = Memory()
        drill(memory, hard = true).tryMove("d2d4")
        assertEquals(10L, memory.played())
        assertEquals(1, memory.progress.tallyOn(today).recalled)
    }

    @Test fun aLinePaysAtTheEndAndIsSavedWithEachAnswer() {
        var saves = 0
        val memory = Memory(LONDON_REP.keys.associateWith { Card(3, today) }) { saves++ }
        val d = drill(memory)
        while (d.phase != Phase.Done) { d.tryMove(d.node.uci); d.blackMoves() }
        val moves = (d.steps.size + 1) / 2
        assertEquals(moves * 10L + 50, memory.played())
        assertEquals("one save for each answer, and one for the line", moves + 1, saves)
        assertEquals(moves, memory.progress.counts.values.single().recalled)
        assertEquals(1, memory.progress.tallyOn(today).cleanLines)
        assertTrue(memory.progress.questDone(today, 1) == (dailyQuests(today)[1].id == "clean_line"))
    }

    @Test fun reviewsAndBranchesPayForFinishingButNotForNothing() {
        val ids = LONDON_REP.branches.take(3)
        for ((session, rounds) in listOf(Session.Review(ids) to 0, Session.Branch(ids) to 1)) {
            val memory = Memory()
            val d = drill(memory, session)
            repeat(3) { d.blackMoves(); d.tryMove(d.node.uci); if (it < 2) d.nextCard() }
            assertEquals(30L, memory.played())
            d.nextCard()
            assertEquals(30L + 15 + 15, memory.played())
            assertEquals(rounds, memory.progress.tallyOn(today).branches)
            assertEquals(3, memory.progress.tallyOn(today).adjustments)
            assertEquals(3, memory.progress.adjustments)
            assertEquals(rounds == 1, "a:clean_branch" in memory.progress.badges)
        }
        val memory = Memory()
        assertEquals(Phase.Done, drill(memory, Session.Branch(emptyList())).phase)
        assertEquals(Progress(), memory.progress)
    }

    @Test fun theWholeSetupInOneLineIsNoticed() {
        for (seed in 1..60) {
            val memory = Memory()
            val d = Drill(LONDON_REP, memory, Session.Line(), true, today, rng = Random(seed))
            while (d.phase != Phase.Done) { d.tryMove(d.node.uci); d.blackMoves() }
            val whole = LONDON.plan.all { it.uci in d.played || longCastle(it) in d.played }
            assertEquals("line $seed", whole, "a:full_setup" in memory.progress.badges)
            if (whole) return
        }
        throw AssertionError("no line finished the setup")
    }

    @Test fun practiceStartsWithARightAnswerOfAnyKind() {
        val memory = Memory(mapOf(LONDON_REP.keys[0] to Card(1, today)))
        val d = drill(memory)
        d.tryMove("a2a3")
        assertTrue(memory.progress.days.isEmpty())
        d.tryMove("d2d4")
        assertEquals(mapOf(today to 0), memory.progress.days)
        assertEquals(1, memory.streak)
    }
}
