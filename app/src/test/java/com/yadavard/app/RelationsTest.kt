package com.yadavard.app

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who is due when, and how a contact is counted. */
class RelationsTest {
    private val zone = ZoneId.of("Asia/Tehran")
    private fun ms(d: LocalDate, h: Int = 12) = d.atTime(h, 0).atZone(zone).toInstant().toEpochMilli()
    private val today = LocalDate.of(2026, 10, 7)
    private val week = RelLevel("week", "هفتگی", "📞", everyDays = 7)
    private val eids = RelLevel("eids", "اعیاد", "🎉", occasions = listOf("HIJRI:10:1", "PERSIAN:1:1"), birthday = true)

    private fun person(created: LocalDate, last: LocalDate? = null, level: String = "week") =
        Person(name = "x", levelId = level, createdAt = ms(created), lastAt = last?.let { ms(it) } ?: 0)

    @Test fun gapCountsFromTheLastContact() {
        assertEquals(today.plusDays(2), RelationsLogic.nextDue(person(today.minusDays(40), today.minusDays(5)), week, today, zone))
        assertEquals(today.plusDays(7), RelationsLogic.nextDue(person(today, null), week, today, zone))
        assertEquals(today.minusDays(3), RelationsLogic.nextDue(person(today.minusDays(10), null), week, today, zone))
    }

    @Test fun lateOnlyFromTheDayAfter() {
        val due = today
        assertEquals("DONE", RelationsLogic.outcome(today, due))
        assertEquals("DONE", RelationsLogic.outcome(today.minusDays(2), due))
        assertEquals("LATE", RelationsLogic.outcome(today.plusDays(1), due))
    }

    @Test fun skippingStartsTheGapAgain() {
        val p = person(today.minusDays(30), today.minusDays(20)).copy(baseAt = ms(today))
        assertEquals(today.plusDays(7), RelationsLogic.nextDue(p, week, today, zone))
    }

    @Test fun statusFollowsTheDueDay() {
        assertEquals(RelationsLogic.Status.LATE, RelationsLogic.status(today.minusDays(1), today))
        assertEquals(RelationsLogic.Status.TODAY, RelationsLogic.status(today, today))
        assertEquals(RelationsLogic.Status.SOON, RelationsLogic.status(today.plusDays(7), today))
        assertEquals(RelationsLogic.Status.LATER, RelationsLogic.status(today.plusDays(8), today))
        assertEquals(RelationsLogic.Status.NONE, RelationsLogic.status(null, today))
    }

    @Test fun occasionIsDueOnItsDayAndIgnoredAfterAContact() {
        val p = person(today.minusDays(400))
        val due = RelationsLogic.nextDue(p, eids, today, zone)!!
        // the nearest of Nowruz and Eid al-Fitr
        assertTrue(due.isAfter(today.minusDays(8)))
        val expected = listOf("HIJRI:10:1", "PERSIAN:1:1").mapNotNull { RelationsLogic.occurrence(it, today.minusDays(7)) }.min()
        assertEquals(expected, due)
        // in touch the day before the occasion: that one is done, the next comes later
        val touched = p.copy(lastAt = ms(due.minusDays(1)))
        val next = RelationsLogic.nextDue(touched, eids, due.minusDays(1), zone)!!
        assertTrue(next.isAfter(due))
    }

    @Test fun skippedOccasionIsLetGo() {
        val p = person(today.minusDays(400))
        val due = RelationsLogic.nextDue(p, eids, today, zone)!!
        val after = RelationsLogic.nextDue(p.copy(skipOcc = due.toEpochDay()), eids, today, zone)!!
        assertTrue(after.isAfter(due))
    }

    @Test fun occasionBeforeThePersonWasAddedDoesNotCount() {
        val key = "HIJRI:10:1"
        val o = RelationsLogic.occurrence(key, today)!!
        val level = RelLevel("e", "e", "e", occasions = listOf(key))
        val p = Person(name = "x", levelId = "e", createdAt = ms(o.plusDays(1)))
        val due = RelationsLogic.nextDue(p, level, o.plusDays(1), zone)!!
        assertTrue(due.isAfter(o.plusDays(300)))
    }

