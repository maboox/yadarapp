package com.yadavard.app

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Done late": done from the day after it was due. */
class LateTest {
    private val zone = ZoneId.of("Asia/Tehran")
    private fun at(d: Int, h: Int, m: Int = 0) = ZonedDateTime.of(2026, 10, d, h, m, 0, 0, zone).toInstant().toEpochMilli()
    private fun done(due: Long, completed: Long) =
        ReminderLogic.complete(Reminder(title = "x", firstAt = due, zone = zone.id), completed).copy(pendingAt = 0)

    @Test fun sameDayEvenHoursLaterIsOnTime() {
        assertFalse(done(at(7, 9), at(7, 23, 59)).doneLate)
        assertFalse(done(at(7, 9), at(7, 9)).doneLate)
    }

    @Test fun earlierIsOnTime() = assertFalse(done(at(7, 9), at(5, 12)).doneLate)

    @Test fun fromTheNextDayIsLate() {
        assertTrue(done(at(7, 23, 30), at(8, 0, 5)).doneLate)
        assertTrue(done(at(7, 9), at(12, 9)).doneLate)
    }

    @Test fun missedAndRepeatingAreNotLate() {
        val missed = ReminderLogic.miss(Reminder(title = "x", firstAt = at(7, 9), zone = zone.id), at(9, 9))
        assertFalse(missed.doneLate)
        assertFalse(Reminder(title = "x", firstAt = at(7, 9), zone = zone.id, unit = RepeatUnit.DAYS, done = true, completedAt = at(12, 9)).doneLate)
    }
}
