package com.yadavard.app

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** One change the assistant proposes. Nothing is applied until the user confirms (or the countdown ends). */
sealed class AssistantAction {
    data class Create(val draft: Reminder) : AssistantAction()
    data class Update(val before: Reminder, val after: Reminder) : AssistantAction()
    data class Delete(val target: Reminder) : AssistantAction()
    data class Complete(val target: Reminder) : AssistantAction()
    data class Miss(val target: Reminder) : AssistantAction()
    data class Postpone(val target: Reminder, val minutes: Int) : AssistantAction()
    data class NoteCreate(val note: Note) : AssistantAction()
    data class NoteUpdate(val before: Note, val after: Note) : AssistantAction()
    data class NoteDelete(val note: Note) : AssistantAction()
    /** Income or expense reported by voice or text (money is turned on in Settings). */
    data class ExpenseCreate(val txn: Txn) : AssistantAction()

    /** A one-time reminder whose time already passed cannot be saved as is. */
    fun needsFix(now: Long): Boolean = when (this) {
        is Create -> !draft.repeating && draft.nextAt <= now
        is Update -> !after.repeating && after.nextAt <= now && after.nextAt != before.nextAt
        else -> false
    }
}

/** An existing reminder (at a given occurrence) or note the assistant points to when answering a question. */
data class ShownItem(val reminder: Reminder? = null, val note: Note? = null, val at: Long = 0)

/** What one request to the assistant may do, so a careless or abusive request cannot flood the phone or burn tokens. */
object AssistantLimits {
    const val MAX_ACTIONS = 25
    /** A typed request longer than this is not sent. */
    const val MAX_TEXT = 2000
}

data class AssistantResult(val heard: String, val reply: String, val actions: List<AssistantAction>,
                           val shown: List<ShownItem> = emptyList(), val choices: List<String> = emptyList())

