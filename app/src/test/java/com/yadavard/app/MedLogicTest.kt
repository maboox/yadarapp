package com.yadavard.app

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which doses fall on which day, how long the stock lasts and how each dose is counted. */
class MedLogicTest {
    private val zone = ZoneId.of("Asia/Tehran")
    private val today = LocalDate.of(2026, 10, 7)
    private fun ms(d: LocalDate, minute: Int) = MedLogic.at(d, minute, zone)
    private fun med(id: Long = 1, vararg times: Pair<Int, Double>, schedule: String = "EVERY_N", everyN: Int = 1, weekdays: Int = 0, stock: Double = 60.0,
                    start: LocalDate = today.minusDays(3), end: LocalDate? = null) =
        Med(id = id, uid = "u$id", name = "m$id", times = times.map { MedTime(it.first, it.second) }, schedule = schedule, everyN = everyN, weekdays = weekdays,
            startDay = start.toEpochDay(), endDay = end?.toEpochDay() ?: 0, stock = stock)

    @Test fun dailyDosesFollowTheTimesInOrder() {
        val m = med(1, 20 * 60 to 1.0, 8 * 60 to 2.0)
        val doses = MedLogic.dosesOn(m, today, zone)
        assertEquals(listOf(ms(today, 8 * 60), ms(today, 20 * 60)), doses.map { it.at })
        assertEquals(listOf(2.0, 1.0), doses.map { it.dose })
    }

    @Test fun everyOtherDayAndWeekdays() {
        val other = med(1, 8 * 60 to 1.0, everyN = 2, start = today)
        assertTrue(MedLogic.isScheduled(other, today)); assertFalse(MedLogic.isScheduled(other, today.plusDays(1))); assertTrue(MedLogic.isScheduled(other, today.plusDays(2)))
        // 2026-10-07 is a Wednesday (ISO 3): Monday + Wednesday
        val wk = med(2, 8 * 60 to 1.0, schedule = "WEEKDAYS", weekdays = 0b0000101)
        assertTrue(MedLogic.isScheduled(wk, today)); assertFalse(MedLogic.isScheduled(wk, today.plusDays(1))); assertTrue(MedLogic.isScheduled(wk, today.plusDays(5)))
    }

    @Test fun courseHasStartAndEnd() {
        val m = med(1, 8 * 60 to 1.0, start = today, end = today.plusDays(6))
        assertFalse(MedLogic.isScheduled(m, today.minusDays(1)))
        assertTrue(MedLogic.isScheduled(m, today.plusDays(6)))
        assertFalse(MedLogic.isScheduled(m, today.plusDays(7)))
        assertFalse(MedLogic.isScheduled(m.copy(active = false), today))
        assertFalse(MedLogic.isScheduled(m.copy(schedule = "AS_NEEDED"), today))
    }

    @Test fun stockLastsByTheDailyRate() {
        // 3 times a day, 1 each: 60 tablets = 20 days
        val m = med(1, 8 * 60 to 1.0, 14 * 60 to 1.0, 20 * 60 to 1.0, stock = 60.0)
        assertEquals(3.0, MedLogic.perDay(m), 1e-9)
        assertEquals(20, MedLogic.daysLeft(m))
        assertEquals(today.plusDays(20), MedLogic.runOutDay(m, today))
        assertFalse(MedLogic.isLow(m))
        assertTrue(MedLogic.isLow(m.copy(stock = 15.0)))                    // 5 days, the default warning
        assertTrue(MedLogic.isLow(m.copy(stock = 0.0)))
        // every other day halves the rate; weekdays count 2 of 7
        assertEquals(40, MedLogic.daysLeft(m.copy(times = listOf(MedTime(480, 1.0)), everyN = 2, stock = 20.0)))
        assertEquals(1.0 * 2 / 7, MedLogic.perDay(med(1, 480 to 1.0, schedule = "WEEKDAYS", weekdays = 0b0000101)), 1e-9)
        assertNull(MedLogic.daysLeft(m.copy(schedule = "AS_NEEDED")))
        assertFalse(MedLogic.isLow(m.copy(stock = 1.0, active = false)))
    }

    @Test fun halfTabletsCount() {
        val m = med(1, 8 * 60 to 0.5, 20 * 60 to 0.5, stock = 10.0)
        assertEquals(10, MedLogic.daysLeft(m))
    }

