@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.yadavard.app

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private fun formEmoji(form: String) = when (form) {
    "SYRUP" -> "🧴"; "INJECTION" -> "💉"; "DROPS" -> "💧"; "INHALER" -> "🌬️"; "CREAM" -> "🧴"; "OTHER" -> "➕"; else -> "💊"
}

private fun formLabel(form: String) = when (form) {
    "PILL" -> t("قرص", "Tablet"); "CAPSULE" -> t("کپسول", "Capsule"); "SYRUP" -> t("شربت", "Syrup"); "INJECTION" -> t("آمپول", "Injection")
    "DROPS" -> t("قطره", "Drops"); "INHALER" -> t("اسپری", "Inhaler"); "CREAM" -> t("کرم و پماد", "Cream"); else -> t("دیگر", "Other")
}

private fun foodLabelOf(food: String) = when (food) {
    "BEFORE" -> t("قبل از غذا", "Before a meal"); "AFTER" -> t("بعد از غذا", "After a meal"); "WITH" -> t("همراه غذا", "With a meal")
    "EMPTY" -> t("ناشتا", "Empty stomach"); else -> t("فرقی نمی‌کند", "Any time")
}

private fun timeText(minute: Int) = Dates.formatTime(minute / 60, minute % 60, AppDisplay.language)

private fun amount(v: Double): String = (if (v == Math.floor(v)) v.toInt().toString() else "%.1f".format(java.util.Locale.ROOT, v).trimEnd('0').trimEnd('.')).let { n(it) }

/** A number as plain Latin text for an edit field: 2 or 2.5. */
private fun plain(v: Double): String = if (v == Math.floor(v)) v.toInt().toString() else "%.2f".format(java.util.Locale.ROOT, v).trimEnd('0').trimEnd('.')

private fun parseNum(text: String): Double? = text.map { c ->
    when (c) { in '۰'..'۹' -> '0' + (c - '۰'); in '٠'..'٩' -> '0' + (c - '٠'); '٫', '،', ',' -> '.'; else -> c }
}.joinToString("").toDoubleOrNull()

/** A short description of when a medicine is taken: "3 times a day • after a meal". */
private fun scheduleText(m: Med): String {
    val times = m.times.size
    val rate = when {
        m.asNeeded -> t("در صورت نیاز", "as needed")
        m.schedule == "WEEKDAYS" -> t("روزهای ${MedLogic.weekdayList(m.weekdays).joinToString("، ") { Dates.weekdayName(it, AppDisplay.language) }}",
            MedLogic.weekdayList(m.weekdays).joinToString(", ") { Dates.weekdayName(it, AppDisplay.language) })
        m.everyN == 1 -> t("هر روز", "every day")
        m.everyN == 2 -> t("یک روز در میان", "every other day")
        else -> t("هر ${n(m.everyN)} روز", "every ${m.everyN} days")
    }
    return (if (!m.asNeeded) t("${n(times)} بار • ", "$times× • ") else "") + rate + if (m.food != "ANY") " • " + foodLabelOf(m.food) else ""
}

