package app.londontrainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class ReminderTest {
    @Test fun theNextReminderIsTodayIfStillAheadOtherwiseTomorrow() {
        val morning = LocalDateTime.of(2026, 12, 6, 9, 30)
        assertEquals(LocalDateTime.of(2026, 12, 6, 19, 0), nextReminder(morning, 19))
        assertEquals(LocalDateTime.of(2026, 12, 7, 8, 0), nextReminder(morning, 8))
        assertEquals(LocalDateTime.of(2026, 12, 7, 19, 0), nextReminder(LocalDateTime.of(2026, 12, 6, 19, 0), 19))
        assertEquals(LocalDateTime.of(2027, 1, 1, 8, 0), nextReminder(LocalDateTime.of(2026, 12, 31, 23, 59), 8))
    }

    @Test fun itStaysQuietWithNothingDueOrAfterPractice() {
        assertNull(reminderText(0, practicedToday = false))
        assertNull(reminderText(5, practicedToday = true))
        assertTrue(reminderText(1, practicedToday = false)!!.startsWith("1 position is"))
        assertTrue(reminderText(7, practicedToday = false)!!.startsWith("7 positions are"))
    }

    @Test fun reminderHoursIncludeTheDefault() {
        assertTrue(DefaultReminderHour in ReminderHours)
    }
}
