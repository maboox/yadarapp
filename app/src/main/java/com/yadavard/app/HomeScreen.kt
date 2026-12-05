@file:OptIn(ExperimentalMaterial3Api::class)

package com.yadavard.app

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import androidx.compose.foundation.interaction.MutableInteractionSource
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun HomeScreen(items: List<Reminder>, now: Long, padding: PaddingValues, actions: ReminderActions,
               quickText: String, onQuickText: (String) -> Unit, permissionTick: Int, onFixPermissions: () -> Unit, onProfile: () -> Unit = {},
               onGroups: () -> Unit = {}, onFinance: () -> Unit = {}, onRelations: () -> Unit = {}, onMeds: () -> Unit = {}, onScreenTime: () -> Unit = {}) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var showDone by rememberSaveable { mutableStateOf(false) }
    var showFar by rememberSaveable { mutableStateOf(false) }
    var showMissed by rememberSaveable { mutableStateOf(false) }
    var todayOnly by remember { mutableStateOf(Prefs.todayOnly(context)) }
    var archiveOpen by remember { mutableStateOf(false) }

    val visible = remember(items, query, filter) {
        items.filter { r ->
            (filter == null || r.category == filter) &&
                (query.isBlank() || r.title.contains(query.trim(), true) || r.note.contains(query.trim(), true))
        }
    }
    val sections = remember(visible, now) { buildSections(visible, now, zone) }
    @Suppress("UNUSED_VARIABLE") val tick = permissionTick
    val notificationsOk = Notifier.allowed(context)
    val exactOk = Scheduler.canExact(context)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onFixPermissions() }

    LazyColumn(Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp,
            bottom = padding.calculateBottomPadding() + 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (glassOn) {
            item(key = "glass_header") {
                GlassHomeHeader(now, searching) { searching = !searching; if (!searching) query = "" }
            }
            item(key = "glass_today") { TodayWidget(items, sections, now) }
        } else item(key = "header") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Column(Modifier.weight(1f)) {
                    val hour = Instant.ofEpochMilli(now).atZone(zone).hour
                    val name = Prefs.userName(context)
                    val comma = if (name.isBlank()) "" else t("، $name", ", $name")
                    Text(when (hour) {
                        in 5..11 -> t("صبح بخیر$comma ☀️", "Good morning$comma ☀️")
                        in 12..16 -> t("ظهر بخیر$comma 🌤", "Good afternoon$comma 🌤")
                        in 17..20 -> t("عصر بخیر$comma 🌇", "Good evening$comma 🌇")
                        else -> t("شب بخیر$comma 🌙", "Good night$comma 🌙")
                    }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(Dates.formatDate(today, AppDisplay.calendar, AppDisplay.language, withWeekday = true),
                        style = MaterialTheme.typography.headlineSmall)
                    Text(Dates.otherCalendars(today, AppDisplay.calendar, AppDisplay.language), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FilledTonalIconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                    Icon(if (searching) Icons.Rounded.Close else Icons.Rounded.Search, t("جست‌وجو", "Search"))
                }
            }
        }
        // the rest of today in the same list: medicine doses and people to get in touch with
        item(key = "extras") { TodayExtras(now, onMeds, onRelations) }
        if (searching) item(key = "search") {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text(t("جست‌وجو در یادآوری‌ها", "Search reminders")) },
                leadingIcon = { Icon(Icons.Rounded.Search, null) }, shape = RoundedCornerShape(18.dp))
        }
        item(key = "update") { UpdateCard() }
        if (!notificationsOk || !exactOk) item(key = "warning") {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (!notificationsOk && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else onFixPermissions()
                }) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.NotificationsOff, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (!notificationsOk) t("اعلان‌ها خاموش است", "Notifications are off") else t("آلارم دقیق غیرفعال است", "Exact alarms are off"),
                            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                        Text(t("برای اینکه یادآوری‌ها سر وقت برسند، لمس کن و فعالش کن.", "Tap to fix so reminders arrive on time."),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
        }
        if (!glassOn) item(key = "stats") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                StatCard(t("امروز", "Today"), sections.todayCount, Icons.Rounded.Today, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                StatCard(t("نیاز به توجه", "Attention"), sections.attention.size, Icons.Rounded.ErrorOutline, MaterialTheme.colorScheme.error, Modifier.weight(1f))
                StatCard(t("۷ روز آینده", "Next 7 days"), sections.weekCount, Icons.Rounded.DateRange, MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
            }
        }
        val used = items.map { it.category }.toSet()
        if (items.isNotEmpty() && glassOn) item(key = "filters") {
            // glass pills; the row is padded so the glass shadows are not cut
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 6.dp, horizontal = 2.dp)) {
                item { GlassPill(todayOnly, t("فقط امروز", "Today only"), { todayOnly = !todayOnly; Prefs.setTodayOnly(context, todayOnly) }, Icons.Rounded.Today) }
                if (used.size > 1 || filter != null) item { GlassPill(filter == null, t("همه", "All"), { filter = null }) }
                if (used.size > 1 || filter != null) items(Categories.all.map { it.key }.filter { it in used || it == filter }) { c ->
                    GlassPill(filter == c, c.catLabel(), { filter = if (filter == c) null else c }, c.catIcon(), c.catColor())
                }
            }
        } else if (items.isNotEmpty()) item(key = "filters") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // "Today only" keeps the list short: what needs attention and what is due today.
                item {
                    FilterChip(todayOnly, { todayOnly = !todayOnly; Prefs.setTodayOnly(context, todayOnly) }, { Text(t("فقط امروز", "Today only")) },
                        leadingIcon = { Icon(Icons.Rounded.Today, null, Modifier.size(16.dp)) })
                }
                if (used.size > 1 || filter != null) item { FilterChip(filter == null, { filter = null }, { Text(t("همه", "All")) }) }
                if (used.size > 1 || filter != null) items(Categories.all.map { it.key }.filter { it in used || it == filter }) { c ->
                    FilterChip(filter == c, { filter = if (filter == c) null else c }, { Text(c.catLabel()) },
                        leadingIcon = { Icon(c.catIcon(), null, Modifier.size(16.dp), tint = c.catColor()) })
                }
            }
        }
        if (items.isEmpty()) item(key = "empty") {
            EmptyState(Icons.Rounded.NotificationsActive, t("هنوز یادآوری‌ای نداری", "No reminders yet"),
                t("بالا بنویس «فردا ساعت ۹ تماس با مامان» یا دکمهٔ «یادآوری جدید» را بزن.",
                    "Type “call mom tomorrow at 9” above or tap “New reminder”."), mascot = YadimoMood.WAVE)
        } else if (sections.isEmpty) item(key = "nothing") {
            EmptyState(Icons.Rounded.SearchOff, t("موردی پیدا نشد", "Nothing found"), t("فیلتر یا جست‌وجو را تغییر بده.", "Try another filter or search."), mascot = YadimoMood.THINK)
        }
        fun section(key: String, title: String, entries: List<Entry>, color: Color? = null, showDate: Boolean = true) {
            if (entries.isEmpty()) return
            item(key = "h_$key") { SectionHeader(title, entries.size, color ?: MaterialTheme.colorScheme.onSurface) }
            items(entries, key = { "${key}_${it.reminder.id}_${it.at}" }) { e ->
                ReminderCard(e, now, actions, Modifier.animateItem(), showDate = showDate)
            }
        }
        section("attention", t("نیاز به توجه", "Needs attention"), sections.attention, Color(0xFFE5484D))
        section("today", t("امروز", "Today"), sections.today, showDate = false)
        if (todayOnly) {
            val rest = sections.tomorrow.size + sections.week.size + sections.later.size + sections.far.size
            if (sections.today.isEmpty() && sections.attention.isEmpty()) item(key = "today_empty") {
                EmptyState(Icons.Rounded.EventAvailable, t("امروز کاری نداری", "Nothing for today"),
                    t("${n(rest)} یادآوری برای روزهای بعد هست؛ «فقط امروز» را خاموش کن تا ببینی.", "$rest upcoming; turn off “Today only” to see them."))
            }
        }
        if (!todayOnly) section("tomorrow", t("فردا", "Tomorrow"), sections.tomorrow, showDate = false)
        if (!todayOnly) section("week", t("این هفته", "This week"), sections.week)
        if (!todayOnly) section("later", t("تا ۲ ماه آینده", "Next 2 months"), sections.later)
        if (!todayOnly && sections.far.isNotEmpty()) {
            // Far-away reminders (e.g. yearly birthdays) stay folded unless searching or filtering.
            val open = showFar || query.isNotBlank() || filter != null
            item(key = "h_far") {
                SectionHeader(t("دورتر", "Further ahead"), sections.far.size, MaterialTheme.colorScheme.onSurfaceVariant) {
                    TextButton(onClick = { showFar = !showFar }) { Text(if (open) t("پنهان", "Hide") else t("نمایش", "Show")) }
                }
            }
            if (open) items(sections.far, key = { "far_${it.reminder.id}_${it.at}" }) { e ->
                ReminderCard(e, now, actions, Modifier.animateItem())
            }
        }
        val dayStart = Dates.startOfDay(today, zone)
        val doneShown = if (todayOnly) sections.done.filter { it.reminder.completedAt >= dayStart } else sections.done
        val missedShown = if (todayOnly) sections.missed.filter { it.reminder.completedAt >= dayStart } else sections.missed
        if (doneShown.isNotEmpty()) {
            item(key = "h_done") {
                SectionHeader(t("انجام‌شده", "Completed"), doneShown.size, MaterialTheme.colorScheme.onSurfaceVariant) {
                    TextButton(onClick = { showDone = !showDone }) { Text(if (showDone) t("پنهان", "Hide") else t("نمایش", "Show")) }
                }
            }
            if (showDone) items(doneShown, key = { "done_${it.reminder.id}" }) { e -> ReminderCard(e, now, actions, Modifier.animateItem()) }
        }
        if (missedShown.isNotEmpty()) {
            item(key = "h_missed") {
                SectionHeader(t("انجام‌نشده", "Not done"), missedShown.size, MaterialTheme.colorScheme.error.copy(alpha = 0.8f)) {
                    TextButton(onClick = { showMissed = !showMissed }) { Text(if (showMissed) t("پنهان", "Hide") else t("نمایش", "Show")) }
                }
            }
            if (showMissed) items(missedShown, key = { "missed_${it.reminder.id}" }) { e -> ReminderCard(e, now, actions, Modifier.animateItem()) }
        }
        // Finished items older than a week are archived out of the way.
        if (!todayOnly && sections.archived.isNotEmpty()) item(key = "archive") {
            TextButton(onClick = { archiveOpen = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Inventory2, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(t("بایگانی (${n(sections.archived.size)})", "Archive (${sections.archived.size})"))
            }
        }
    }
    if (archiveOpen) ArchiveDialog(sections.archived, now, actions) { archiveOpen = false }
}