/** Medicine and health: today's doses, all medicines with their stock, and how regularly you took them. */
@Composable
fun MedsScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onClose)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tick = Meds.tick
    val minute = remember { mutableLongStateOf(System.currentTimeMillis() / 60_000L) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); minute.longValue = System.currentTimeMillis() / 60_000L } }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Meds.sweep(context); Meds.schedule(context) } }
    val meds by produceState(emptyList<Med>(), tick) { value = withContext(Dispatchers.IO) { Meds.meds(context) } }
    val slots by produceState(emptyList<MedLogic.Slot>(), tick, minute.longValue) { value = withContext(Dispatchers.IO) { Meds.slotsToday(context) } }
    val snackbar = remember { SnackbarHostState() }
    var editing by remember { mutableStateOf<Med?>(null) }
    var actionsFor by remember { mutableStateOf<MedLogic.Slot?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var showVoice by remember { mutableStateOf(false) }

    fun undoable(message: String, log: MedLog) {
        scope.launch {
            val r = snackbar.showSnackbar(message, actionLabel = t("برگرداندن", "Undo"), duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) Meds.undo(context, log)
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Scaffold(containerColor = MaterialTheme.colorScheme.background, snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(title = { Text(t("دارو و سلامت", "Medicine")) },
                    navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, t("بستن", "Close")) } },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background))
            },
            floatingActionButton = {
                ExtendedFloatingActionButton(onClick = { showAdd = true }, icon = { Icon(Icons.Rounded.Add, null) }, text = { Text(t("داروی تازه", "New medicine")) },
                    containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
            }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    listOf(t("امروز", "Today"), t("داروها", "Medicines"), t("آمار", "Stats")).forEachIndexed { i, label ->
                        SegmentedButton(tab == i, { tab = i }, SegmentedButtonDefaults.itemShape(i, 3)) { Text(label) }
                    }
                }
                when (tab) {
                    0 -> MedsToday(meds, slots, onOpen = { actionsFor = it }, onEdit = { editing = it }, onAdd = { showAdd = true },
                        onTake = { s -> undoable(t("خوردی: ${s.dose.med.name}", "Taken: ${s.dose.med.name}"), Meds.take(context, s.dose.med, s.dose.at, s.dose.dose)) },
                        onSkip = { s -> undoable(t("رد شد: ${s.dose.med.name}", "Skipped: ${s.dose.med.name}"), Meds.skip(context, s.dose.med, s.dose.at, s.dose.dose)) },
                        onSnooze = { s -> Meds.snooze(context, s.dose.med, s.dose.at) },
                        onExtra = { m -> undoable(t("ثبت شد: ${m.name}", "Saved: ${m.name}"), Meds.takeExtra(context, m, m.times.firstOrNull()?.dose ?: 1.0)) },
                        onRefill = { m -> Meds.refill(context, m, m.packSize) })
                    1 -> MedsList(meds, onEdit = { editing = it }, onRefill = { m -> Meds.refill(context, m, m.packSize) })
                    else -> MedsStats(meds)
                }
            }
        }
    }
    actionsFor?.let { s ->
        SlotDialog(s, onDismiss = { actionsFor = null },
            onTake = { actionsFor = null; undoable(t("خوردی: ${s.dose.med.name}", "Taken: ${s.dose.med.name}"), Meds.take(context, s.dose.med, s.dose.at, s.dose.dose)) },
            onSkip = { actionsFor = null; undoable(t("رد شد: ${s.dose.med.name}", "Skipped: ${s.dose.med.name}"), Meds.skip(context, s.dose.med, s.dose.at, s.dose.dose)) },
            onSnooze = { actionsFor = null; Meds.snooze(context, s.dose.med, s.dose.at) },
            onUndo = { actionsFor = null; s.log?.let { Meds.undo(context, it) } },
            onEdit = { actionsFor = null; editing = s.dose.med })
    }
    editing?.let { m -> MedEditDialog(m, onDismiss = { editing = null }, onSave = { saved -> editing = null; Meds.save(context, saved) },
        onDelete = { editing = null; Meds.delete(context, m) }) }
    if (showAdd) AlertDialog(onDismissRequest = { showAdd = false }, title = { Text(t("داروی تازه", "New medicine")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { showAdd = false; showVoice = true }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Mic, null); Spacer(Modifier.width(8.dp)); Text(t("با صدا یا نوشتن، چند دارو یک‌جا", "By voice or text, many at once"))
                }
                FilledTonalButton(onClick = { showAdd = false; editing = Med(name = "", startDay = LocalDate.now().toEpochDay(), lowDays = Meds.defaultLowDays(context)) }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Edit, null); Spacer(Modifier.width(8.dp)); Text(t("دستی، با همهٔ جزئیات", "By hand, with every detail"))
                }
            }
        }, confirmButton = {}, dismissButton = { TextButton(onClick = { showAdd = false }) { Text(t("بستن", "Close")) } })
    if (showVoice) MedsVoiceDialog(onDismiss = { showVoice = false })
}

// ---------------- today ----------------

@Composable
private fun MedsToday(meds: List<Med>, slots: List<MedLogic.Slot>, onOpen: (MedLogic.Slot) -> Unit, onEdit: (Med) -> Unit, onAdd: () -> Unit,
                      onTake: (MedLogic.Slot) -> Unit, onSkip: (MedLogic.Slot) -> Unit, onSnooze: (MedLogic.Slot) -> Unit,
                      onExtra: (Med) -> Unit, onRefill: (Med) -> Unit) {
    val low = meds.filter { MedLogic.isLow(it) }
    val due = slots.filter { it.state == MedLogic.State.DUE }
    val upcoming = slots.filter { it.state == MedLogic.State.UPCOMING }
    val past = slots.filter { it.state != MedLogic.State.DUE && it.state != MedLogic.State.UPCOMING }
    val asNeeded = meds.filter { it.active && it.asNeeded }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (meds.isEmpty()) item { EmptyState(Icons.Rounded.Medication, t("هنوز دارویی نگذاشته‌ای", "No medicines yet"),
            t("با دکمهٔ «داروی تازه» دارو را با وقت‌ها، مقدار و موجودی تعریف کن؛ بعد سر وقت خبرت می‌کنم.", "Add a medicine with its times, dose and stock; I will tell you when it is time.")) }
        low.forEach { m ->
            item(key = "low" + m.id) {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(t("⚠️ ${m.name} رو به اتمام است", "⚠️ ${m.name} is running low"), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
                            Text((MedLogic.daysLeft(m) ?: 0).let { d -> if (d <= 0) t("تمام شده", "Out of stock") else t("برای ${n(d)} روز دیگر", "$d days left") } + " • " + amount(m.stock) + " " + m.unitText,
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                        if (m.packSize > 0) TextButton(onClick = { onRefill(m) }) { Text(t("تمدید کردم +${amount(m.packSize)}", "Refilled +${amount(m.packSize)}")) }
                        else TextButton(onClick = { onEdit(m) }) { Text(t("ویرایش", "Edit")) }
                    }
                }
            }
        }
        if (due.isNotEmpty()) {
            item { SectionHeader(t("الان وقتش است", "Due now"), due.size, MaterialTheme.colorScheme.primary) }
            items(due, key = { "d${it.dose.med.id}_${it.dose.at}" }) { s -> SlotRow(s, onOpen, actions = true, onTake, onSkip, onSnooze) }
        }
        if (upcoming.isNotEmpty()) {
            item { SectionHeader(t("بعداً امروز", "Later today"), upcoming.size, MaterialTheme.colorScheme.onSurfaceVariant) }
            items(upcoming, key = { "u${it.dose.med.id}_${it.dose.at}" }) { s -> SlotRow(s, onOpen, actions = false, onTake, onSkip, onSnooze) }
        }
        if (past.isNotEmpty()) {
            item { SectionHeader(t("ثبت‌شده", "Done"), past.size, MaterialTheme.colorScheme.onSurfaceVariant) }
            items(past, key = { "p${it.dose.med.id}_${it.dose.at}" }) { s -> SlotRow(s, onOpen, actions = false, onTake, onSkip, onSnooze) }
        }
        if (asNeeded.isNotEmpty()) {
            item { SectionHeader(t("در صورت نیاز", "As needed"), asNeeded.size, MaterialTheme.colorScheme.onSurfaceVariant) }
            items(asNeeded, key = { "n" + it.id }) { m ->
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth().clickable { onEdit(m) }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(formEmoji(m.form), style = MaterialTheme.typography.titleLarge); Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(m.name + if (m.strength.isNotBlank()) " ${m.strength}" else "", fontWeight = FontWeight.Bold)
                            Text(t("موجودی: ", "Stock: ") + amount(m.stock) + " " + m.unitText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        FilledTonalButton(onClick = { onExtra(m) }) { Text(t("خوردم", "Taken")) }
                    }
                }
            }
        }
        if (meds.isNotEmpty() && slots.isEmpty() && asNeeded.isEmpty()) item { EmptyState(Icons.Rounded.CheckCircle, t("امروز دوزی نیست", "No doses today"), t("داروهایت امروز برنامه ندارند.", "Your medicines have no doses today.")) }
    }
}