    @Test fun takenIsOnTimeInsideTheWindowAndLateAfter() {
        val at = ms(today, 8 * 60)
        assertEquals("TAKEN", MedLogic.takenStatus(at, at - 30 * 60_000L))
        assertEquals("TAKEN", MedLogic.takenStatus(at, at + 60 * 60_000L))
        assertEquals("LATE", MedLogic.takenStatus(at, at + 61 * 60_000L))
        assertEquals("TAKEN", MedLogic.takenStatus(0, at))
        assertEquals("TAKEN", MedLogic.takenStatus(at, at + 90 * 60_000L, onTimeMin = 120))
    }

    @Test fun slotsShowWhatHappened() {
        val m = med(1, 8 * 60 to 1.0, 14 * 60 to 1.0, 20 * 60 to 1.0)
        val now = ms(today, 14 * 60 + 30)
        val logs = listOf(MedLog(1, 1, "u1", ms(today, 8 * 60), ms(today, 8 * 60 + 5), 1.0, "TAKEN"))
        val s = MedLogic.slots(listOf(m), logs, today, now, zone)
        assertEquals(listOf(MedLogic.State.TAKEN, MedLogic.State.DUE, MedLogic.State.UPCOMING), s.map { it.state })
        // four hours after its time an unrecorded dose is missed
        val later = MedLogic.slots(listOf(m), logs, today, ms(today, 18 * 60 + 1), zone)
        assertEquals(MedLogic.State.MISSED, later[1].state)
        // a skipped one stays skipped
        val skipped = logs + MedLog(2, 1, "u1", ms(today, 14 * 60), ms(today, 14 * 60 + 2), 1.0, "SKIPPED")
        assertEquals(MedLogic.State.SKIPPED, MedLogic.slots(listOf(m), skipped, today, now, zone)[1].state)
    }

    @Test fun missedDosesAreFoundOnceAndOnlyAfterTheWindow() {
        val m = med(1, 8 * 60 to 1.0)
        val now = ms(today, 14 * 60)
        val missed = MedLogic.unrecordedMissed(listOf(m), emptyList(), now, zone, days = 2)
        // two days back, yesterday and this morning (past 12:00)
        assertEquals(3, missed.size)
        val logged = missed.map { MedLog(0, 1, "u1", it.at, it.at, it.dose, "MISSED") }
        assertTrue(MedLogic.unrecordedMissed(listOf(m), logged, now, zone, days = 2).isEmpty())
        assertTrue(MedLogic.unrecordedMissed(listOf(m), emptyList(), ms(today, 10 * 60), zone, days = 0).isEmpty())
    }

    @Test fun nextDoseSkipsRecordedOnes() {
        val m = med(1, 8 * 60 to 1.0, 20 * 60 to 1.0)
        val after = ms(today, 9 * 60)
        assertEquals(ms(today, 20 * 60), MedLogic.nextDose(listOf(m), emptyList(), after, zone)!!.at)
        val taken = listOf(MedLog(1, 1, "u1", ms(today, 20 * 60), ms(today, 20 * 60), 1.0, "TAKEN"))
        assertEquals(ms(today.plusDays(1), 8 * 60), MedLogic.nextDose(listOf(m), taken, after, zone)!!.at)
        assertNull(MedLogic.nextDose(listOf(m.copy(schedule = "AS_NEEDED")), emptyList(), after, zone))
    }

    @Test fun adherenceCountsLateAsTakenAndIgnoresExtraDoses() {
        val logs = listOf("TAKEN", "TAKEN", "LATE", "MISSED", "SKIPPED").map { MedLog(0, 1, "u", 1000, 1000, 1.0, it) } +
            MedLog(0, 1, "u", 0, 5000, 1.0, "TAKEN")
        val t = MedLogic.tally(logs)
        assertEquals(2, t.taken); assertEquals(1, t.late); assertEquals(2, t.missed)
        assertEquals(60, t.rate)
    }

    @Test fun presetsAndText() {
        assertEquals(listOf(480, 1200), MedLogic.presetTimes(2).map { it.minute })
        assertEquals(listOf(480, 840, 1200), MedLogic.presetTimes(3).map { it.minute })
        assertEquals(4, MedLogic.presetTimes(4).size)
        assertEquals("2 tablet", MedLogic.doseText(2.0, "tablet", false))
        assertEquals("0.5 ml", MedLogic.doseText(0.5, "ml", false))
        assertNotNull(MedLogic.weekdayList(0b0000101))
        assertEquals("میلی‌لیتر", MedLogic.defaultUnit("SYRUP"))
    }
}