/** Finished reminders older than a week, kept out of the main list. */
@Composable
private fun ArchiveDialog(entries: List<Entry>, now: Long, actions: ReminderActions, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val shown = entries.filter { query.isBlank() || it.reminder.title.contains(query.trim(), true) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        ScreenSurface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, t("بستن", "Close")) }
                    Text(t("بایگانی", "Archive"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, null) }, placeholder = { Text(t("جست‌وجو", "Search")) },
                    shape = RoundedCornerShape(16.dp))
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(shown, key = { "arch_${it.reminder.id}" }) { e -> ReminderCard(e, now, actions) }
                }
            }
        }
    }
}

private class Sections(
    val attention: List<Entry>, val today: List<Entry>, val tomorrow: List<Entry>,
    val week: List<Entry>, val later: List<Entry>, val far: List<Entry>, val done: List<Entry>, val missed: List<Entry>,
    val archived: List<Entry>,
    val todayCount: Int, val weekCount: Int,
) {
    val isEmpty get() = attention.isEmpty() && today.isEmpty() && tomorrow.isEmpty() && week.isEmpty() && later.isEmpty() &&
        far.isEmpty() && done.isEmpty() && missed.isEmpty() && archived.isEmpty()
}

private fun buildSections(items: List<Reminder>, now: Long, zone: ZoneId): Sections {
    val today = LocalDate.now(zone)
    val tomorrowStart = Dates.startOfDay(today.plusDays(1), zone)
    val dayAfterStart = Dates.startOfDay(today.plusDays(2), zone)
    val weekEnd = Dates.startOfDay(today.plusDays(7), zone)
    val active = items.filter { !it.done }
    val attention = active.filter { it.needsAttention(now) }
        .map { Entry(it, it.displayAt(now), true) }
        .sortedWith(compareByDescending<Entry> { it.reminder.important }.thenBy { it.at })
    val upcoming = active.filter { it.nextAt > 0 && it.nextAt != it.pendingAt && !(it.needsAttention(now) && !it.repeating) }
        .map { Entry(it, it.nextAt, false) }
        .sortedWith(compareBy<Entry> { it.at }.thenByDescending { it.reminder.important })
    // Repeating reminders that also need attention show their pending entry above and the next one here.
    val todayList = upcoming.filter { it.at < tomorrowStart }
    val tomorrow = upcoming.filter { it.at in tomorrowStart until dayAfterStart }
    val week = upcoming.filter { it.at in dayAfterStart until weekEnd }
    val horizon = Dates.startOfDay(today.plusMonths(2), zone)
    val later = upcoming.filter { it.at in weekEnd until horizon }
    val far = upcoming.filter { it.at >= horizon }
    // Hourly reminders occur many times a day; count every occurrence today for the summary.
    val dayStart = Dates.startOfDay(today, zone)
    // Each reminder counts once, however many times it repeats in the period.
    val todayCount = active.count { it.needsAttention(now) || Recurrence.occurrencesIn(it, dayStart, tomorrowStart, 1).isNotEmpty() }
    val weekCount = active.count { Recurrence.occurrencesIn(it, now, weekEnd, 1).isNotEmpty() }
    val recent = now - 7L * 24 * 3600_000
    val finished = items.filter { it.done }.sortedByDescending { it.completedAt }
    val done = finished.filter { !it.missed && it.completedAt >= recent }.map { Entry(it, it.nextAt, false) }
    val missed = finished.filter { it.missed && it.completedAt >= recent }.map { Entry(it, it.nextAt, false) }
    val archived = finished.filter { it.completedAt < recent }.map { Entry(it, it.nextAt, false) }
    return Sections(attention, todayList, tomorrow, week, later, far, done, missed, archived, todayCount, weekCount)
}

