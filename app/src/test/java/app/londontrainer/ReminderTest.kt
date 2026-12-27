package app.londontrainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import com.tbse.london.Card
import com.tbse.london.review
import com.tbse.london.pendingReviews
import com.tbse.london.reminderText

class ReminderTest {
    @Test fun theNextReminderIsTodayIfStillAheadOtherwiseTomorrow() {
        val morning = LocalDateTime.of(2026, 12, 6, 9, 30)
        assertEquals(LocalDateTime.of(2026, 12, 6, 19, 0), nextReminder(morning, 19))
        assertEquals(LocalDateTime.of(2026, 12, 7, 8, 0), nextReminder(morning, 8))
        assertEquals(LocalDateTime.of(2026, 12, 7, 19, 0), nextReminder(LocalDateTime.of(2026, 12, 6, 19, 0), 19))
        assertEquals(LocalDateTime.of(2027, 1, 1, 8, 0), nextReminder(LocalDateTime.of(2026, 12, 31, 23, 59), 8))
    }

    @Test fun itStaysQuietWithNothingDue() {
        assertNull(reminderText(emptyList()))
        assertNull(reminderText(listOf("London" to 0)))
    }

    @Test fun itCountsEachOpeningsPositions() {
        assertEquals("1 London position is ready for review. It only takes a minute.", reminderText(listOf("London" to 1)))
        assertEquals("7 London positions are ready for review. A few minutes keeps the London fresh.", reminderText(listOf("London" to 7)))
        assertEquals(
            "5 London positions and 1 French position are ready for review. A few minutes keeps them fresh.",
            reminderText(listOf("London" to 5, "French" to 1, "Dragon" to 0)),
        )
        assertEquals(
            "5 London positions, 3 French positions and 1 Dragon position are ready for review. A few minutes keeps them fresh.",
            reminderText(listOf("London" to 5, "French" to 3, "Dragon" to 1)),
        )
    }

    @Test fun eachOpeningIsRemindedOnItsOwn() {
        val today = 100L
        val due = Card(1, today - 1)
        val french = OPENINGS.byId("french")!!
        val frenchRep = OPENINGS.tree(french)
        val progress = mapOf(
            LONDON to (LONDON_REP.keys.take(3).associateWith { due } to today),
            french to (frenchRep.keys.take(3).associateWith { due } to today - 2),
        )
        val pending = pendingReviews(listOf(LONDON, french), { progress.getValue(it) }, OPENINGS::tree, today)
        assertEquals(listOf(french to 3), pending)
        // Nothing saved at all is quiet too.
        assertTrue(pendingReviews(listOf(LONDON), { emptyMap<String, Card>() to Long.MIN_VALUE }, OPENINGS::tree, today).isEmpty())
    }

    @Test fun reminderHoursIncludeTheDefault() {
        assertTrue(DefaultReminderHour in ReminderHours)
    }
}