@Composable
private fun slotColor(state: MedLogic.State): Color = when (state) {
    MedLogic.State.TAKEN -> MaterialTheme.colorScheme.secondary
    MedLogic.State.LATE -> LateColor
    MedLogic.State.SKIPPED, MedLogic.State.MISSED -> MaterialTheme.colorScheme.error
    MedLogic.State.DUE -> MaterialTheme.colorScheme.primary
    MedLogic.State.UPCOMING -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun SlotRow(s: MedLogic.Slot, onOpen: (MedLogic.Slot) -> Unit, actions: Boolean, onTake: (MedLogic.Slot) -> Unit, onSkip: (MedLogic.Slot) -> Unit, onSnooze: (MedLogic.Slot) -> Unit) {
    val med = s.dose.med
    val color = slotColor(s.state)
    val minute = Instant.ofEpochMilli(s.dose.at).atZone(ZoneId.systemDefault()).let { it.hour * 60 + it.minute }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth().clickable { onOpen(s) }) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                    Text(formEmoji(med.form), style = MaterialTheme.typography.titleLarge)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(med.name + if (med.strength.isNotBlank()) " ${med.strength}" else "", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(timeText(minute) + " • " + MedLogic.doseText(s.dose.dose, med.unitText, AppDisplay.language == AppLanguage.FA) +
                        if (med.food != "ANY") " • " + foodLabelOf(med.food) else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(when (s.state) {
                    MedLogic.State.TAKEN -> t("خورده شد ✓", "Taken ✓"); MedLogic.State.LATE -> t("با تأخیر ✓", "Late ✓")
                    MedLogic.State.SKIPPED -> t("رد شد", "Skipped"); MedLogic.State.MISSED -> t("جا ماند", "Missed")
                    MedLogic.State.DUE -> t("وقتش است", "Due"); MedLogic.State.UPCOMING -> ""
                }, style = MaterialTheme.typography.labelMedium, color = color)
            }
            if (actions) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onTake(s) }, Modifier.weight(1.4f)) { Text(t("خوردم", "Taken")) }
                OutlinedButton(onClick = { onSnooze(s) }, Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp)) { Text(t("بعداً", "Later")) }
                OutlinedButton(onClick = { onSkip(s) }, Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp)) { Text(t("رد کن", "Skip")) }
            }
        }
    }
}

