package com.yadavard.app

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dates kept in their own calendar: Hijri dates, yearly repeats that do not drift, offsets and what was said. */
class CalendarsTest {
    private val zone = ZoneId.of("Asia/Tehran")
    private fun at(y: Int, m: Int, d: Int, h: Int = 9, min: Int = 0) =
        ZonedDateTime.of(y, m, d, h, min, 0, 0, zone).toInstant().toEpochMilli()
    private fun day(ms: Long) = Dates.localDate(ms, zone)
    private val now = at(2026, 10, 7, 10, 30)

    @After fun reset() { Hijri.adjust = 0 }

    @Test fun hijriRoundTrip() {
        var d = LocalDate.of(2024, 1, 1)
        repeat(900) {
            val p = Dates.parts(d, CalendarSystem.HIJRI)
            assertEquals(d, Dates.date(p.year, p.month, p.day, CalendarSystem.HIJRI))
            d = d.plusDays(1)
        }
    }

    @Test fun hijriKnownDays() {
        // 1 Ramadan 1446 was 1 March 2025 in the Umm al-Qura calendar.
        assertEquals(Dates.Parts(1446, 9, 1), Dates.parts(LocalDate.of(2025, 3, 1), CalendarSystem.HIJRI))
        Hijri.adjust = 1
        assertEquals(Dates.Parts(1446, 9, 2), Dates.parts(LocalDate.of(2025, 3, 1), CalendarSystem.HIJRI))
        assertEquals(LocalDate.of(2025, 3, 1), Dates.date(1446, 9, 2, CalendarSystem.HIJRI))
    }

    @Test fun hijriMonthNames() {
        assertEquals("رمضان", Dates.monthName(9, CalendarSystem.HIJRI, AppLanguage.FA))
        assertEquals("Ramadan", Dates.monthName(9, CalendarSystem.HIJRI, AppLanguage.EN))
        assertEquals(9, Occasions.hijriMonth("رمضان"))
        assertEquals(12, Occasions.hijriMonth("ذی‌الحجه"))
        assertEquals(11, Occasions.hijriMonth("ذی‌القعده"))
        assertEquals(3, Occasions.hijriMonth("ربیع الاول"))
        assertEquals(6, Occasions.hijriMonth("جمادی‌الثانی"))
    }

    @Test fun hijriYearlyDoesNotDriftToTheSameCivilDate() {
        val first = at(2026, 3, 4)
        val start = Dates.parts(day(first), CalendarSystem.HIJRI)
        val r = Reminder(title = "x", firstAt = first, unit = RepeatUnit.YEARS, calendar = CalendarSystem.HIJRI, zone = zone.id)
        var prev = first
        repeat(5) {
            val next = Recurrence.nextAfter(r, prev)!!
            val p = Dates.parts(day(next), CalendarSystem.HIJRI)
            assertEquals(start.month, p.month); assertEquals(start.day, p.day)
            val gap = (day(next).toEpochDay() - day(prev).toEpochDay()).toInt()
            assertTrue("a Hijri year is 354 or 355 days, was $gap", gap in 353..356)
            prev = next
        }
    }

    @Test fun gregorianYearlyStaysOnTheSameDay() {
        val r = Reminder(title = "x", firstAt = at(2026, 1, 20), unit = RepeatUnit.YEARS, calendar = CalendarSystem.GREGORIAN, zone = zone.id)
        var prev = r.firstAt
        repeat(6) {
            val next = Recurrence.nextAfter(r, prev)!!
            val d = day(next)
            assertEquals(1, d.monthValue); assertEquals(20, d.dayOfMonth)
            prev = next
        }
    }

    @Test fun offsetKeepsTheNamedDateAndMovesTheAlert() {
        // "a week before 3 Sha'ban, every year"
        val event = Occasions.nextDate(CalendarSystem.HIJRI, 8, 3, LocalDate.of(2026, 10, 7))!!
        val r = Recurrence.align(Reminder(title = "x", firstAt = Dates.at(event.minusDays(7), 9, 0, zone), unit = RepeatUnit.YEARS,
            calendar = CalendarSystem.HIJRI, offsetDays = -7, zone = zone.id))
        assertEquals(event.minusDays(7), day(r.nextAt))
        var prev = r.nextAt
        repeat(4) {
            val next = Recurrence.nextAfter(r, prev)!!
            val alert = day(next)
            val named = alert.plusDays(7)
            val p = Dates.parts(named, CalendarSystem.HIJRI)
            assertEquals(8, p.month); assertEquals(3, p.day)
            prev = next
        }
    }

    @Test fun lastDayOfShortHijriMonthIsClamped() {
        // find a Hijri month with 29 days and ask for day 30
        var y = 1447; var m = 1
        while (Dates.monthLength(y, m, CalendarSystem.HIJRI) != 29) { m++; if (m > 12) { m = 1; y++ } }
        val d = Dates.date(y, m, 30, CalendarSystem.HIJRI)
        assertEquals(29, Dates.parts(d, CalendarSystem.HIJRI).day)
        assertEquals(m, Dates.parts(d, CalendarSystem.HIJRI).month)
    }

    @Test fun occasionsAreFoundByName() {
        Occasions.find("یک هفته قبل از میلاد امام حسین یادم بنداز")!!.let {
            assertEquals(CalendarSystem.HIJRI, it.calendar); assertEquals(8, it.month); assertEquals(3, it.day)
        }
        assertEquals(10, Occasions.find("عاشورا")!!.day)
        assertEquals(18, Occasions.find("عید غدیر خم")!!.day)
        assertEquals(CalendarSystem.GREGORIAN, Occasions.find("کریسمس")!!.calendar)
        assertEquals(9, Occasions.find("میلاد امام حسن")!!.month)
        assertEquals(8, Occasions.find("میلاد امام حسین")!!.month)
        assertEquals(3, Occasions.find("شهادت امام حسن عسکری")!!.month)
        assertEquals(null, Occasions.find("خرید نان"))
    }