object Assistant {
    /**
     * Describes the user's reminders and the coming week so the model can find, change and summarise them.
     * Kept short on purpose: a long context made answers slow. Daily routines are listed once, not every day.
     */
    fun context(context: Context): String {
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val cal = Prefs.calendar(context)
        val all = Repo.all(context)
        val active = all.filter { !it.done }.sortedBy { it.displayAt(now) }.take(80)
        val done = all.filter { it.done }.sortedByDescending { it.completedAt }.take(8)
        fun line(r: Reminder): String {
            val at = r.displayAt(now)
            val whenText = if (at > 0) ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(at), zone).toLocalDateTime().toString().take(16) +
                " (" + Dates.formatDate(Dates.localDate(at, zone), cal, AppLanguage.FA, withWeekday = true) + ")" else "-"
            val flags = buildList {
                add(r.unit.name + if (r.every > 1) "x${r.every}" else "")
                if (r.alertStyle == AlertStyle.ALARM) add("ALARM")
                if (r.important) add("important")
                if (r.category != CategoryGuess.GENERAL) add("cat=" + r.category)
                if (r.needsAttention(now)) add("OVERDUE")
                if (r.calendar != CalendarSystem.PERSIAN && r.repeating) add("calendar=${r.calendar.name}")
                if (r.offsetDays != 0) add("offset_days=${r.offsetDays}")
                if (r.leadMinutes > 0) add("lead=${r.leadMinutes}m")
                if (r.nagMinutes > 0) add("nag=${r.nagMinutes}m")
                if (r.missed) add("ENDED_NOT_DONE")
                if (r.completedCount > 0 || r.missedCount > 0) add("done_count=${r.completedCount},missed_count=${r.missedCount}")
            }.joinToString(",")
            return "#${r.id} | ${r.title} | next: $whenText | $flags" + if (r.note.isNotBlank()) " | note: ${r.note.take(60)}" else ""
        }
        val today = LocalDate.now(zone)
        val agenda = buildString {
            for (d in 0 until 15) {
                val day = today.plusDays(d.toLong())
                val s = Dates.startOfDay(day, zone)
                val e = Dates.startOfDay(day.plusDays(1), zone)
                val items = active.filter { !it.isDaily }.flatMap { r -> Recurrence.occurrencesIn(r, s, e, 6).map { r to it } }.sortedBy { it.second }
                if (items.isEmpty()) continue
                append(day).append(" ").append(Dates.formatDate(day, cal, AppLanguage.FA, withWeekday = true)).append(": ")
                append(items.joinToString("; ") { (r, at) -> Dates.formatTime(at, zone, AppLanguage.EN) + " " + r.title + " #" + r.id })
                append('\n')
            }
        }
        return buildString {
            append("ACTIVE REMINDERS (id | title | next due | flags):\n")
            if (active.isEmpty()) append("(none)\n") else active.forEach { append(line(it)).append('\n') }
            if (done.isNotEmpty()) { append("RECENTLY COMPLETED:\n"); done.forEach { append(line(it)).append('\n') } }
            append(Finance.contextLine(context))
            append("AGENDA FOR THE NEXT 15 DAYS (daily/hourly routines are omitted here; they happen every day at their time):\n").append(agenda.ifBlank { "(empty)\n" })
            if (Plugins.notesOn) {
                val notes = Repo.notes(context).take(60)
                append("NOTES (id | title | last edited | text):\n")
                if (notes.isEmpty()) append("(none)\n") else notes.forEach { n ->
                    append("N").append(n.id).append(" | ").append(n.title.ifBlank { "-" }).append(" | ")
                        .append(ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(n.updatedAt), zone).toLocalDate())
                        .append(" | ").append(n.body.replace("\n", " / ").take(400)).append('\n')
                }
            }
        }
    }

    /** Applies the fields present in [c] to [r]; timing changes restart the schedule from the new time. */
    fun applyChanges(context: Context, r: Reminder, c: JSONObject): Reminder {
        fun str(n: String) = if (!c.has(n) || c.isNull(n)) null else c.optString(n).trim().takeIf { it.isNotBlank() && it != "null" }
        fun int(n: String) = str(n)?.toDoubleOrNull()?.toInt()
        val zone = r.zoneId
        var out = r
        str("title")?.let { out = out.copy(title = it.take(200)) }
        if (c.has("note")) out = out.copy(note = str("note").orEmpty())
        str("category")?.let { v -> out = out.copy(category = Categories.resolve(context, v)) }
        if (c.has("important") && !c.isNull("important")) out = out.copy(important = c.optBoolean("important"))
        when (str("alert_style")?.uppercase()) {
            "ALARM" -> out = out.copy(alertStyle = AlertStyle.ALARM)
            "NOTIFICATION" -> out = out.copy(alertStyle = AlertStyle.NOTIFICATION)
        }
        int("lead_minutes")?.let { out = out.copy(leadMinutes = it.coerceIn(0, 525_600)) }
        int("nag_minutes")?.let { out = out.copy(nagMinutes = it.coerceIn(0, 1440)) }

        var timing = false
        str("first_at")?.let { v -> runCatching { ZonedDateTime.parse(v).toInstant().toEpochMilli() }.getOrNull()?.let { out = out.copy(firstAt = it); timing = true } }
        str("unit")?.let { v -> runCatching { RepeatUnit.valueOf(v.uppercase()) }.getOrNull()?.let { out = out.copy(unit = it); timing = true } }
        int("every")?.let { out = out.copy(every = it.coerceIn(1, 10_000)); timing = true }
        c.optJSONArray("weekdays")?.let { days ->
            var mask = 0
            for (i in 0 until days.length()) days.optInt(i).takeIf { it in 1..7 }?.let { mask = mask or (1 shl (it - 1)) }
            if (mask != 0) { out = out.copy(weekdays = mask); timing = true }
        }
        int("month_day")?.let { out = out.copy(monthDay = it.coerceIn(-1, 31)); timing = true }
        // A date said in its own calendar (or an occasion): the app finds the day, so Hijri and Gregorian dates stay exact.
        var anchored = c.has("first_at") && str("first_at") != null
        str("calendar")?.let { v -> runCatching { CalendarSystem.valueOf(v.uppercase()) }.getOrNull()?.let { out = out.copy(calendar = it); timing = true } }
        val said = Occasions.resolve(str("occasion"), str("date_calendar") ?: str("calendar"), int("date_month"), int("date_day"),
            int("date_year"), LocalDate.now(zone))
        val offset = int("offset_days")?.coerceIn(-Recurrence.MAX_OFFSET, Recurrence.MAX_OFFSET)
        if (said != null) {
            val time = str("first_at")?.let { v -> runCatching { ZonedDateTime.parse(v).toLocalTime() }.getOrNull() }
                ?: java.time.Instant.ofEpochMilli(out.firstAt).atZone(zone).toLocalTime()
            val shift = offset ?: if (out.offsetDays != 0) out.offsetDays else 0
            val rule = out.unit == RepeatUnit.MONTHS || out.unit == RepeatUnit.YEARS
            out = out.copy(firstAt = said.date.plusDays(shift.toLong()).atTime(time).atZone(zone).toInstant().toEpochMilli(),
                calendar = str("save_as")?.let { v -> runCatching { CalendarSystem.valueOf(v.uppercase()) }.getOrNull() } ?: said.calendar,
                offsetDays = if (rule) shift else 0)
            anchored = true; timing = true
        } else if (offset != null) {
            // Only the offset changes: the date the rule names stays, the alert moves with it.
            val rule = out.unit == RepeatUnit.MONTHS || out.unit == RepeatUnit.YEARS
            val anchor = if (out.nextAt > 0) out.nextAt else out.firstAt
            if (rule && !anchored) {
                out = out.copy(firstAt = java.time.Instant.ofEpochMilli(anchor).atZone(zone).plusDays((offset - out.offsetDays).toLong()).toInstant().toEpochMilli())
                anchored = true
            }
            out = out.copy(offsetDays = if (rule) offset else 0); timing = true
        }
        if (c.has("until")) {
            out = out.copy(untilAt = str("until")?.let { v -> runCatching { LocalDate.parse(v.take(10)).atTime(23, 59).atZone(zone).toInstant().toEpochMilli() }.getOrNull() })
            timing = true
        }
        if (timing) {
            if (!anchored) {
                // Keep the current next time as the new anchor when only the rule changed.
                val anchor = if (out.nextAt > 0) out.nextAt else out.firstAt
                out = out.copy(firstAt = anchor)
            }
            out = Recurrence.align(out.copy(done = false, pendingAt = 0, alertedAt = 0, snoozeAt = 0))
            if (out.repeating && out.nextAt <= System.currentTimeMillis())
                Recurrence.nextAfter(out, System.currentTimeMillis())?.let { out = out.copy(nextAt = it) }
        }
        return out
    }

    /** Short human-readable list of what differs between [a] and [b]. */
    fun describeChanges(a: Reminder, b: Reminder): List<String> = buildList {
        val zone = b.zoneId
        fun whenText(r: Reminder) = if (r.nextAt > 0) Dates.friendlyDay(Dates.localDate(r.nextAt, zone), LocalDate.now(zone), AppDisplay.calendar, AppDisplay.language) +
            " " + Dates.formatTime(r.nextAt, zone, AppDisplay.language) else "-"
        if (a.title != b.title) add(t("عنوان جدید: ", "New title: ") + b.title)
        if (a.nextAt != b.nextAt) add(t("زمان: ", "Time: ") + whenText(a) + t(" ← ", " → ") + whenText(b))
        if (a.unit != b.unit || a.every != b.every || a.weekdays != b.weekdays || a.monthDay != b.monthDay || a.offsetDays != b.offsetDays || a.calendar != b.calendar) add(t("تکرار: ", "Repeat: ") + repeatLabel(b))
        if (a.untilAt != b.untilAt) add(b.untilAt?.let { t("پایان تکرار: ", "Ends: ") + Dates.formatDate(Dates.localDate(it, zone), AppDisplay.calendar, AppDisplay.language) }
            ?: t("بدون تاریخ پایان", "No end date"))
        if (a.alertStyle != b.alertStyle) add(if (b.alertStyle == AlertStyle.ALARM) t("نوع: زنگ تمام‌صفحه", "Type: full-screen alarm") else t("نوع: اعلان", "Type: notification"))
        if (a.important != b.important) add(if (b.important) t("مهم شد", "Marked important") else t("دیگر مهم نیست", "No longer important"))
        if (a.leadMinutes != b.leadMinutes) add(t("یادآوری زودتر: ", "Advance notice: ") + leadLabel(b.leadMinutes))
        if (a.nagMinutes != b.nagMinutes) add(t("تکرار تا انجام: ", "Repeat until done: ") + if (b.nagMinutes == 0) t("خاموش", "off") else leadLabel(b.nagMinutes))
        if (a.category != b.category) add(t("دسته: ", "Category: ") + b.category.catLabel())
        if (a.note != b.note) add(t("توضیحات: ", "Notes: ") + b.note.ifBlank { "-" })
    }

    /** Applies confirmed actions. Runs on a background thread. [voice]: the request was spoken (for the missions). */
    fun apply(context: Context, actions: List<AssistantAction>, voice: Boolean = false): List<Txn> {
        val now = System.currentTimeMillis()
        val savedMoney = mutableListOf<Txn>()
        actions.forEach { a ->
            when (a) {
                is AssistantAction.Create -> Repo.save(context, a.draft).also { if (voice && a.draft.id == 0L) Game.markVoice(context, it.id) }
                is AssistantAction.Update -> Repo.save(context, a.after)
                is AssistantAction.Delete -> Repo.delete(context, a.target)
                is AssistantAction.Complete -> Repo.complete(context, a.target.id)
                is AssistantAction.Miss -> Repo.miss(context, a.target.id)
                is AssistantAction.NoteCreate -> Repo.saveNote(context, a.note)
                is AssistantAction.NoteUpdate -> Repo.saveNote(context, a.after)
                is AssistantAction.NoteDelete -> Repo.deleteNote(context, a.note.id)
                is AssistantAction.ExpenseCreate -> savedMoney += Finance.save(context, a.txn)
                is AssistantAction.Postpone -> {
                    val r = Repo.get(context, a.target.id) ?: return@forEach
                    if (r.pendingAt > 0) Repo.snooze(context, r.id, a.minutes)
                    else if (r.nextAt > 0) {
                        val shifted = maxOf(r.nextAt, now) + a.minutes * 60_000L
                        Repo.save(context, if (r.repeating) r.copy(nextAt = shifted) else r.copy(firstAt = shifted, nextAt = shifted))
                    }
                }
            }
        }
        return savedMoney
    }

    fun summary(actions: List<AssistantAction>): String {
        val created = actions.count { it is AssistantAction.Create }
        val money = actions.count { it is AssistantAction.ExpenseCreate }
        val other = actions.size - created
        return when {
            actions.isEmpty() -> ""
            money == actions.size -> if (money == 1) t("ثبت شد ✓", "Saved ✓") else t("${n(money)} مورد ثبت شد ✓", "$money entries saved ✓")
            other == 0 && created == 1 -> t("یادآوری ثبت شد ✓", "Reminder saved ✓")
            other == 0 -> t("${n(created)} یادآوری ثبت شد ✓", "$created reminders saved ✓")
            else -> t("${n(actions.size)} تغییر انجام شد ✓", "${actions.size} changes applied ✓")
        }
    }
}