@Composable
private fun StatCard(label: String, value: Int, icon: ImageVector, color: Color, modifier: Modifier) {
    Surface(shape = MaterialTheme.shapes.large, color = glassFill(if (glassOn) MaterialTheme.colorScheme.surfaceContainerLow else color.copy(alpha = 0.10f)), border = if (glassOn) null else glassRim(), modifier = Modifier.glassCard(MaterialTheme.shapes.large).then(modifier)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
            Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
            Spacer(Modifier.height(6.dp))
            Text(n(value), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = color)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The glass look's top: the date small, a large title, and a round glass search button. */
@Composable
private fun GlassHomeHeader(now: Long, searching: Boolean, onSearch: () -> Unit) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val hour = Instant.ofEpochMilli(now).atZone(zone).hour
    val name = Prefs.userName(context)
    Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text(Dates.formatDate(today, AppDisplay.calendar, AppDisplay.language, withWeekday = true).uppercase(),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
            Text(when (hour) {
                in 5..11 -> t("صبح بخیر", "Good morning"); in 12..16 -> t("ظهر بخیر", "Good afternoon")
                in 17..20 -> t("عصر بخیر", "Good evening"); else -> t("شب بخیر", "Good night")
            } + if (name.isBlank()) "" else t("، $name", ", $name"),
                fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 2)
        }
        GlassOrb(if (searching) Icons.Rounded.Close else Icons.Rounded.Search, t("جست‌وجو", "Search"), onSearch, LocalGlassWallpaper.current, size = 46.dp)
    }
}