@Composable
private fun SlotDialog(s: MedLogic.Slot, onDismiss: () -> Unit, onTake: () -> Unit, onSkip: () -> Unit, onSnooze: () -> Unit, onUndo: () -> Unit, onEdit: () -> Unit) {
    val med = s.dose.med
    AlertDialog(onDismissRequest = onDismiss, title = { Text(med.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(timeText(Instant.ofEpochMilli(s.dose.at).atZone(ZoneId.systemDefault()).let { it.hour * 60 + it.minute }) + " • " + MedLogic.doseText(s.dose.dose, med.unitText, AppDisplay.language == AppLanguage.FA))
                if (med.note.isNotBlank()) Text(med.note, style = MaterialTheme.typography.bodySmall)
                Text(t("موجودی: ", "Stock: ") + amount(med.stock) + " " + med.unitText + (MedLogic.daysLeft(med)?.let { " • " + t("برای ${n(it)} روز", "$it days") } ?: ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (s.log != null) {
                    Text(when (s.state) {
                        MedLogic.State.TAKEN -> t("خورده شد ", "Taken "); MedLogic.State.LATE -> t("با تأخیر خورده شد ", "Taken late ")
                        MedLogic.State.SKIPPED -> t("رد شد ", "Skipped "); else -> t("جا ماند ", "Missed ")
                    } + timeText(Instant.ofEpochMilli(s.log.at).atZone(ZoneId.systemDefault()).let { it.hour * 60 + it.minute }), color = slotColor(s.state))
                    OutlinedButton(onClick = onUndo, Modifier.fillMaxWidth()) { Text(t("برگرداندن (به موجودی برمی‌گردد)", "Undo (the stock is restored)")) }
                } else {
                    FilledTonalButton(onClick = onTake, Modifier.fillMaxWidth()) { Text(t("خوردم", "Taken")) }
                    OutlinedButton(onClick = onSnooze, Modifier.fillMaxWidth()) { Text(t("${n(Meds.snoozeMin(LocalContext.current))} دقیقه بعد", "In ${Meds.snoozeMin(LocalContext.current)} min")) }
                    OutlinedButton(onClick = onSkip, Modifier.fillMaxWidth()) { Text(t("رد کردن این نوبت", "Skip this dose")) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onEdit) { Text(t("ویرایش دارو", "Edit medicine")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("بستن", "Close")) } })
}

// ---------------- the list of medicines ----------------

@Composable
private fun MedsList(meds: List<Med>, onEdit: (Med) -> Unit, onRefill: (Med) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (meds.isEmpty()) item { EmptyState(Icons.Rounded.Medication, t("هنوز دارویی نگذاشته‌ای", "No medicines yet"), t("با دکمهٔ «داروی تازه» شروع کن.", "Start with New medicine.")) }
        items(meds, key = { it.id }) { m ->
            val left = MedLogic.daysLeft(m)
            val low = MedLogic.isLow(m)
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth().clickable { onEdit(m) }) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formEmoji(m.form), style = MaterialTheme.typography.titleLarge); Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(m.name + if (m.strength.isNotBlank()) " ${m.strength}" else "", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(formLabel(m.form) + " • " + scheduleText(m), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (!m.active) Text(t("متوقف", "Paused"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!m.asNeeded) Text(m.times.sortedBy { it.minute }.joinToString("  ") { timeText(it.minute) + " (" + amount(it.dose) + ")" }, style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("موجودی: ", "Stock: ") + amount(m.stock) + " " + m.unitText + (left?.let { " • " + if (it <= 0) t("تمام شده", "out") else t("برای ${n(it)} روز", "$it days") } ?: ""),
                            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        if (m.packSize > 0) TextButton(onClick = { onRefill(m) }) { Text(t("تمدید +${amount(m.packSize)}", "Refill +${amount(m.packSize)}")) }
                    }
                    if (m.endDay > 0) Text(t("پایان دوره: ", "Course ends: ") + Dates.formatDate(LocalDate.ofEpochDay(m.endDay), AppDisplay.calendar, AppDisplay.language, withYear = false),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// ---------------- statistics ----------------

@Composable
private fun MedsStats(meds: List<Med>) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    var days by rememberSaveable { mutableIntStateOf(30) }
    val since = if (days == 0) 0L else System.currentTimeMillis() - days * 86_400_000L
    val logs by produceState(emptyList<MedLog>(), days, Meds.tick) { value = withContext(Dispatchers.IO) { Meds.logs(context, null, since) } }
    val total = remember(logs) { MedLogic.tally(logs) }
    val scheme = MaterialTheme.colorScheme
    val byMed = remember(logs) { logs.filter { it.scheduledAt > 0 }.groupBy { it.medId } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(7 to t("۷ روز", "7 days"), 30 to t("۳۰ روز", "30 days"), 90 to t("۳ ماه", "3 months"), 0 to t("همه", "All")).forEach { (d, label) ->
                    FilterChip(days == d, { days = d }, { Text(label) })
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MedTile(t("به موقع", "On time"), total.taken, scheme.secondary, Modifier.weight(1f))
                MedTile(t("با تأخیر", "Late"), total.late, LateColor, Modifier.weight(1f))
                MedTile(t("جا افتاده", "Missed"), total.missed, scheme.error, Modifier.weight(1f))
            }
        }
        item { Text(total.rate?.let { t("از هر ۱۰۰ نوبت، ${n(it)} تا را خورده‌ای.", "You took $it of every 100 doses.") } ?: t("هنوز چیزی ثبت نشده.", "Nothing logged yet."), style = MaterialTheme.typography.bodyMedium) }
        // the last 14 days: one square per day
        item {
            val strip = remember(logs) {
                (13 downTo 0).map { back ->
                    val d = LocalDate.now(zone).minusDays(back.toLong())
                    val ofDay = logs.filter { it.scheduledAt > 0 && Instant.ofEpochMilli(it.scheduledAt).atZone(zone).toLocalDate() == d }
                    d to when {
                        ofDay.isEmpty() -> 0
                        ofDay.any { it.status == "MISSED" || it.status == "SKIPPED" } -> 3
                        ofDay.any { it.status == "LATE" } -> 2
                        else -> 1
                    }
                }
            }
            Column {
                Text(t("۱۴ روز اخیر", "Last 14 days"), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    strip.forEach { (_, kind) ->
                        Box(Modifier.weight(1f).height(22.dp).clip(RoundedCornerShape(5.dp)).background(when (kind) {
                            1 -> scheme.secondary; 2 -> LateColor; 3 -> scheme.error; else -> scheme.surfaceContainerHighest
                        }))
                    }
                }
                Text(t("سبز: همه به موقع • زرد: با تأخیر • قرمز: جا افتاده", "Green: all on time • yellow: late • red: missed"), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
        if (byMed.isNotEmpty()) item { SectionHeader(t("هر دارو", "Each medicine")) }
        meds.forEach { m ->
            val ls = byMed[m.id] ?: return@forEach
            val tl = MedLogic.tally(ls)
            item(key = "m" + m.id) {
                Column(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formEmoji(m.form) + " " + m.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("✓${n(tl.taken)}  ◔${n(tl.late)}  ✗${n(tl.missed)}" + (tl.rate?.let { "  " + n(it) + "٪" } ?: ""), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (tl.taken > 0) Box(Modifier.weight(tl.taken.toFloat()).fillMaxHeight().background(scheme.secondary))
                        if (tl.late > 0) Box(Modifier.weight(tl.late.toFloat()).fillMaxHeight().background(LateColor))
                        if (tl.missed > 0) Box(Modifier.weight(tl.missed.toFloat()).fillMaxHeight().background(scheme.error))
                    }
                }
            }
        }
    }
}

@Composable
private fun MedTile(label: String, value: Int, color: Color, modifier: Modifier) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = modifier) {
        Column(Modifier.padding(12.dp)) {
            Text(n(value), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = color)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

// ---------------- adding and editing ----------------

private enum class Rate { DAILY, OTHER_DAY, EVERY_N, WEEKDAYS, AS_NEEDED }

@Composable
private fun MedEditDialog(med: Med, onDismiss: () -> Unit, onSave: (Med) -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val isNew = med.id == 0L
    var name by remember { mutableStateOf(med.name) }
    var form by remember { mutableStateOf(med.form) }
    var strength by remember { mutableStateOf(med.strength) }
    var unit by remember { mutableStateOf(med.unit) }
    val times = remember { mutableStateListOf<MedTime>().also { it.addAll(med.times.sortedBy { t -> t.minute }) } }
    var pickIndex by remember { mutableIntStateOf(-1) }
    var rate by remember { mutableStateOf(when {
        med.asNeeded -> Rate.AS_NEEDED; med.schedule == "WEEKDAYS" -> Rate.WEEKDAYS; med.everyN == 1 -> Rate.DAILY; med.everyN == 2 -> Rate.OTHER_DAY; else -> Rate.EVERY_N
    }) }
    var everyN by remember { mutableStateOf(if (med.everyN > 2) med.everyN.toString() else "3") }
    var weekdays by remember { mutableIntStateOf(med.weekdays) }
    var start by remember { mutableStateOf(LocalDate.ofEpochDay(if (med.startDay > 0) med.startDay else LocalDate.now().toEpochDay())) }
    var end by remember { mutableStateOf(med.endDay.takeIf { it > 0 }?.let { LocalDate.ofEpochDay(it) }) }
    var courseDays by remember { mutableStateOf("") }
    var pickStart by remember { mutableStateOf(false) }
    var pickEnd by remember { mutableStateOf(false) }
    var food by remember { mutableStateOf(med.food) }
    var stock by remember { mutableStateOf(if (med.stock > 0) plain(med.stock) else "") }
    var pack by remember { mutableStateOf(if (med.packSize > 0) plain(med.packSize) else "") }
    var lowDays by remember { mutableIntStateOf(med.lowDays) }
    var nag by remember { mutableIntStateOf(med.nagMin) }
    var note by remember { mutableStateOf(med.note) }
    var active by remember { mutableStateOf(med.active) }
    var confirmDelete by remember { mutableStateOf(false) }
    var asNeededDose by remember { mutableStateOf(plain(med.times.firstOrNull()?.dose ?: 1.0)) }

    fun draft(): Med {
        val d = LocalDate.now()
        return med.copy(name = name.trim(), form = form, strength = strength.trim(), unit = unit.trim(),
            times = if (rate == Rate.AS_NEEDED) listOf(MedTime(8 * 60, parseNum(asNeededDose)?.takeIf { it > 0 } ?: 1.0)) else times.sortedBy { it.minute },
            schedule = when (rate) { Rate.WEEKDAYS -> "WEEKDAYS"; Rate.AS_NEEDED -> "AS_NEEDED"; else -> "EVERY_N" },
            everyN = when (rate) { Rate.OTHER_DAY -> 2; Rate.EVERY_N -> (everyN.toIntOrNull() ?: 3).coerceIn(2, 365); else -> 1 },
            weekdays = if (rate == Rate.WEEKDAYS) weekdays else 0,
            startDay = start.toEpochDay(),
            endDay = courseDays.toIntOrNull()?.takeIf { it > 0 }?.let { start.toEpochDay() + it - 1 } ?: end?.toEpochDay() ?: 0,
            stock = parseNum(stock) ?: 0.0, packSize = parseNum(pack) ?: 0.0, lowDays = lowDays, food = food, nagMin = nag, note = note.trim(), active = active,
            createdAt = if (isNew) System.currentTimeMillis() else med.createdAt).also { _ -> d }
    }
    val preview = draft()
    val valid = name.isNotBlank() && (rate == Rate.AS_NEEDED || times.isNotEmpty()) && (rate != Rate.WEEKDAYS || weekdays != 0)

    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (isNew) t("داروی تازه", "New medicine") else t("ویرایش دارو", "Edit medicine")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(t("اسم دارو", "Name")) }, shape = RoundedCornerShape(14.dp))
                ChoiceChips(MedLogic.forms, form, { formEmoji(it) + " " + formLabel(it) }, { form = it })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(strength, { strength = it.take(40) }, Modifier.weight(1f), singleLine = true, label = { Text(t("قدرت (مثلاً ۵۰۰ میلی‌گرم)", "Strength (e.g. 500 mg)")) }, shape = RoundedCornerShape(14.dp))
                    OutlinedTextField(unit, { unit = it.take(20) }, Modifier.width(110.dp), singleLine = true, label = { Text(t("واحد", "Unit")) },
                        placeholder = { Text(MedLogic.defaultUnit(form)) }, shape = RoundedCornerShape(14.dp))
                }
                HorizontalDivider()
                Text(t("چه ساعت‌هایی و هر بار چقدر", "Times and how much each time"), style = MaterialTheme.typography.labelLarge)
                if (rate != Rate.AS_NEEDED) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1, 2, 3, 4).forEach { c ->
                            AssistChip(onClick = { val dose = times.firstOrNull()?.dose ?: 1.0; times.clear(); times.addAll(MedLogic.presetTimes(c, dose)) },
                                label = { Text(t("${n(c)} بار", "${c}×")) })
                        }
                    }
                    times.forEachIndexed { i, mt ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { pickIndex = i }) { Text(timeText(mt.minute)) }
                            var doseText by remember(i, times.size) { mutableStateOf(plain(mt.dose)) }
                            OutlinedTextField(doseText, { v -> doseText = v; parseNum(v)?.takeIf { it > 0 }?.let { d -> if (i < times.size) times[i] = times[i].copy(dose = d) } },
                                Modifier.width(96.dp), singleLine = true, shape = RoundedCornerShape(14.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                suffix = { Text(preview.unitText, maxLines = 1) })
                            IconButton(onClick = { times.removeAt(i) }) { Icon(Icons.Rounded.Close, t("حذف", "Remove"), Modifier.size(18.dp)) }
                        }
                    }
                    OutlinedButton(onClick = {
                        val next = ((times.maxOfOrNull { it.minute } ?: (6 * 60)) + 4 * 60).coerceAtMost(23 * 60 + 30)
                        times.add(MedTime(next, times.lastOrNull()?.dose ?: 1.0))
                    }) { Text(t("+ یک وقت دیگر", "+ Another time")) }
                } else {
                    Text(t("این دارو وقت ثابت ندارد؛ هر وقت خوردی در «امروز» ثبتش کن.", "No fixed times; record it in Today whenever you take it."), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(asNeededDose, { asNeededDose = it.take(8) }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(14.dp),
                        label = { Text(t("مقدار هر بار", "Amount each time")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        suffix = { Text(preview.unitText, maxLines = 1) })
                }
                HorizontalDivider()
                Text(t("هر چند وقت یک بار", "How often"), style = MaterialTheme.typography.labelLarge)
                ChoiceChips(Rate.entries, rate, { r -> when (r) {
                    Rate.DAILY -> t("هر روز", "Every day"); Rate.OTHER_DAY -> t("یک روز در میان", "Every other day"); Rate.EVERY_N -> t("هر چند روز", "Every N days")
                    Rate.WEEKDAYS -> t("روزهای هفته", "Weekdays"); Rate.AS_NEEDED -> t("در صورت نیاز", "As needed") } }, { rate = it })
                if (rate == Rate.EVERY_N) OutlinedTextField(everyN, { everyN = Dates.asciiDigits(it, 3) }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(14.dp),
                    label = { Text(t("هر چند روز یک بار", "Every how many days")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                if (rate == Rate.WEEKDAYS) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    generateSequence(Dates.firstDayOfWeek(AppDisplay.calendar)) { it.plus(1) }.take(7).forEach { d ->
                        FilterChip(weekdays and (1 shl (d.value - 1)) != 0, { weekdays = weekdays xor (1 shl (d.value - 1)) },
                            { Text(Dates.weekdayName(d, AppDisplay.language, short = AppDisplay.language == AppLanguage.EN)) })
                    }
                }
                if (rate != Rate.AS_NEEDED) {
                    OutlinedButton(onClick = { pickStart = true }, Modifier.fillMaxWidth()) { Text(t("شروع: ", "Starts: ") + Dates.formatDate(start, AppDisplay.calendar, AppDisplay.language)) }
                    Text(t("پایان دوره", "End of the course"), style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(end == null && courseDays.isBlank(), { end = null; courseDays = "" }, { Text(t("تا وقتی قطع کنم", "Until I stop")) })
                        FilterChip(end != null, { pickEnd = true }, { Text(end?.let { Dates.formatDate(it, AppDisplay.calendar, AppDisplay.language, withYear = false) } ?: t("تا تاریخ…", "Until a date…")) })
                    }
                    OutlinedTextField(courseDays, { courseDays = Dates.asciiDigits(it, 4); if (courseDays.isNotBlank()) end = null }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(14.dp),
                        label = { Text(t("یا: چند روز مصرف شود (مثلاً ۷)", "Or: for how many days (e.g. 7)")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                HorizontalDivider()
                Text(t("نسبت به غذا", "With food"), style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf("ANY", "BEFORE", "AFTER", "WITH", "EMPTY"), food, { foodLabelOf(it) }, { food = it })
                HorizontalDivider()
                Text(t("موجودی", "Stock"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(stock, { stock = it.take(10) }, Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(14.dp), label = { Text(t("الان چقدر داری", "In stock now")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(pack, { pack = it.take(10) }, Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(14.dp), label = { Text(t("هر بستهٔ تمدید", "A usual pack")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
                Text(t("چند روز مانده به تمام شدن خبر بدهم", "Warn me this many days before it runs out"), style = MaterialTheme.typography.labelMedium)
                ChoiceChips(listOf(2, 3, 5, 7, 10, 14), lowDays, { n(it) }, { lowDays = it })
                MedLogic.daysLeft(preview)?.let { left ->
                    Text(if (left <= 0) t("با این برنامه موجودی نیست.", "No stock for this plan.") else t("با این برنامه برای ${n(left)} روز کافی است (تا ${Dates.formatDate(LocalDate.now().plusDays(left.toLong()), AppDisplay.calendar, AppDisplay.language, withYear = false)}).",
                        "Lasts $left days at this plan."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                HorizontalDivider()
                if (rate != Rate.AS_NEEDED) {
                    Text(t("اگر نخوردم، هر چند دقیقه دوباره یادآوری کن", "If I don't take it, remind again every"), style = MaterialTheme.typography.labelMedium)
                    ChoiceChips(listOf(0, 5, 10, 15, 30), nag, { if (it == 0) t("فقط یک بار", "Once") else t("${n(it)} دقیقه", "$it min") }, { nag = it })
                }
                OutlinedTextField(note, { note = it.take(500) }, Modifier.fillMaxWidth(), label = { Text(t("یادداشت (پزشک، عارضه، …)", "Note (doctor, side effects…)")) }, shape = RoundedCornerShape(14.dp))
                if (!isNew) Row(Modifier.fillMaxWidth().clickable { active = !active }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(active, { active = it }); Text(t("فعال (برای توقف موقت، برش دار)", "Active (untick to pause)"))
                }
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onSave(draft()) }) { Text(t("ذخیره", "Save")) } },
        dismissButton = { Row {
            if (!isNew) TextButton(onClick = { confirmDelete = true }) { Text(t("حذف", "Delete"), color = MaterialTheme.colorScheme.error) }
            TextButton(onClick = onDismiss) { Text(t("انصراف", "Cancel")) }
        } })
    if (pickIndex in times.indices) TimePickerSheet(times[pickIndex].minute / 60, times[pickIndex].minute % 60, { pickIndex = -1 }) { h, m ->
        times[pickIndex] = times[pickIndex].copy(minute = h * 60 + m); pickIndex = -1
    }
    if (pickStart) DatePickerSheet(start, t("شروع مصرف", "Start"), null, { pickStart = false }) { start = it; pickStart = false }
    if (pickEnd) DatePickerSheet(end ?: start.plusDays(7), t("پایان دوره", "End of the course"), start, { pickEnd = false }) { end = it; courseDays = ""; pickEnd = false }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text(t("حذف شود؟", "Delete?")) },
        text = { Text(t("«${med.name}» و سابقه‌اش پاک می‌شود.", "“${med.name}” and its history will be removed.")) },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text(t("حذف", "Delete"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(t("انصراف", "Cancel")) } })
}

/** Many medicines at once: speak or type ("metformin 500 morning and night after meals, 60 tablets"), check, add. */
@Composable
private fun MedsVoiceDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var recording by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var drafts by remember { mutableStateOf<List<OpenRouter.MedDraft>?>(null) }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) recording = true }
    if (recording) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            VoiceCapture(onCancel = { recording = false }, onSend = { file ->
                recording = false; busy = true; error = ""
                scope.launch {
                    runCatching { OpenRouter(context).transcribe(file) }.onSuccess { text = (text + " " + it).trim() }
                        .onFailure { error = it.message?.lineSequence()?.firstOrNull().orEmpty() }
                    busy = false
                }
            }, modifier = Modifier.navigationBarsPadding().padding(bottom = 32.dp))
        }
        return
    }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text(t("چند دارو یک‌جا", "Many medicines at once")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val d = drafts
                if (d == null) {
                    Text(t("اسم دارو، چند بار در روز، هر بار چقدر، قبل یا بعد غذا و چند تا داری را بگو یا بنویس. مثلاً: «متفورمین ۵۰۰ صبح و شب بعد غذا، ۶۰ تا دارم. قرص فشار یک عدد هر صبح. آنتی‌بیوتیک سه بار در روز تا ۷ روز».",
                        "Say or type the name, how many times a day, how much each time, with or without food and how many you have. E.g. “Metformin 500 morning and night after meals, I have 60.”"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(text, { text = it.take(3000) }, Modifier.fillMaxWidth().heightIn(min = 120.dp), shape = RoundedCornerShape(14.dp), enabled = !busy)
                    Button(onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) recording = true
                        else mic.launch(Manifest.permission.RECORD_AUDIO)
                    }, enabled = !busy) { Icon(Icons.Rounded.Mic, null); Spacer(Modifier.width(6.dp)); Text(t("گفتن با صدا", "Speak")) }
                    if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(t("این‌ها را فهمیدم؛ بعد از افزودن می‌توانی هر کدام را ویرایش کنی (موجودی را هم همان‌جا بنویس).", "This is what I understood; edit each one after adding (and set the stock there)."), style = MaterialTheme.typography.bodySmall)
                    d.forEach { m ->
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp)) {
                                Text(formEmoji(m.form) + " " + m.name + if (m.strength.isNotBlank()) " ${m.strength}" else "", fontWeight = FontWeight.Bold)
                                val rateText = if (m.everyDays > 1) " • " + t("هر ${n(m.everyDays)} روز", "every ${m.everyDays} days") else ""
                                val foodText = if (m.food != "ANY") " • " + foodLabelOf(m.food) else ""
                                Text(if (m.asNeeded) t("در صورت نیاز", "as needed")
                                    else m.times.joinToString("  ") { timeText(it) } + " • " + amount(m.dose) + " " + m.unit.ifBlank { MedLogic.defaultUnit(m.form) } + rateText + foodText,
                                    style = MaterialTheme.typography.bodySmall)
                                if (m.stock != null || m.courseDays != null) Text(listOfNotNull(m.stock?.let { t("موجودی ${amount(it)}", "stock ${amount(it)}") },
                                    m.courseDays?.let { t("${n(it)} روز", "$it days") }).joinToString(" • "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val d = drafts
            if (d == null) TextButton(enabled = text.isNotBlank() && !busy, onClick = {
                busy = true; error = ""
                scope.launch {
                    runCatching { OpenRouter(context).extractMeds(text) }
                        .onSuccess { r -> if (r.isEmpty()) error = t("دارویی پیدا نشد.", "No medicines found.") else drafts = r }
                        .onFailure { error = it.message?.lineSequence()?.firstOrNull().orEmpty() }
                    busy = false
                }
            }) { Text(t("بفهم", "Understand")) }
            else TextButton(onClick = {
                val today = LocalDate.now().toEpochDay()
                val list = d.map { m ->
                    Med(name = m.name, form = m.form, strength = m.strength, unit = m.unit, times = m.times.map { MedTime(it, m.dose) },
                        schedule = if (m.asNeeded) "AS_NEEDED" else if (m.weekdays != 0) "WEEKDAYS" else "EVERY_N", everyN = m.everyDays, weekdays = m.weekdays,
                        startDay = today, endDay = m.courseDays?.let { today + it - 1 } ?: 0, stock = m.stock ?: 0.0, lowDays = Meds.defaultLowDays(context),
                        food = m.food, note = m.note)
                }
                Meds.addMany(context, list); onDismiss()
            }) { Text(t("افزودن ${n(d.size)} دارو", "Add ${d.size}")) }
        },
        dismissButton = { TextButton(onClick = { if (drafts != null) drafts = null else onDismiss() }) { Text(if (drafts != null) t("برگشت", "Back") else t("بستن", "Close")) } })
}

// ---------------- the settings card ----------------

@Composable
fun MedsPluginCard() {
    val context = LocalContext.current
    val on = rememberPluginOn(Plugin.MEDS)
    var onTime by remember { mutableIntStateOf(Meds.onTimeMin(context)) }
    var missAfter by remember { mutableIntStateOf(Meds.missAfterMin(context)) }
    var snooze by remember { mutableIntStateOf(Meds.snoozeMin(context)) }
    var lowDays by remember { mutableIntStateOf(Meds.defaultLowDays(context)) }
    SettingsCard(t("دارو و سلامت", "Medicine"), Icons.Rounded.Medication,
        summary = t("وقت‌های دارو، مقدار هر بار، موجودی و هشدار تمام شدن", "Times, doses, stock and a warning before it runs out"), collapsible = true, startExpanded = on) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t("دارو و سلامت روشن باشد", "Turn on medicine"), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(on, { Plugins.setEnabled(context, Plugin.MEDS, it) })
        }
        Text(t("داروهایت را با ساعت‌ها، مقدار هر بار، هر چند وقت یک بار، قبل یا بعد از غذا و تعداد موجودی تعریف کن. سر هر وقت یک اعلان می‌آید با «خوردم»، «بعداً» و «رد کردن»؛ با هر «خوردم» به اندازهٔ همان نوبت از موجودی کم می‌شود و وقتی موجودی رو به اتمام باشد خبر می‌دهم. با دکمهٔ 💊 بالای صفحهٔ خانه باز می‌شود. اطلاعات فقط روی گوشی می‌ماند (و با همگام‌سازی ابری رمزشده) و به گروه‌ها نمی‌رود.\n\nاین برنامه جای پزشک و دستور او نیست؛ فقط یادآور است.",
            "Define your medicines with times, dose, how often, with or without food and the stock. At each time a notification comes with Taken, Later and Skip; every Taken takes that dose off the stock and I warn you before it runs out. Open it with the 💊 button on Home. Data stays on the phone (encrypted if cloud sync is on) and never goes to groups.\n\nThis is a reminder, not medical advice."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (on) {
            HorizontalDivider()
            Text(t("تا چند دقیقه بعد از وقت، «به موقع» حساب شود", "On time within"), style = MaterialTheme.typography.labelLarge)
            ChoiceChips(listOf(30, 60, 120), onTime, { t("${n(it)} دقیقه", "$it min") }, { onTime = it; Meds.setOnTimeMin(context, it) })
            Text(t("اگر ثبت نکردم، بعد از چند ساعت «جا افتاده» حساب شود", "Count as missed after"), style = MaterialTheme.typography.labelLarge)
            ChoiceChips(listOf(120, 240, 480), missAfter, { t("${n(it / 60)} ساعت", "${it / 60} h") }, { missAfter = it; Meds.setMissAfterMin(context, it) })
            Text(t("«بعداً» چند دقیقه", "“Later” means"), style = MaterialTheme.typography.labelLarge)
            ChoiceChips(listOf(5, 10, 15, 30), snooze, { t("${n(it)} دقیقه", "$it min") }, { snooze = it; Meds.setSnoozeMin(context, it) })
            Text(t("برای داروی تازه، چند روز قبل از تمام شدن خبر بدهم", "For a new medicine, warn me this many days before it runs out"), style = MaterialTheme.typography.labelLarge)
            ChoiceChips(listOf(2, 3, 5, 7, 10, 14), lowDays, { n(it) }, { lowDays = it; Meds.setDefaultLowDays(context, it) })
            if (!Scheduler.canExact(context)) Text(t("برای اینکه اعلان دارو سر ساعت دقیق بیاید، اجازهٔ «زنگ و یادآوری» (آلارم دقیق) را در تنظیمات برنامه بده؛ وگرنه ممکن است چند دقیقه دیر بیاید.",
                "For medicine notifications on the exact minute, allow “Alarms & reminders” (exact alarms) for the app; otherwise they may come a few minutes late."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}
