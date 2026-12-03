package com.yadavard.app

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.floor

// Pure code for the medicine feature: which doses fall on which day, how many days of stock are left, and how each
// dose is counted. No Android imports, so it is covered by JVM unit tests.

/** One time of day to take a medicine, and how much each time. */
data class MedTime(val minute: Int, val dose: Double)

/** How a medicine is scheduled. [schedule]: EVERY_N (every [everyN] days, 1 = daily), WEEKDAYS (bits, Monday = bit 0) or AS_NEEDED. */
data class Med(
    val id: Long = 0,
    /** Stable id across phones (cloud sync). */
    val uid: String = "",
    val name: String,
    /** PILL, CAPSULE, SYRUP, INJECTION, DROPS, INHALER, CREAM or OTHER. */
    val form: String = "PILL",
    /** What is written on the box, e.g. "500 mg". */
    val strength: String = "",
    /** What one dose is counted in: "tablet", "ml", "puff"… (free text). */
    val unit: String = "",
    val times: List<MedTime> = listOf(MedTime(8 * 60, 1.0)),
    val schedule: String = "EVERY_N",
    val everyN: Int = 1,
    val weekdays: Int = 0,
    /** The first day (epoch day) and the last (0 = no end) of the course. */
    val startDay: Long = 0,
    val endDay: Long = 0,
    /** How much is left, in the same unit as a dose. */
    val stock: Double = 0.0,
    /** Warn when this many days (or fewer) of stock are left. */
    val lowDays: Int = 5,
    /** A usual pack, added by "I refilled". */
    val packSize: Double = 0.0,
    /** ANY, BEFORE, AFTER, WITH or EMPTY (before/after/with a meal, or on an empty stomach). */
    val food: String = "ANY",
    val note: String = "",
    val active: Boolean = true,
    /** Alert again every this many minutes until it is taken (0 = once). */
    val nagMin: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = 0,
) {
    val asNeeded: Boolean get() = schedule == "AS_NEEDED"
    val unitText: String get() = unit.ifBlank { MedLogic.defaultUnit(form) }
}

/** One recorded dose. [scheduledAt] is the planned time (0 for a dose taken as needed); [status] is TAKEN, LATE, SKIPPED or MISSED. */
data class MedLog(val id: Long = 0, val medId: Long, val medUid: String, val scheduledAt: Long, val at: Long, val dose: Double, val status: String)

/** A planned dose: which medicine, when, and how much. */
data class Dose(val med: Med, val at: Long, val dose: Double)

object MedLogic {
    /** A dose taken within this many minutes of its time is "on time", later is "late". */
    const val ON_TIME_MIN = 60
    /** A dose nobody recorded this many minutes after its time counts as missed. */
    const val MISS_AFTER_MIN = 240

    val forms = listOf("PILL", "CAPSULE", "SYRUP", "INJECTION", "DROPS", "INHALER", "CREAM", "OTHER")

    fun defaultUnit(form: String): String = when (form) {
        "SYRUP" -> "میلی‌لیتر"; "INJECTION" -> "واحد"; "DROPS" -> "قطره"; "INHALER" -> "پاف"; "CREAM" -> "بار مصرف"; else -> "عدد"
    }

    /** True when the medicine is to be taken on [day]. */
    fun isScheduled(med: Med, day: LocalDate): Boolean {
        if (!med.active || med.asNeeded) return false
        val d = day.toEpochDay()
        if (d < med.startDay || (med.endDay > 0 && d > med.endDay)) return false
        return when (med.schedule) {
            "WEEKDAYS" -> med.weekdays and (1 shl (day.dayOfWeek.value - 1)) != 0
            else -> (d - med.startDay) % med.everyN.coerceAtLeast(1) == 0L
        }
    }

    fun at(day: LocalDate, minute: Int, zone: ZoneId): Long = day.atTime(minute / 60, minute % 60).atZone(zone).toInstant().toEpochMilli()

    /** The doses planned on [day], in time order. */
    fun dosesOn(med: Med, day: LocalDate, zone: ZoneId): List<Dose> =
        if (!isScheduled(med, day)) emptyList() else med.times.sortedBy { it.minute }.map { Dose(med, at(day, it.minute, zone), it.dose) }

    fun dosesOn(meds: List<Med>, day: LocalDate, zone: ZoneId): List<Dose> = meds.flatMap { dosesOn(it, day, zone) }.sortedBy { it.at }

    /** How much is taken on an average day (0 when taken only as needed). */
    fun perDay(med: Med): Double {
        if (med.asNeeded) return 0.0
        val sum = med.times.sumOf { it.dose }
        return when (med.schedule) {
            "WEEKDAYS" -> sum * Integer.bitCount(med.weekdays and 0x7F) / 7.0
            else -> sum / med.everyN.coerceAtLeast(1)
        }
    }

    /** Whole days the stock lasts at the planned rate, or null when no rate is known. */
    fun daysLeft(med: Med): Int? {
        val rate = perDay(med)
        if (rate <= 0.0) return null
        return floor(med.stock / rate + 1e-9).toInt().coerceAtLeast(0)
    }