/** The glass look's "today" widget: how much of today is done (a ring), what is next, and what needs you. */
@Composable
private fun TodayWidget(items: List<Reminder>, sections: Sections, now: Long) {
    val zone = ZoneId.systemDefault()
    val dayStart = Dates.startOfDay(LocalDate.now(zone), zone)
    val doneToday = items.count { it.done && !it.missed && it.completedAt >= dayStart }
    val left = sections.today.size + sections.attention.size
    val total = doneToday + left
    val progress = if (total == 0) 1f else doneToday.toFloat() / total
    val next = (sections.attention + sections.today + sections.tomorrow + sections.week).firstOrNull { !it.attention }
    val scheme = MaterialTheme.colorScheme
    val anim by animateFloatAsState(progress, label = "today")
    Box(Modifier.fillMaxWidth().glassCard(RoundedCornerShape(32.dp)).padding(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(82.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val w = 9.dp.toPx()
                        drawArc(scheme.onSurface.copy(alpha = .1f), 0f, 360f, false, style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round),
                            topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2), size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w))
                        drawArc(androidx.compose.ui.graphics.Brush.sweepGradient(listOf(Color(0xFF5AC8FA), scheme.primary, Color(0xFF34C759), Color(0xFF5AC8FA))),
                            -90f, 360f * anim, false, style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round),
                            topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2), size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(n(doneToday), fontSize = 24.sp, fontWeight = FontWeight.Black, color = scheme.onSurface, lineHeight = 26.sp)
                        Text(t("از ${n(total)}", "of $total"), fontSize = 11.sp, color = scheme.onSurfaceVariant, lineHeight = 12.sp)
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(when {
                        total == 0 -> t("امروز آزادی ✨", "A free day ✨")
                        left == 0 -> t("همهٔ کارهای امروز انجام شد 🎉", "All done for today 🎉")
                        else -> t("${n(left)} کار امروز مانده", "$left left today")
                    }, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                    Text(Dates.otherCalendars(LocalDate.now(zone), AppDisplay.calendar, AppDisplay.language),
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
            if (next != null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(scheme.onSurface.copy(alpha = .05f)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(next.reminder.category.catColor().copy(alpha = .18f)), contentAlignment = Alignment.Center) {
                    Icon(next.reminder.category.catIcon(), null, Modifier.size(18.dp), tint = next.reminder.category.catColor())
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(t("بعدی", "Up next"), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                    Text(next.reminder.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = scheme.onSurface)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(Dates.formatTime(next.at, next.reminder.zoneId, AppDisplay.language), fontWeight = FontWeight.Bold, color = scheme.primary)
                    Text(Dates.relative(next.at, now, AppDisplay.language), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                }
            }
            if (sections.attention.isNotEmpty() || sections.weekCount > 0) Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                if (sections.attention.isNotEmpty()) MiniStat("⚠️", n(sections.attention.size), t("نیاز به توجه", "need you"), scheme.error)
                MiniStat("📅", n(sections.weekCount), t("در ۷ روز آینده", "next 7 days"), scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun MiniStat(emoji: String, value: String, label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(emoji, fontSize = 13.sp); Spacer(Modifier.width(4.dp))
        Text(value, fontWeight = FontWeight.Bold, color = color, fontSize = 14.sp); Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
