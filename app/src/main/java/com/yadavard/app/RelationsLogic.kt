package com.yadavard.app

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// Pure code for the relationships feature: who is due when, and how a contact is counted. No Android imports, so it is
// covered by JVM unit tests.

/** What counts as keeping in touch. Each level says which of these it accepts. */
enum class ContactKind(val bit: Int) { CALL(1), MESSAGE(2), VISIT(4) }

/**
 * A group of people with one rule: a gap in days ([everyDays], 0 = none), occasions to greet them on ([occasions], as
 * "HIJRI:10:1" = calendar:month:day) and, optionally, their own birthday ([birthday]). A level may have several.
 */
data class RelLevel(val id: String, val name: String, val emoji: String, val everyDays: Int = 0,
                    val occasions: List<String> = emptyList(), val birthday: Boolean = false, val kinds: Int = 7) {
    fun accepts(kind: ContactKind) = kinds and kind.bit != 0
}

data class Person(
    val id: Long = 0,
    /** Stable id across phones (cloud sync). */
    val uid: String = "",
    val name: String,
    val phone: String = "",
    /** The phone's own id of this contact (to open it), when it was picked from the contacts. */
    val contactKey: String = "",
    val levelId: String,
    /** When you last kept in touch (any accepted kind); 0 = never. */
    val lastAt: Long = 0,
    /** Where the gap is counted from after you skipped one: the later of this and [lastAt]. */
    val baseAt: Long = 0,
    /** The last occasion day (epoch day) that was skipped on purpose. */
    val skipOcc: Long = 0,
    /** Hidden from "today" until this day (epoch day); the due day does not change, so it turns into "late". */
    val snoozeDay: Long = 0,
    /** Their birthday as "CAL:month:day" (any calendar), or "". */
    val birth: String = "",
    /** A gap of their own in days that replaces the level's (0 = the level's). */
    val ownEvery: Int = 0,
    /** Their own occasions ("CAL:month:day", and [RelationsLogic.BIRTHDAY]); used instead of the level's when [ownOccasions]. */
    val occasions: List<String> = emptyList(),
    val ownOccasions: Boolean = false,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = 0,
)

/** One time you kept in touch (or skipped it). [outcome] is DONE, LATE or MISSED. */
data class ContactLog(val id: Long = 0, val personId: Long, val personUid: String, val at: Long, val dueDay: Long, val kind: String,
                      val outcome: String, val levelId: String = "")

object RelationsLogic {
    /** An occasion this many days past is still waiting for you; after that it is let go. */
    const val OCCASION_GRACE = 7

    fun defaultLevels(): List<RelLevel> = listOf(
        RelLevel("week", "هفتگی", "📞", everyDays = 7, kinds = 3),
        RelLevel("fortnight", "هر دو هفته", "💬", everyDays = 14, kinds = 7),
        RelLevel("month", "ماهی یک بار", "🗓️", everyDays = 30, kinds = 7),
        RelLevel("eids", "اعیاد و تولد", "🎉", occasions = listOf("PERSIAN:1:1", "HIJRI:10:1", "HIJRI:12:10", "HIJRI:12:18"), birthday = true, kinds = 3),
    )

    /** Occasions that are worth a message, for the level editor: key ("CAL:month:day") and what to show. */
    val occasionChoices: List<Pair<String, String>> by lazy { Occasions.greetingChoices().map { it.key to it.title } }

    /** The key that stands for the person's own birthday inside a person's own list of occasions. */
    const val BIRTHDAY = "BIRTHDAY"

    fun parseKey(key: String): Triple<CalendarSystem, Int, Int>? {
        val parts = key.split(':')
        if (parts.size != 3) return null
        val cal = runCatching { CalendarSystem.valueOf(parts[0]) }.getOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        return if (m in 1..12 && d in 1..31) Triple(cal, m, d) else null
    }

    fun key(cal: CalendarSystem, month: Int, day: Int) = "${cal.name}:$month:$day"

