package com.yadavard.app

import java.time.Instant
import java.time.ZoneId

// Pure Kotlin domain model: no Android imports so the logic is covered by JVM unit tests.

enum class RepeatUnit { NONE, HOURS, DAYS, WEEKS, MONTHS, YEARS, AFTER_DONE_DAYS }
enum class CalendarSystem { PERSIAN, GREGORIAN, HIJRI }
enum class AppLanguage { FA, EN }
enum class AlertStyle { NOTIFICATION, ALARM }
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Look of the app: colours, backgrounds, header gradient and corners (light/dark is [ThemeMode]). */
enum class ThemeColor { VIOLET, OCEAN, FOREST, SUNSET, BLOSSOM, PAPER, MIDNIGHT, ROYAL }

data class Reminder(
    val id: Long = 0,
    val title: String,
    val note: String = "",
    /** Category key: a built-in name such as "WORK" or the id of a user-made category. */
    val category: String = CategoryGuess.GENERAL,
    val important: Boolean = false,
    val alertStyle: AlertStyle = AlertStyle.NOTIFICATION,
    /** Anchor of the repeat rule: the first occurrence. */
    val firstAt: Long,
    /** Next occurrence that has not fired yet; 0 when a finished series has nothing left. */
    val nextAt: Long = firstAt,
    val unit: RepeatUnit = RepeatUnit.NONE,
    val every: Int = 1,
    /** ISO weekdays as bits: Monday = bit 0 ... Sunday = bit 6. */
    val weekdays: Int = 0,
    /** Day of month in [calendar]; 0 = same day as [firstAt], -1 = last day of the month. */
    val monthDay: Int = 0,
    val untilAt: Long? = null,
    /**
     * Monthly/yearly rules: the alert comes this many days after the date the rule names (negative = before),
     * e.g. -7 for "a week before the birthday of Imam Hussein". The rule's own date is [firstAt] minus this.
     */
    val offsetDays: Int = 0,
    val leadMinutes: Int = 0,
    /** Re-alert every N minutes until marked done; 0 = off. */
    val nagMinutes: Int = 0,
    val zone: String = ZoneId.systemDefault().id,
    val calendar: CalendarSystem = CalendarSystem.PERSIAN,
    val done: Boolean = false,
    val completedAt: Long = 0,
    val completedCount: Int = 0,
    /** Occurrences that passed without being done (marked "not done" or superseded by the next one). */
    val missedCount: Int = 0,
    /** A finished one-time reminder that was not done; shown apart from completed ones and not counted. */
    val missed: Boolean = false,
    /** Occurrence that has alerted and waits for "done"; 0 = nothing pending. */
    val pendingAt: Long = 0,
    /** When the last alert for [pendingAt] was shown. */
    val alertedAt: Long = 0,
    val snoozeAt: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    /** Stable id across phones (cloud sync and groups); made when first saved. */
    val uid: String = "",
    /** When it was last changed on this phone; the newer change wins when phones sync. */
    val updatedAt: Long = 0,
    /** The group it belongs to; "" for your own reminders (only those count in stats, points and the home list). */
    val groupId: String = "",
    /** Group reminder: who it is for (a user id); "" = everyone. */
    val assignee: String = "",
    /** Group reminder: "one" = one person doing it is enough, "all" = everyone does it. */
    val groupMode: String = "one",
    /** Group reminder: tell the others when someone does it. */
    val notifyOthers: Boolean = false,
    /** Group reminder: who did which occurrence, {"<occurrence>": ["<user id>", …]} (last few only). */
    val doneBy: String = "",
) {
    val inGroup: Boolean get() = groupId.isNotEmpty()
    /** A finished one-time reminder that was done from the day after it was due. Done on the day itself (or earlier) is on time. */
    val doneLate: Boolean get() {
        if (!done || missed || unit != RepeatUnit.NONE || nextAt <= 0 || completedAt <= 0) return false
        val dueDay = Instant.ofEpochMilli(nextAt).atZone(zoneId).toLocalDate()
        return Instant.ofEpochMilli(completedAt).atZone(zoneId).toLocalDate().isAfter(dueDay)
    }
    val repeating: Boolean get() = unit != RepeatUnit.NONE && unit != RepeatUnit.AFTER_DONE_DAYS
    /** Repeats at least once every day (hourly, daily or every weekday); such routines are not "events" on a calendar. */
    val isDaily: Boolean get() = unit == RepeatUnit.HOURS || (unit == RepeatUnit.DAYS && every == 1) ||
        (unit == RepeatUnit.WEEKS && every == 1 && (weekdays and 0x7F) == 0x7F)
    val zoneId: ZoneId get() = runCatching { ZoneId.of(zone) }.getOrDefault(ZoneId.systemDefault())

    /** True when the reminder has alerted (or should have) and still needs the user's attention. */
    fun needsAttention(now: Long): Boolean = !done &&
        (pendingAt > 0 || (!repeating && nextAt in 1 until now))

    /** The time shown for the reminder: the pending occurrence first, otherwise the next one. */
    fun displayAt(now: Long): Long = when {
        pendingAt > 0 -> pendingAt
        else -> nextAt
    }
}