    /** Running low: the stock lasts [Med.lowDays] days or fewer (and the medicine is in use). */
    fun isLow(med: Med): Boolean {
        if (!med.active) return false
        val left = daysLeft(med) ?: return false
        return left <= med.lowDays
    }

    /** The day the stock runs out if all planned doses are taken, or null. */
    fun runOutDay(med: Med, today: LocalDate): LocalDate? = daysLeft(med)?.let { today.plusDays(it.toLong()) }

    /** TAKEN when taken within the on-time window of its time, otherwise LATE. */
    fun takenStatus(scheduledAt: Long, takenAt: Long, onTimeMin: Int = ON_TIME_MIN): String =
        if (scheduledAt <= 0 || takenAt <= scheduledAt + onTimeMin * 60_000L) "TAKEN" else "LATE"

    enum class State { TAKEN, LATE, SKIPPED, MISSED, DUE, UPCOMING }

    /** A planned dose with what happened to it. */
    data class Slot(val dose: Dose, val log: MedLog?, val state: State)

    /**
     * The state of every dose planned on [day]: recorded ones show what was recorded; unrecorded ones are UPCOMING before
     * their time, DUE until [missAfterMin] has passed and MISSED after that.
     */
    fun slots(meds: List<Med>, logs: List<MedLog>, day: LocalDate, now: Long, zone: ZoneId, missAfterMin: Int = MISS_AFTER_MIN): List<Slot> {
        val byKey = logs.filter { it.scheduledAt > 0 }.associateBy { it.medId to it.scheduledAt }
        return dosesOn(meds, day, zone).map { d ->
            val log = byKey[d.med.id to d.at]
            val state = when {
                log != null -> when (log.status) { "TAKEN" -> State.TAKEN; "LATE" -> State.LATE; "SKIPPED" -> State.SKIPPED; else -> State.MISSED }
                d.at > now -> State.UPCOMING
                now < d.at + missAfterMin * 60_000L -> State.DUE
                else -> State.MISSED
            }
            Slot(d, log, state)
        }
    }

    /** Planned doses of the last [days] days (up to now) that nobody recorded and whose time has long passed. */
    fun unrecordedMissed(meds: List<Med>, logs: List<MedLog>, now: Long, zone: ZoneId, days: Int = 3, missAfterMin: Int = MISS_AFTER_MIN): List<Dose> {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return (days downTo 0).flatMap { back -> slots(meds, logs, today.minusDays(back.toLong()), now, zone, missAfterMin) }
            .filter { it.log == null && it.state == State.MISSED }.map { it.dose }
    }

    /** The first planned dose after [after] that is not recorded yet (within [horizonDays] days), or null. */
    fun nextDose(meds: List<Med>, logs: List<MedLog>, after: Long, zone: ZoneId, horizonDays: Int = 14): Dose? {
        val start = Instant.ofEpochMilli(after).atZone(zone).toLocalDate()
        val recorded = logs.filter { it.scheduledAt > 0 }.map { it.medId to it.scheduledAt }.toSet()
        for (i in 0..horizonDays) {
            val d = dosesOn(meds, start.plusDays(i.toLong()), zone).firstOrNull { it.at > after && (it.med.id to it.at) !in recorded }
            if (d != null) return d
        }
        return null
    }

    class Tally(var taken: Int = 0, var late: Int = 0, var missed: Int = 0) {
        val total get() = taken + late + missed
        /** Share of planned doses that were taken at all (late ones count). */
        val rate get() = if (total == 0) null else (taken + late) * 100 / total
        fun add(status: String) { when (status) { "TAKEN" -> taken++; "LATE" -> late++; else -> missed++ } }
    }

    fun tally(logs: List<MedLog>): Tally = Tally().also { t -> logs.filter { it.scheduledAt > 0 }.forEach { t.add(it.status) } }

    /** "Metformin 500 mg" style one-line description of a dose: "2 tablets". */
    fun doseText(dose: Double, unit: String, fa: Boolean): String {
        val n = if (dose == floor(dose)) dose.toInt().toString() else dose.toString().trimEnd('0').trimEnd('.')
        val num = if (fa) Dates.digits(n, AppLanguage.FA) else n
        return "$num $unit"
    }

    /** A weekday mask as ISO days (1 = Monday). */
    fun weekdayList(mask: Int): List<DayOfWeek> = DayOfWeek.entries.filter { mask and (1 shl (it.value - 1)) != 0 }

    /** The standard time sets of "how many times a day". */
    fun presetTimes(count: Int, dose: Double = 1.0): List<MedTime> = when (count) {
        1 -> listOf(8 * 60)
        2 -> listOf(8 * 60, 20 * 60)
        3 -> listOf(8 * 60, 14 * 60, 20 * 60)
        4 -> listOf(8 * 60, 12 * 60, 16 * 60, 20 * 60)
        else -> (0 until count.coerceIn(1, 12)).map { 7 * 60 + it * (14 * 60 / count.coerceIn(1, 12)) }
    }.map { MedTime(it, dose) }
}
