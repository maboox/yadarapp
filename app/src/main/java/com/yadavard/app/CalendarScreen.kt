package com.yadavard.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun CalendarScreen(items: List<Reminder>, now: Long, padding: PaddingValues, selected: LocalDate,
                   onSelect: (LocalDate) -> Unit, actions: ReminderActions) {
    val zone = ZoneId.systemDefault()
    var month by remember { mutableStateOf(selected) }
    LaunchedEffect(selected) { month = selected }
    val cal = AppDisplay.calendar

    // Dots per day for the visible month (and a little around it). Daily/hourly routines add no dots;
    // days with an important reminder get a red ring.
    val marks = remember(items, month, cal) {
        val start = Dates.monthStart(month, cal).minusDays(7)
        val end = start.plusDays(50)
        val s = Dates.startOfDay(start, zone)
        val e = Dates.startOfDay(end, zone)
        val map = HashMap<LocalDate, MutableList<Color>>()
        val important = HashSet<LocalDate>()
        items.filter { !it.isDaily }.forEach { r ->
            Recurrence.occurrencesIn(r, s, e, 400).forEach { at ->
                val day = Dates.localDate(at, zone)
                map.getOrPut(day) { mutableListOf() }
                    .let { list -> if (list.size < 3) list.add(if (r.done) Color.Gray else r.category.catColor()) }
                if (r.important && !r.done) important += day
            }
        }
        map.mapValues { it.value.toList() } to important.toSet()
    }
    // official days off (Iranian national and religious ones) in red, like Fridays
    val holidays = remember(month, cal) {
        val first = Dates.monthStart(month, cal).minusDays(7)
        Occasions.holidays((0 until 50).map { first.plusDays(it.toLong()) })
    }
    val dayEntries = remember(items, selected, now) {
        val s = Dates.startOfDay(selected, zone)
        val e = Dates.startOfDay(selected.plusDays(1), zone)
        items.flatMap { r -> Recurrence.occurrencesIn(r, s, e, 48).map { at -> Entry(r, at, !r.done && r.pendingAt == at && r.needsAttention(now)) } }
            .sortedWith(compareBy<Entry> { it.reminder.done }.thenBy { it.at })
    }

    LazyColumn(Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp,
            bottom = padding.calculateBottomPadding() + 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "title") {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(t("تقویم", "Calendar"), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                if (selected != LocalDate.now(zone)) TextButton(onClick = { onSelect(LocalDate.now(zone)) }) { Text(t("امروز", "Today")) }
            }
        }
        item(key = "grid") {
            Surface(shape = MaterialTheme.shapes.large, color = glassFill(MaterialTheme.colorScheme.surfaceContainerLow), shadowElevation = cardShadow(1.dp), border = if (glassOn) null else glassRim(), modifier = Modifier.glassCard(MaterialTheme.shapes.large)) {
                Box(Modifier.padding(10.dp)) {
                    MonthGrid(month, selected, onSelect, { month = it }, marks.first, importantDays = marks.second, holidays = holidays)
                }
            }
        }
        item(key = "dayInfo") { DayInfoCard(selected) }
        item(key = "dayTitle") {
            SectionHeader(Dates.friendlyDay(selected, LocalDate.now(zone), cal, AppDisplay.language).let {
                if (selected == LocalDate.now(zone) || selected == LocalDate.now(zone).plusDays(1))
                    it + " • " + Dates.formatDate(selected, cal, AppDisplay.language, withYear = false) else it
            }, dayEntries.size)
        }
        if (dayEntries.isEmpty()) item(key = "empty") {
            EmptyState(Icons.Rounded.EventAvailable, t("برای این روز چیزی نیست", "Nothing on this day"),
                t("با دکمهٔ «یادآوری جدید» برای این روز یادآوری بساز.", "Use “New reminder” to add one for this day."))
        }
        items(dayEntries, key = { "${it.reminder.id}_${it.at}" }) { e ->
            ReminderCard(e, now, actions, Modifier.animateItem(), showDate = false)
        }
    }
}

/**
 * What the selected day is, apart from the reminders: its date in the three calendars and the occasions that fall on
 * it (religious, national, international). Official days off are marked; the Hijri ones can differ by a day.
 */
@Composable
private fun DayInfoCard(day: LocalDate) {
    val lang = AppDisplay.language
    val events = remember(day) { Occasions.on(day) }
    val friday = day.dayOfWeek == java.time.DayOfWeek.FRIDAY
    val off = friday || events.any { it.holiday }
    val scheme = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = glassFill(scheme.surfaceContainerLow), shadowElevation = cardShadow(1.dp), border = if (glassOn) null else glassRim(), modifier = Modifier.glassCard(MaterialTheme.shapes.large).then(Modifier.fillMaxWidth())) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(Dates.weekdayName(day.dayOfWeek, lang), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
                    color = if (off) scheme.error else scheme.onSurface)
                if (off) Text(t("تعطیل", "Day off"), style = MaterialTheme.typography.labelMedium, color = scheme.error)
            }
            CalendarSystem.entries.forEach { c ->
                Row {
                    Text(Dates.calendarName(c, lang), Modifier.width(64.dp), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                    Text(Dates.formatDate(day, c, lang), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (events.isNotEmpty()) HorizontalDivider()
            events.forEach { e ->
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(when (e.calendar) { CalendarSystem.HIJRI -> "🌙"; CalendarSystem.PERSIAN -> "🇮🇷"; else -> "🌍" }, Modifier.width(28.dp))
                    Text(e.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = if (e.holiday) scheme.error else scheme.onSurface)
                }
            }
            if (events.any { it.calendar == CalendarSystem.HIJRI }) Text(
                t("تاریخ‌های قمری محاسبه می‌شوند و ممکن است با رؤیت هلال یک روز فرق کنند (در تنظیمات می‌توانی یک روز جلو یا عقب ببری).",
                    "Hijri dates are calculated and can differ by a day from moon sighting (shift them in Settings)."),
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
    }
}