    fun day(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    /** The first date on or after [from] that falls on the occasion [key]. */
    fun occurrence(key: String, from: LocalDate): LocalDate? {
        val (cal, m, d) = parseKey(key) ?: return null
        return Occasions.nextDate(cal, m, d, from)
    }

    /** The day the gap runs out: counted from the last contact, or from the last skip when that was later. Null without a gap. */
    fun intervalDue(p: Person, level: RelLevel, zone: ZoneId): LocalDate? {
        val every = if (p.ownEvery > 0) p.ownEvery else level.everyDays
        if (every <= 0) return null
        var base = if (p.lastAt > 0) day(p.lastAt, zone) else day(p.createdAt, zone)
        if (p.baseAt > 0) base = maxOf(base, day(p.baseAt, zone))
        return base.plusDays(every.toLong())
    }

    /**
     * The day the next contact with [p] is due, or null when nothing is (a level without a gap or occasions).
     * The gap counts from the last contact (or the last skip); an occasion is due on its day unless you were in touch
     * from the day before it, or skipped it, or the person was added after it.
     */
    fun nextDue(p: Person, level: RelLevel, today: LocalDate, zone: ZoneId): LocalDate? {
        val candidates = mutableListOf<LocalDate>()
        val created = day(p.createdAt, zone)
        val last = if (p.lastAt > 0) day(p.lastAt, zone) else null
        intervalDue(p, level, zone)?.let { candidates += it }
        fun occasion(key: String) {
            var from = today.minusDays(OCCASION_GRACE.toLong())
            repeat(3) {
                val o = occurrence(key, from) ?: return
                from = o.plusDays(1)
                if (o.isBefore(created)) return@repeat
                if (o.toEpochDay() <= p.skipOcc) return@repeat
                if (last != null && !last.isBefore(o.minusDays(1))) return@repeat
                candidates += o
                return
            }
        }
        // a person's own list replaces the level's occasions (and says on its own whether the birthday counts)
        val occasionKeys = if (p.ownOccasions) p.occasions.filter { it != BIRTHDAY } else level.occasions
        val birthday = if (p.ownOccasions) BIRTHDAY in p.occasions else level.birthday
        occasionKeys.forEach { occasion(it) }
        if (birthday && p.birth.isNotBlank()) occasion(p.birth)
        return candidates.minOrNull()
    }

    /** DONE when kept in touch on the due day or before, LATE from the day after (the same rule as reminders). */
    fun outcome(doneDay: LocalDate, dueDay: LocalDate): String = if (doneDay.isAfter(dueDay)) "LATE" else "DONE"

    enum class Status { LATE, TODAY, SOON, LATER, NONE }

    fun status(due: LocalDate?, today: LocalDate, soonDays: Int = 7): Status = when {
        due == null -> Status.NONE
        due.isBefore(today) -> Status.LATE
        due == today -> Status.TODAY
        !due.isAfter(today.plusDays(soonDays.toLong())) -> Status.SOON
        else -> Status.LATER
    }

    /** One person with what is due for them. */
    data class Item(val person: Person, val level: RelLevel?, val due: LocalDate?, val status: Status)

    fun items(people: List<Person>, levels: List<RelLevel>, today: LocalDate, zone: ZoneId): List<Item> {
        val byId = levels.associateBy { it.id }
        return people.map { p ->
            val level = byId[p.levelId]
            val due = level?.let { nextDue(p, it, today, zone) }
            Item(p, level, due, status(due, today))
        }
    }

    /** Who to show in "today": late ones first (the longest overdue first), then those due today; snoozed ones wait. */
    fun todayList(items: List<Item>, today: LocalDate): List<Item> = items
        .filter { (it.status == Status.LATE || it.status == Status.TODAY) && it.person.snoozeDay <= today.toEpochDay() }
        .sortedWith(compareBy({ it.due }, { it.person.name }))

    /** Tallies of outcomes. Late ones count as done in [rate], like everywhere else. */
    class Tally(var done: Int = 0, var late: Int = 0, var missed: Int = 0) {
        val total get() = done + late + missed
        val rate get() = if (total == 0) null else (done + late) * 100 / total
        fun add(outcome: String) { when (outcome) { "DONE" -> done++; "LATE" -> late++; else -> missed++ } }
    }

    fun tally(logs: List<ContactLog>): Tally = Tally().also { t -> logs.forEach { t.add(it.outcome) } }

    /** The average number of days between your contacts with one person (from the log), or null with fewer than two. */
    fun averageGapDays(logs: List<ContactLog>, zone: ZoneId): Int? {
        val days = logs.filter { it.outcome != "MISSED" }.map { day(it.at, zone).toEpochDay() }.distinct().sorted()
        if (days.size < 2) return null
        return ((days.last() - days.first()) / (days.size - 1)).toInt()
    }

    /** "Today: A, B and 3 more" for the daily notification, or null when nobody is due. */
    fun digestText(list: List<Item>, today: LocalDate, fa: Boolean): String? {
        if (list.isEmpty()) return null
        val late = list.count { it.status == Status.LATE }
        val names = list.take(4).joinToString(if (fa) "، " else ", ") { it.person.name }
        val more = list.size - 4
        val moreText = if (more > 0) (if (fa) " و ${more} نفر دیگر" else " and $more more") else ""
        val lateText = if (late > 0) (if (fa) " (${late} نفر عقب‌افتاده)" else " ($late late)") else ""
        return names + moreText + lateText
    }
}