    @Test fun quickParserKeepsTheSaidCalendar() {
        QuickParser.parse("هر سال ۱۵ رمضان ساعت ۸ صبح روزه", now, zone, CalendarSystem.PERSIAN).let {
            assertEquals(CalendarSystem.HIJRI, it.dateCalendar); assertEquals(RepeatUnit.YEARS, it.unit)
            val r = it.toReminder(zone, CalendarSystem.PERSIAN, now)!!
            assertEquals(CalendarSystem.HIJRI, r.calendar)
            val p = Dates.parts(day(r.nextAt), CalendarSystem.HIJRI)
            assertEquals(9, p.month); assertEquals(15, p.day)
        }
        QuickParser.parse("هر سال ۲۰ ژانویه تولد رضا", now, zone, CalendarSystem.PERSIAN).let {
            assertEquals(CalendarSystem.GREGORIAN, it.dateCalendar)
            val r = it.toReminder(zone, CalendarSystem.PERSIAN, now)!!
            assertEquals(CalendarSystem.GREGORIAN, r.calendar)
            assertEquals(LocalDate.of(2027, 1, 20), day(r.nextAt))
        }
        QuickParser.parse("20 January every year Reza's birthday", now, zone, CalendarSystem.PERSIAN).let {
            assertEquals(CalendarSystem.GREGORIAN, it.dateCalendar)
        }
    }

    @Test fun quickParserOffsetBeforeAnOccasion() {
        val q = QuickParser.parse("هر سال ۱ هفته قبل از میلاد امام حسین یادم بنداز", now, zone, CalendarSystem.PERSIAN)
        assertEquals(CalendarSystem.HIJRI, q.dateCalendar)
        assertEquals(-7, q.offsetDays)
        assertEquals(RepeatUnit.YEARS, q.unit)
        val r = q.toReminder(zone, CalendarSystem.PERSIAN, now)!!
        assertEquals(-7, r.offsetDays)
        assertNotNull(r.nextAt)
        val p = Dates.parts(day(r.nextAt).plusDays(7), CalendarSystem.HIJRI)
        assertEquals(8, p.month); assertEquals(3, p.day)
        assertTrue(r.nextAt > now)
    }

    @Test fun assistantDateFromOccasionAndOffset() {
        val said = Occasions.resolve("میلاد امام حسین", null, null, null, null, LocalDate.of(2026, 10, 7))!!
        assertEquals(CalendarSystem.HIJRI, said.calendar)
        assertEquals(Dates.Parts(said.date.let { Dates.parts(it, CalendarSystem.HIJRI).year }, 8, 3), Dates.parts(said.date, CalendarSystem.HIJRI))
        val own = Occasions.resolve(null, "gregorian", 1, 20, null, LocalDate.of(2026, 10, 7))!!
        assertEquals(LocalDate.of(2027, 1, 20), own.date)
        assertEquals(null, Occasions.resolve("چیز ناشناخته", null, null, null, null, LocalDate.of(2026, 10, 7)))
    }

    @Test fun otherCalendarsListsTheTwoOthers() {
        val line = Dates.otherCalendars(LocalDate.of(2025, 3, 1), CalendarSystem.PERSIAN, AppLanguage.FA)
        assertTrue(line.contains("رمضان")); assertTrue(line.contains("مارس"))
    }

    @Test fun calendarDayShowsOccasionsOfAnyCalendar() {
        val nowruz = Occasions.on(LocalDate.of(2026, 3, 21))
        assertTrue(nowruz.any { it.title == "نوروز" && it.holiday })
        assertTrue(Occasions.on(LocalDate.of(2026, 12, 25)).any { it.title == "کریسمس" })
        assertTrue(Occasions.on(LocalDate.of(2027, 2, 11)).any { it.title.startsWith("پیروزی انقلاب") && it.holiday })   // 22 Bahman
        val ashura = Occasions.nextDate(CalendarSystem.HIJRI, 1, 10, LocalDate.of(2026, 10, 7))!!
        assertTrue(Occasions.on(ashura).any { it.title == "عاشورا" && it.holiday })
        assertTrue(Occasions.holidays(listOf(ashura, ashura.plusDays(40))).contains(ashura))
    }

    @Test fun thirtiethOfShortHijriMonthFallsOnThe29th() {
        var y = 1447; var m = 1
        while (!(m == 2 && Dates.monthLength(y, 2, CalendarSystem.HIJRI) == 29)) { m++; if (m > 12) { m = 1; y++ } }
        val d = Dates.date(y, 2, 29, CalendarSystem.HIJRI)
        assertTrue(Occasions.on(d).any { it.title == "شهادت امام رضا" })
    }

    @Test fun everyOccasionHasAValidDateAndTitle() {
        Occasions.all.forEach { o ->
            assertTrue(o.title.isNotBlank())
            assertTrue("${o.title}: month ${o.month}", o.month in 1..12)
            val len = if (o.calendar == CalendarSystem.HIJRI) 30 else if (o.calendar == CalendarSystem.PERSIAN) (if (o.month <= 6) 31 else 30) else 31
            assertTrue("${o.title}: day ${o.day}", o.day in 1..len)
            assertNotNull(Occasions.nextDate(o.calendar, o.month, o.day, LocalDate.of(2026, 10, 7)))
        }
    }
}
