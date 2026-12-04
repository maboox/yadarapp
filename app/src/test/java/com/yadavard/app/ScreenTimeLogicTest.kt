package com.yadavard.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** How long each app was in front, and where it stands against its limit. */
class ScreenTimeLogicTest {
    private val m = 60_000L

    @Test fun pairsResumedAndPaused() {
        val ev = listOf(UsageEvent(0, "a", true), UsageEvent(10 * m, "a", false), UsageEvent(12 * m, "b", true), UsageEvent(20 * m, "b", false),
            UsageEvent(30 * m, "a", true), UsageEvent(35 * m, "a", false))
        val u = ScreenTimeLogic.usage(ev, 0, 60 * m)
        assertEquals(15 * m, u.ms["a"]); assertEquals(8 * m, u.ms["b"]); assertNull(u.current)
    }

    @Test fun theAppStillInFrontCountsUntilNowAndIsCurrent() {
        val u = ScreenTimeLogic.usage(listOf(UsageEvent(5 * m, "a", true)), 0, 25 * m)
        assertEquals(20 * m, u.ms["a"]); assertEquals("a", u.current)
    }

    @Test fun aMissingPauseIsClosedByTheNextApp() {
        val u = ScreenTimeLogic.usage(listOf(UsageEvent(0, "a", true), UsageEvent(10 * m, "b", true)), 0, 15 * m)
        assertEquals(10 * m, u.ms["a"]); assertEquals(5 * m, u.ms["b"]); assertEquals("b", u.current)
    }

    @Test fun onlyTimeSinceMidnightCounts() {
        // opened at 23:50 yesterday (-10 min), still open at 00:30
        val u = ScreenTimeLogic.usage(listOf(UsageEvent(-10 * m, "a", true)), 0, 30 * m)
        assertEquals(30 * m, u.ms["a"])
    }

    @Test fun limitLevels() {
        val l = AppLimit("a", "A", 30)
        assertEquals(ScreenTimeLogic.Level.OK, ScreenTimeLogic.level(20 * m, l))
        assertEquals(ScreenTimeLogic.Level.WARN, ScreenTimeLogic.level(25 * m, l))
        assertEquals(ScreenTimeLogic.Level.OVER, ScreenTimeLogic.level(30 * m, l))
        assertEquals(ScreenTimeLogic.Level.WARN, ScreenTimeLogic.level(31 * m, l, extraMin = 5))
        assertEquals(ScreenTimeLogic.Level.OK, ScreenTimeLogic.level(26 * m, l.copy(warn = false)))
        assertEquals(4, ScreenTimeLogic.minutesLeft(26 * m, l))
        assertEquals(0, ScreenTimeLogic.minutesLeft(40 * m, l))
    }

    @Test fun durations() {
        assertEquals("1 h 25 min", ScreenTimeLogic.durationText(85 * m, false))
        assertEquals("2 h", ScreenTimeLogic.durationText(120 * m, false))
        assertEquals("7 min", ScreenTimeLogic.durationText(7 * m + 30_000, false))
    }

    @Test fun linesDoNotRepeatUntilAllWereSaid() {
        for (lines in listOf(ScreenTimeLogic.warnFa, ScreenTimeLogic.overFa, ScreenTimeLogic.tipsFa)) {
            var recent = emptyList<Int>()
            var last = -1
            repeat(5) { round ->
                val seen = mutableSetOf<Int>()
                repeat(lines.size) { k ->
                    val i = ScreenTimeLogic.pick(lines.size, recent, round * 31 + k * 7)
                    assertTrue(i != last)
                    seen += i; last = i
                    recent = ScreenTimeLogic.remember(lines.size, recent, i)
                }
                if (round == 0) assertEquals(lines.size, seen.size)
            }
        }
    }

    @Test fun linesAreKind() {
        val all = ScreenTimeLogic.warnFa + ScreenTimeLogic.overFa + ScreenTimeLogic.tipsFa
        for (bad in listOf("بجا", "زیاد", "نظرت چیه")) assertTrue(all.none { bad in it })
        assertEquals("۵ دقیقه از وقتِ X مانده ⏳", ScreenTimeLogic.fill(ScreenTimeLogic.warnFa[0], "X", "۵"))
    }
}