    @Test fun birthdayInAnyCalendarIsDue() {
        val level = RelLevel("b", "b", "b", birthday = true)
        val birth = RelationsLogic.key(CalendarSystem.HIJRI, 8, 3)
        val p = Person(name = "x", levelId = "b", birth = birth, createdAt = ms(today.minusDays(400)))
        val due = RelationsLogic.nextDue(p, level, today, zone)!!
        val parts = Dates.parts(due, CalendarSystem.HIJRI)
        assertEquals(8, parts.month); assertEquals(3, parts.day)
        assertNull(RelationsLogic.nextDue(p.copy(birth = ""), level, today, zone))
    }

    @Test fun todayListIsLateFirstAndSnoozedWait() {
        val levels = listOf(week)
        val a = person(today.minusDays(20)).copy(name = "a")            // 13 days late
        val b = person(today.minusDays(9)).copy(name = "b")             // 2 days late
        val c = person(today.minusDays(7)).copy(name = "c")             // due today
        val d = person(today.minusDays(30)).copy(name = "d", snoozeDay = today.plusDays(1).toEpochDay())
        val e = person(today).copy(name = "e")                          // due in a week
        val list = RelationsLogic.todayList(RelationsLogic.items(listOf(e, d, c, b, a), levels, today, zone), today)
        assertEquals(listOf("a", "b", "c"), list.map { it.person.name })
    }

    @Test fun statsCountLateAsDoneInTheRate() {
        val logs = listOf("DONE", "DONE", "LATE", "MISSED").mapIndexed { i, o -> ContactLog(personId = 1, personUid = "u", at = ms(today.minusDays(i * 10L)), dueDay = 0, kind = "CALL", outcome = o) }
        val t = RelationsLogic.tally(logs)
        assertEquals(2, t.done); assertEquals(1, t.late); assertEquals(1, t.missed)
        assertEquals(75, t.rate)
        assertEquals(10, RelationsLogic.averageGapDays(logs.filter { it.outcome != "MISSED" }, zone))
        assertNull(RelationsLogic.averageGapDays(logs.take(1), zone))
    }

    @Test fun digestNamesWhoIsDue() {
        val items = RelationsLogic.items((1..6).map { person(today.minusDays(20)).copy(name = "p$it") }, listOf(week), today, zone)
        val text = RelationsLogic.digestText(items, today, fa = false)!!
        assertTrue(text.contains("p1") && text.contains("2 more") && text.contains("6 late"))
        assertNull(RelationsLogic.digestText(emptyList(), today, true))
    }

    @Test fun keysAndPhones() {
        assertNotNull(RelationsLogic.parseKey("HIJRI:10:1"))
        assertNull(RelationsLogic.parseKey("HIJRI:13:1"))
        assertNull(RelationsLogic.parseKey("nonsense"))
    }

    @Test fun aPersonCanHaveTheirOwnGapAndOccasions() {
        val p = person(today.minusDays(40), today.minusDays(5))
        // their own gap replaces the level's 7 days
        assertEquals(today.plusDays(25), RelationsLogic.nextDue(p.copy(ownEvery = 30), week, today, zone))
        // own occasions replace the level's: the weekly level has none, so only this one counts
        val key = "HIJRI:12:10"
        val own = p.copy(ownOccasions = true, occasions = listOf(key), lastAt = 0, createdAt = ms(today.minusDays(400)))
        val due = RelationsLogic.nextDue(own, RelLevel("o", "o", "o", occasions = listOf("PERSIAN:1:1")), today, zone)!!
        val parts = Dates.parts(due, CalendarSystem.HIJRI)
        assertEquals(12, parts.month); assertEquals(10, parts.day)
        // own mode without the birthday key ignores a birthday the level would count
        val withBirth = own.copy(occasions = emptyList(), birth = RelationsLogic.key(CalendarSystem.PERSIAN, 3, 3))
        assertNull(RelationsLogic.nextDue(withBirth, RelLevel("b", "b", "b", birthday = true), today, zone))
        assertNotNull(RelationsLogic.nextDue(withBirth.copy(occasions = listOf(RelationsLogic.BIRTHDAY)), RelLevel("b", "b", "b"), today, zone))
    }

    @Test fun greetingChoicesAreManyAndSkipMourning() {
        val list = Occasions.greetingChoices()
        assertTrue(list.size > 45)
        assertTrue(list.none { it.title.contains("شهادت") || it.title.contains("عاشورا") })
        assertTrue(list.any { it.title.contains("عید فطر") } && list.any { it.title == "نوروز" } && list.any { it.title.contains("کریسمس") })
        assertEquals(list.size, list.map { it.key }.toSet().size)
    }
}
