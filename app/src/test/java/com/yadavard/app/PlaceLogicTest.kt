package com.yadavard.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceLogicTest {
    private val home = PlaceAlert(id = 1, title = "نان", lat = 35.7000, lng = 51.4000, radius = 300)
    // about 1.1 km north
    private val far = 35.7100 to 51.4000

    @Test fun distanceIsRight() {
        val d = PlaceLogic.distance(35.70, 51.40, 35.71, 51.40)
        assertTrue(d in 1100.0..1125.0)
    }

    @Test fun firstFixOnlyLearns() {
        val s = PlaceLogic.onFix(home, 35.7000, 51.4000, 20f, 0)
        assertTrue(s is PlaceLogic.Step.Keep)
        assertEquals(true, (s as PlaceLogic.Step.Keep).alert.inside)
    }

    @Test fun arrivingFiresNow() {
        val out = home.copy(inside = false)
        assertTrue(PlaceLogic.onFix(out, 35.7005, 51.4000, 20f, 0) is PlaceLogic.Step.Fire)
        // leaving does not fire an arrival alert
        val inn = home.copy(inside = true)
        assertTrue(PlaceLogic.onFix(inn, far.first, far.second, 20f, 0) is PlaceLogic.Step.Keep)
    }

    @Test fun delayedAndCancelled() {
        val a = home.copy(inside = false, delayMin = 10)
        val s = PlaceLogic.onFix(a, 35.7000, 51.4000, 20f, 1_000) as PlaceLogic.Step.Keep
        assertEquals(1_000 + 600_000L, s.alert.pendingAt)
        // left again before the time: cancelled
        val back = PlaceLogic.onFix(s.alert, far.first, far.second, 20f, 100_000) as PlaceLogic.Step.Keep
        assertEquals(0L, back.alert.pendingAt)
        // stayed: due
        assertTrue(PlaceLogic.due(s.alert, 700_000) is PlaceLogic.Step.Fire)
    }

    @Test fun leavingWithMargin() {
        val a = home.copy(trigger = "EXIT", inside = true)
        // 330 m: on the edge (inside the 50 m margin) → nothing
        assertTrue(PlaceLogic.onFix(a, 35.70297, 51.4000, 20f, 0) is PlaceLogic.Step.Keep)
        assertTrue(PlaceLogic.onFix(a, far.first, far.second, 20f, 0) is PlaceLogic.Step.Fire)
    }

    @Test fun roughFixIgnoredAndOnceSwitchesOff() {
        val a = home.copy(inside = false)
        assertTrue(PlaceLogic.onFix(a, 35.7000, 51.4000, 2000f, 0) is PlaceLogic.Step.Keep)
        assertEquals(false, PlaceLogic.afterFire(a.copy(once = true), 5).active)
        assertEquals(true, PlaceLogic.afterFire(a, 5).active)
    }
}

class PlaceRulesTest {
    private val utc = java.time.ZoneId.of("UTC")
    // 2026-12-07 is a Monday; 09:00 and 23:00 UTC
    private val mon9 = java.time.ZonedDateTime.of(2026, 12, 7, 9, 0, 0, 0, utc).toInstant().toEpochMilli()
    private val mon23 = mon9 + 14 * 3_600_000L
    private val work = PlaceAlert(id = 1, title = "سلام", lat = 35.7, lng = 51.4, radius = 300, inside = false)

    @Test fun hoursWindow() {
        val a = work.copy(fromMin = 7 * 60, toMin = 12 * 60)
        assertTrue(PlaceLogic.onFix(a, 35.7, 51.4, 20f, mon9, utc) is PlaceLogic.Step.Fire)
        assertTrue(PlaceLogic.onFix(a, 35.7, 51.4, 20f, mon23, utc) is PlaceLogic.Step.Keep)
        // overnight window 22:00–06:00
        val night = work.copy(fromMin = 22 * 60, toMin = 6 * 60)
        assertTrue(PlaceLogic.onFix(night, 35.7, 51.4, 20f, mon23, utc) is PlaceLogic.Step.Fire)
        assertTrue(PlaceLogic.onFix(night, 35.7, 51.4, 20f, mon9, utc) is PlaceLogic.Step.Keep)
    }

    @Test fun perDayAndWeekdays() {
        val a = work.copy(perDay = 1)
        val fired = PlaceLogic.afterFire(a, mon9, utc)
        assertEquals(1, fired.firedCount)
        assertTrue(!PlaceLogic.allowed(fired, mon9 + 3_600_000L, utc))
        assertTrue(PlaceLogic.allowed(fired, mon9 + 86_400_000L, utc))
        // only on Tuesday (bit 1): not on Monday
        assertTrue(!PlaceLogic.allowed(work.copy(days = 0b10), mon9, utc))
        assertTrue(PlaceLogic.allowed(work.copy(days = 0b1), mon9, utc))
    }
}