/** One recorded outcome of a reminder occurrence (done or missed), for the stats. */
data class HistoryEntry(val reminderId: Long, val title: String, val category: String, val repeating: Boolean,
                        val occurrenceAt: Long, val done: Boolean, val recordedAt: Long,
                        /** Done, but only from the day after it was due ("done late"); counts as done everywhere else. */
                        val late: Boolean = false)

/** A free-form note (not a reminder): title, text, colour and optional pin. */
data class Note(
    val id: Long = 0,
    val title: String,
    val body: String = "",
    /** Index into the note colour palette. */
    val color: Int = 0,
    val pinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    /** Stable id across phones (cloud sync). */
    val uid: String = "",
)

/** State transitions shared by the app UI, notification actions and widgets. */
object ReminderLogic {
    fun complete(r: Reminder, now: Long): Reminder {
        val base = r.copy(completedAt = now, completedCount = r.completedCount + 1,
            snoozeAt = 0, pendingAt = 0, alertedAt = 0, missed = false)
        return when {
            r.unit == RepeatUnit.NONE -> base.copy(done = true)
            r.unit == RepeatUnit.AFTER_DONE_DAYS -> base.copy(nextAt = afterDone(r, now))
            r.nextAt == 0L -> base.copy(done = true)
            r.pendingAt > 0 -> base
            else -> {
                // Completing an upcoming occurrence early (for example a bill paid ahead of time).
                val next = Recurrence.nextAfter(r, r.nextAt)
                if (next == null) base.copy(done = true) else base.copy(nextAt = next)
            }
        }
    }

    /** The occurrence a "done" or "not done" applies to: the pending one, otherwise the upcoming one. */
    fun occurrence(r: Reminder): Long = if (r.pendingAt > 0) r.pendingAt else r.nextAt

    /**
     * Marks the current occurrence as not done ("missed"). It is recorded, unlike deleting: a one-time
     * reminder ends as missed; a repeating one moves on to its next occurrence.
     */
    fun miss(r: Reminder, now: Long): Reminder {
        val base = r.copy(missedCount = r.missedCount + 1, snoozeAt = 0, pendingAt = 0, alertedAt = 0)
        return when {
            r.unit == RepeatUnit.NONE -> base.copy(done = true, missed = true, completedAt = now)
            r.unit == RepeatUnit.AFTER_DONE_DAYS -> base.copy(nextAt = afterDone(r, now))
            r.nextAt == 0L -> base.copy(done = true)
            r.pendingAt > 0 -> base
            else -> {
                val next = Recurrence.nextAfter(r, r.nextAt)
                if (next == null) base.copy(done = true) else base.copy(nextAt = next)
            }
        }
    }

    /**
     * Brings a finished reminder back to the active list (the user ticked it by mistake). Its time is kept:
     * when that time has already passed it shows as needing attention.
     */
    fun reopen(r: Reminder, now: Long): Reminder {
        if (!r.done) return r
        val at = r.nextAt.takeIf { it > 0 } ?: r.firstAt
        return r.copy(done = false, missed = false, completedAt = 0,
            completedCount = if (r.missed) r.completedCount else (r.completedCount - 1).coerceAtLeast(0),
            missedCount = if (r.missed) (r.missedCount - 1).coerceAtLeast(0) else r.missedCount,
            nextAt = at, pendingAt = if (at in 1..now) at else 0, snoozeAt = 0, alertedAt = 0)
    }

    /** Skips the upcoming occurrence of a repeating reminder without counting it as done. */
    fun skip(r: Reminder): Reminder {
        if (!r.repeating) return r
        val next = Recurrence.nextAfter(r, maxOf(r.nextAt, r.pendingAt))
        return if (next == null) r.copy(done = true, pendingAt = 0, snoozeAt = 0)
        else r.copy(nextAt = next, pendingAt = 0, snoozeAt = 0, alertedAt = 0)
    }

    fun snooze(r: Reminder, now: Long, minutes: Int): Reminder {
        val until = now + minutes.coerceIn(1, 24 * 60) * 60_000L
        return r.copy(snoozeAt = until, pendingAt = if (r.pendingAt > 0) r.pendingAt else r.displayAt(now).takeIf { it > 0 } ?: now)
    }

    /** Called when the occurrence at [at] fires. Repeating series move straight to their next occurrence. */
    fun onDue(r: Reminder, at: Long, now: Long): Reminder {
        val next = if (r.repeating) Recurrence.nextAfter(r, maxOf(now, at)) ?: 0L else r.nextAt
        // A still-pending earlier occurrence is replaced by this one, so it counts as missed.
        val superseded = r.repeating && r.pendingAt > 0 && r.pendingAt != at
        return r.copy(nextAt = next, pendingAt = at, alertedAt = now, snoozeAt = 0,
            missedCount = r.missedCount + if (superseded) 1 else 0)
    }

    fun afterDone(r: Reminder, now: Long): Long {
        val zone = r.zoneId
        val time = Instant.ofEpochMilli(r.firstAt).atZone(zone).toLocalTime().withSecond(0).withNano(0)
        return Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            .plusDays(r.every.coerceIn(1, 10_000).toLong()).atTime(time).atZone(zone).toInstant().toEpochMilli()
    }
}
