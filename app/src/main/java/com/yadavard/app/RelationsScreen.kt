@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.yadavard.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.ContactsContract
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

private fun kindLabel(k: ContactKind) = when (k) {
    ContactKind.CALL -> t("📞 تماس", "📞 Call"); ContactKind.MESSAGE -> t("💬 پیام", "💬 Message"); ContactKind.VISIT -> t("🤝 دیدار", "🤝 Visit")
}

private fun doneLabel(k: ContactKind) = when (k) {
    ContactKind.CALL -> t("📞 تماس گرفتم", "📞 I called"); ContactKind.MESSAGE -> t("💬 پیام دادم", "💬 I messaged"); ContactKind.VISIT -> t("🤝 دیدار کردم", "🤝 I visited")
}

private fun kindOfLog(kind: String) = when (kind) { "CALL" -> "📞"; "MESSAGE" -> "💬"; "VISIT" -> "🤝"; else -> "⏭️" }

/** The text under a name: when the next contact is due. */
private fun dueText(item: RelationsLogic.Item, today: LocalDate): String {
    val due = item.due ?: return if (item.level == null) t("سطحش حذف شده", "Level removed") else t("بدون موعد", "Nothing due")
    val days = due.toEpochDay() - today.toEpochDay()
    return when (item.status) {
        RelationsLogic.Status.LATE -> t("${n(-days)} روز عقب‌افتاده", "${-days} days late")
        RelationsLogic.Status.TODAY -> t("امروز", "Today")
        else -> t("${n(days)} روز دیگر", "in $days days") + " • " + Dates.formatDate(due, AppDisplay.calendar, AppDisplay.language, withYear = false)
    }
}

/** Relationships: who to keep in touch with today, everyone by level, and how on time you were. */
@Composable
fun RelationsScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onClose)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val today = LocalDate.now()
    val tick = Relations.tick
    val items by produceState(emptyList<RelationsLogic.Item>(), tick) { value = withContext(Dispatchers.IO) { Relations.items(context) } }
    val levels = remember(tick) { Relations.levels(context) }
    val snackbar = remember { SnackbarHostState() }
    var actionsFor by remember { mutableStateOf<Person?>(null) }
    var editing by remember { mutableStateOf<Person?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var showLevels by remember { mutableStateOf(false) }
    var showContacts by remember { mutableStateOf(false) }
    var showBulk by remember { mutableStateOf(false) }

    fun done(p: Person, kind: ContactKind) {
        val before = Relations.contact(context, p, kind)
        scope.launch {
            val r = snackbar.showSnackbar(t("ثبت شد: ${p.name}", "Saved: ${p.name}"), actionLabel = t("برگرداندن", "Undo"), duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) Relations.undo(context, before)
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Scaffold(containerColor = MaterialTheme.colorScheme.background, snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(title = { Text(t("ارتباطات", "Relationships")) },
                    navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, t("بستن", "Close")) } },
                    actions = { IconButton(onClick = { showLevels = true }) { Icon(Icons.Rounded.Tune, t("سطح‌ها", "Levels")) } },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background))
            },
            floatingActionButton = {
                ExtendedFloatingActionButton(onClick = { showAdd = true }, icon = { Icon(Icons.Rounded.PersonAdd, null) },
                    text = { Text(t("افزودن", "Add")) }, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
            }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    listOf(t("امروز", "Today"), t("همه", "Everyone"), t("آمار", "Stats")).forEachIndexed { i, label ->
                        SegmentedButton(tab == i, { tab = i }, SegmentedButtonDefaults.itemShape(i, 3)) { Text(label) }
                    }
                }
                when (tab) {
                    0 -> TodayTab(items, today, onOpen = { actionsFor = it.person }, onAdd = { showAdd = true })
                    1 -> EveryoneTab(items, levels, today, onOpen = { actionsFor = it.person })
                    else -> StatsTab(items, levels)
                }
            }
        }
    }

    actionsFor?.let { p0 ->
        // read the person again: it may have changed since the list was made
        val item = items.firstOrNull { it.person.id == p0.id }
        if (item == null) actionsFor = null else PersonActionsDialog(item, today, onDismiss = { actionsFor = null },
            onDone = { kind -> actionsFor = null; done(item.person, kind) },
            onSkip = { actionsFor = null; val before = Relations.skip(context, item.person)
                scope.launch {
                    val r = snackbar.showSnackbar(t("رد شد", "Skipped"), actionLabel = t("برگرداندن", "Undo"), duration = SnackbarDuration.Short)
                    if (r == SnackbarResult.ActionPerformed) Relations.undo(context, before)
                } },
            onSnooze = { actionsFor = null; Relations.snooze(context, item.person) },
            onEdit = { actionsFor = null; editing = item.person },
            onDelete = { actionsFor = null; Relations.delete(context, item.person) })
    }
    editing?.let { p -> PersonEditDialog(p, levels, onDismiss = { editing = null }) { saved -> editing = null; Relations.save(context, saved) } }
    if (showAdd) AddMenuDialog(onDismiss = { showAdd = false },
        onManual = { showAdd = false; editing = Person(id = 0, name = "", levelId = levels.first().id) },
        onContacts = { showAdd = false; showContacts = true }, onBulk = { showAdd = false; showBulk = true })
    if (showContacts) ContactsDialog(levels, onDismiss = { showContacts = false })
    if (showBulk) BulkAddDialog(levels, onDismiss = { showBulk = false })
    if (showLevels) RelationsLevelsDialog { showLevels = false }
}

@Composable
private fun TodayTab(items: List<RelationsLogic.Item>, today: LocalDate, onOpen: (RelationsLogic.Item) -> Unit, onAdd: () -> Unit) {
    val list = remember(items, today) { RelationsLogic.todayList(items, today) }
    val soon = remember(items, today) { items.filter { it.status == RelationsLogic.Status.SOON }.sortedBy { it.due } }
    val snoozed = remember(items, today) { items.filter { (it.status == RelationsLogic.Status.LATE || it.status == RelationsLogic.Status.TODAY) && it.person.snoozeDay > today.toEpochDay() } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (items.isEmpty()) item { EmptyState(Icons.Rounded.Groups, t("هنوز کسی را اضافه نکرده‌ای", "No one added yet"),
            t("با دکمهٔ «افزودن» آدم‌ها را دستی، از مخاطبین یا با یک صدای طولانی اضافه کن.", "Use Add to bring people in by hand, from your contacts or with one long voice note.")) }
        else if (list.isEmpty()) item { EmptyState(Icons.Rounded.CheckCircle, t("امروز کسی نوبتش نیست 🎉", "Nobody is due today 🎉"),
            t("هر وقت کسی موعدش برسد اینجا می‌آید.", "Anyone who becomes due shows up here.")) }
        val late = list.filter { it.status == RelationsLogic.Status.LATE }
        val now = list.filter { it.status == RelationsLogic.Status.TODAY }
        if (late.isNotEmpty()) {
            item { SectionHeader(t("عقب‌افتاده", "Late"), late.size, MaterialTheme.colorScheme.error) }
            items(late, key = { "l" + it.person.id }) { PersonRow(it, today, onOpen) }
        }
        if (now.isNotEmpty()) {
            item { SectionHeader(t("امروز", "Today"), now.size) }
            items(now, key = { "t" + it.person.id }) { PersonRow(it, today, onOpen) }
        }
        if (soon.isNotEmpty()) {
            item { SectionHeader(t("تا یک هفتهٔ دیگر", "Within a week"), soon.size, MaterialTheme.colorScheme.onSurfaceVariant) }
            items(soon, key = { "s" + it.person.id }) { PersonRow(it, today, onOpen) }
        }
        if (snoozed.isNotEmpty()) item {
            Text(t("${n(snoozed.size)} نفر را به فردا انداخته‌ای.", "${snoozed.size} people were moved to tomorrow."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun EveryoneTab(items: List<RelationsLogic.Item>, levels: List<RelLevel>, today: LocalDate, onOpen: (RelationsLogic.Item) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(items, query) { items.filter { query.isBlank() || it.person.name.contains(query.trim(), true) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(16.dp),
            placeholder = { Text(t("جست‌وجوی اسم…", "Search names…")) }, leadingIcon = { Icon(Icons.Rounded.Search, null) }) }
        val grouped = shown.groupBy { it.person.levelId }
        levels.forEach { l ->
            val g = grouped[l.id].orEmpty()
            if (g.isEmpty()) return@forEach
            item(key = "h" + l.id) { SectionHeader(l.emoji + " " + l.name, g.size) }
            items(g, key = { "p" + it.person.id }) { PersonRow(it, today, onOpen) }
        }
        val orphans = shown.filter { p -> levels.none { it.id == p.person.levelId } }
        if (orphans.isNotEmpty()) {
            item(key = "ho") { SectionHeader(t("بدون سطح", "No level"), orphans.size) }
            items(orphans, key = { "po" + it.person.id }) { PersonRow(it, today, onOpen) }
        }
        if (shown.isEmpty()) item { Text(t("چیزی پیدا نشد.", "Nothing found."), style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun PersonRow(item: RelationsLogic.Item, today: LocalDate, onOpen: (RelationsLogic.Item) -> Unit) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val color = when (item.status) {
        RelationsLogic.Status.LATE -> scheme.error; RelationsLogic.Status.TODAY -> scheme.primary; else -> scheme.onSurfaceVariant
    }
    Surface(shape = MaterialTheme.shapes.large, color = scheme.surfaceContainerLow, shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth().clickable { onOpen(item) }) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Text(item.level?.emoji ?: "👤", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.person.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(dueText(item, today) + (item.level?.let { " • " + it.name } ?: ""), style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            if (item.person.phone.isNotBlank()) IconButton(onClick = { Relations.open(context, "tel:" + item.person.phone, Intent.ACTION_DIAL) }) {
                Icon(Icons.Rounded.Call, t("تماس", "Call"), tint = scheme.primary)
            }
        }
    }
}

@Composable
private fun PersonActionsDialog(item: RelationsLogic.Item, today: LocalDate, onDismiss: () -> Unit, onDone: (ContactKind) -> Unit,
                                onSkip: () -> Unit, onSnooze: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val p = item.person
    val logs by produceState(emptyList<ContactLog>(), p.id, Relations.tick) { value = withContext(Dispatchers.IO) { Relations.logs(context, p.id).take(5) } }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(p.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text((item.level?.let { it.emoji + " " + it.name + " • " }.orEmpty()) + dueText(item, today), style = MaterialTheme.typography.bodyMedium)
                Text(if (p.lastAt > 0) t("آخرین ارتباط: ", "Last contact: ") + Dates.relative(p.lastAt, System.currentTimeMillis(), AppDisplay.language)
                    else t("هنوز ارتباطی ثبت نشده.", "No contact logged yet."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (p.note.isNotBlank()) Text(p.note, style = MaterialTheme.typography.bodySmall)
                val kinds = ContactKind.entries.filter { item.level?.accepts(it) ?: true }
                kinds.forEach { k -> FilledTonalButton(onClick = { onDone(k) }, Modifier.fillMaxWidth()) { Text(doneLabel(k)) } }
                if (p.phone.isNotBlank()) {
                    Text(t("باز کردن در:", "Open in:"), style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { Relations.open(context, "tel:" + p.phone, Intent.ACTION_DIAL) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(t("تماس", "Call")) }
                        OutlinedButton(onClick = { Relations.open(context, "smsto:" + p.phone, Intent.ACTION_SENDTO) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(t("پیامک", "SMS")) }
                        OutlinedButton(onClick = { Relations.open(context, "https://wa.me/" + Relations.intlDigits(p.phone)) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(t("واتس‌اپ", "WhatsApp")) }
                        OutlinedButton(onClick = { Relations.open(context, "https://t.me/+" + Relations.intlDigits(p.phone)) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(t("تلگرام", "Telegram")) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = onSnooze) { Text(t("فردا یادآوری کن", "Tomorrow")) }
                    TextButton(onClick = onSkip) { Text(t("رد کردن این بار", "Skip this time")) }
                }
                if (logs.isNotEmpty()) {
                    HorizontalDivider()
                    Text(t("آخرین‌ها", "Recently"), style = MaterialTheme.typography.labelLarge)
                    logs.forEach { l ->
                        Text(kindOfLog(l.kind) + " " + Dates.formatDate(Dates.localDate(l.at, ZoneId.systemDefault()), AppDisplay.calendar, AppDisplay.language, withYear = false) + " • " +
                            when (l.outcome) { "DONE" -> t("به موقع", "on time"); "LATE" -> t("با تعویق", "late"); else -> t("انجام نشد", "missed") },
                            style = MaterialTheme.typography.bodySmall,
                            color = when (l.outcome) { "DONE" -> MaterialTheme.colorScheme.secondary; "LATE" -> LateColor; else -> MaterialTheme.colorScheme.error })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onEdit) { Text(t("ویرایش", "Edit")) } },
        dismissButton = { Row { TextButton(onClick = { confirmDelete = true }) { Text(t("حذف", "Delete"), color = MaterialTheme.colorScheme.error) }
            TextButton(onClick = onDismiss) { Text(t("بستن", "Close")) } } })
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text(t("حذف شود؟", "Delete?")) },
        text = { Text(t("«${p.name}» و سابقه‌اش پاک می‌شود.", "“${p.name}” and their history will be removed.")) },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text(t("حذف", "Delete"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(t("انصراف", "Cancel")) } })
}

@Composable
private fun PersonEditDialog(p: Person, levels: List<RelLevel>, onDismiss: () -> Unit, onSave: (Person) -> Unit) {
    var name by remember { mutableStateOf(p.name) }
    var phone by remember { mutableStateOf(p.phone) }
    var level by remember { mutableStateOf(p.levelId.takeIf { id -> levels.any { it.id == id } } ?: levels.first().id) }
    var note by remember { mutableStateOf(p.note) }
    var ownEveryOn by remember { mutableStateOf(p.ownEvery > 0) }
    var ownEvery by remember { mutableStateOf(if (p.ownEvery > 0) p.ownEvery.toString() else "") }
    var ownOcc by remember { mutableStateOf(p.ownOccasions) }
    var occ by remember { mutableStateOf(p.occasions.toSet()) }
    val parsed = RelationsLogic.parseKey(p.birth)
    var birthCal by remember { mutableStateOf(parsed?.first ?: CalendarSystem.PERSIAN) }
    var birthMonth by remember { mutableStateOf(parsed?.second?.toString().orEmpty()) }
    var birthDay by remember { mutableStateOf(parsed?.third?.toString().orEmpty()) }
    val birth = run {
        val m = birthMonth.toIntOrNull(); val d = birthDay.toIntOrNull()
        if (m != null && d != null && m in 1..12 && d in 1..31) RelationsLogic.key(birthCal, m, d) else ""
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (p.id == 0L) t("آدم تازه", "New person") else t("ویرایش", "Edit")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(t("اسم", "Name")) }, shape = RoundedCornerShape(14.dp))
                OutlinedTextField(phone, { phone = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(t("شماره (اختیاری)", "Phone (optional)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), shape = RoundedCornerShape(14.dp))
                Text(t("سطح", "Level"), style = MaterialTheme.typography.labelLarge)
                ChoiceChips(levels.map { it.id }, level, { id -> levels.first { it.id == id }.let { it.emoji + " " + it.name } }, { level = it })
                val lv = levels.firstOrNull { it.id == level }
                // things only this person has: a gap and occasions of their own, instead of the level's
                Row(Modifier.fillMaxWidth().clickable { ownEveryOn = !ownEveryOn }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(ownEveryOn, { ownEveryOn = it }); Text(t("فاصلهٔ مخصوص این آدم (به‌جای سطح)", "A gap of their own (instead of the level's)"))
                }
                if (ownEveryOn) OutlinedTextField(ownEvery, { ownEvery = Dates.asciiDigits(it, 4) }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(14.dp),
                    label = { Text(t("هر چند روز یک بار", "Every how many days")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Row(Modifier.fillMaxWidth().clickable { ownOcc = !ownOcc }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(ownOcc, { ownOcc = it }); Text(t("مناسبت‌های مخصوص این آدم (به‌جای سطح)", "Occasions of their own (instead of the level's)"))
                }
                if (ownOcc) {
                    Row(Modifier.fillMaxWidth().clickable {
                        occ = if (RelationsLogic.BIRTHDAY in occ) occ - RelationsLogic.BIRTHDAY else occ + RelationsLogic.BIRTHDAY
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(RelationsLogic.BIRTHDAY in occ, { occ = if (it) occ + RelationsLogic.BIRTHDAY else occ - RelationsLogic.BIRTHDAY })
                        Text(t("تولد خودش", "Their birthday"))
                    }
                    OccasionPicker(occ) { occ = it + (occ.intersect(setOf(RelationsLogic.BIRTHDAY))) }
                }
                if (lv?.birthday == true && !ownOcc || ownOcc && RelationsLogic.BIRTHDAY in occ) {
                    Text(t("تولد (اختیاری)", "Birthday (optional)"), style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(listOf(CalendarSystem.PERSIAN, CalendarSystem.GREGORIAN, CalendarSystem.HIJRI), birthCal,
                        { Dates.calendarName(it, AppDisplay.language) }, { birthCal = it })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(birthDay, { birthDay = Dates.asciiDigits(it, 2) }, Modifier.weight(1f), singleLine = true, label = { Text(t("روز", "Day")) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), shape = RoundedCornerShape(14.dp))
                        OutlinedTextField(birthMonth, { birthMonth = Dates.asciiDigits(it, 2) }, Modifier.weight(1f), singleLine = true, label = { Text(t("ماه (۱ تا ۱۲)", "Month (1-12)")) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), shape = RoundedCornerShape(14.dp))
                    }
                }
                OutlinedTextField(note, { note = it.take(500) }, Modifier.fillMaxWidth(), label = { Text(t("یادداشت (اختیاری)", "Note (optional)")) }, shape = RoundedCornerShape(14.dp))
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = {
            onSave(p.copy(name = name.trim(), phone = phone.trim(), levelId = level, note = note.trim(), birth = birth,
                ownEvery = if (ownEveryOn) (ownEvery.toIntOrNull() ?: 0).coerceIn(0, 3650) else 0, ownOccasions = ownOcc, occasions = if (ownOcc) occ.toList() else emptyList()))
        }) { Text(t("ذخیره", "Save")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("انصراف", "Cancel")) } })
}

@Composable
private fun AddMenuDialog(onDismiss: () -> Unit, onManual: () -> Unit, onContacts: () -> Unit, onBulk: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(t("افزودن آدم‌ها", "Add people")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onBulk, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Mic, null); Spacer(Modifier.width(8.dp)); Text(t("با صدا یا نوشتن، چند نفر یک‌جا", "By voice or text, many at once")) }
                FilledTonalButton(onClick = onContacts, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Contacts, null); Spacer(Modifier.width(8.dp)); Text(t("از مخاطبین گوشی", "From the phone's contacts")) }
                FilledTonalButton(onClick = onManual, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Edit, null); Spacer(Modifier.width(8.dp)); Text(t("دستی، یک نفر", "By hand, one person")) }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text(t("بستن", "Close")) } })
}

/** The phone's contacts with a number: pick some, give them a level and add them all. Asks for the permission only here. */
@Composable
private fun ContactsDialog(levels: List<RelLevel>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    var all by remember { mutableStateOf<List<Triple<String, String, String>>?>(null) }
    var query by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf(setOf<String>()) }
    var level by remember { mutableStateOf(levels.first().id) }
    LaunchedEffect(granted) {
        if (!granted) return@LaunchedEffect
        all = withContext(Dispatchers.IO) {
            val out = linkedMapOf<String, Triple<String, String, String>>()
            runCatching {
                context.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY),
                    null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE NOCASE ASC")?.use { c ->
                    while (c.moveToNext()) {
                        val key = c.getString(2).orEmpty().ifBlank { c.getString(1).orEmpty() }
                        val name = c.getString(0).orEmpty().trim()
                        if (name.isNotBlank() && key !in out) out[key] = Triple(key, name, c.getString(1).orEmpty())
                    }
                }
            }
            out.values.toList()
        }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(t("از مخاطبین", "From contacts")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    !granted -> {
                        Text(t("برای دیدن مخاطبین به اجازه‌ات نیاز دارم. مخاطبین فقط روی گوشی خوانده می‌شوند و فقط اسم و شمارهٔ کسانی که انتخاب کنی ذخیره می‌شود.",
                            "I need your permission to show your contacts. They are read on the phone only, and only the name and number of those you pick are saved."),
                            style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = { ask.launch(Manifest.permission.READ_CONTACTS) }) { Text(t("اجازه دادن", "Allow")) }
                    }
                    all == null -> CircularProgressIndicator(Modifier.size(24.dp))
                    else -> {
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(14.dp), placeholder = { Text(t("جست‌وجو…", "Search…")) })
                        Text(t("سطح برای همهٔ انتخاب‌شده‌ها", "Level for everyone picked"), style = MaterialTheme.typography.labelLarge)
                        ChoiceChips(levels.map { it.id }, level, { id -> levels.first { it.id == id }.let { it.emoji + " " + it.name } }, { level = it })
                        val shown = all!!.filter { query.isBlank() || it.second.contains(query.trim(), true) }.take(300)
                        LazyColumn(Modifier.heightIn(max = 300.dp)) {
                            items(shown, key = { it.first }) { (key, name, number) ->
                                Row(Modifier.fillMaxWidth().clickable { chosen = if (key in chosen) chosen - key else chosen + key }, verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(key in chosen, { chosen = if (it) chosen + key else chosen - key })
                                    Column { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(number, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = chosen.isNotEmpty(), onClick = {
                val list = all.orEmpty().filter { it.first in chosen }.map { (key, name, number) -> Person(name = name.take(80), phone = number.take(40), contactKey = key, levelId = level) }
                Relations.addMany(context, list); onDismiss()
            }) { Text(t("افزودن ${n(chosen.size)} نفر", "Add ${chosen.size}")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("بستن", "Close")) } })
}

/** Many people at once: speak or type a list ("Sara and Ali every week…"), check what was understood, and add. */
@Composable
private fun BulkAddDialog(levels: List<RelLevel>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var recording by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var drafts by remember { mutableStateOf<List<OpenRouter.PersonDraft>?>(null) }
    val levelOf = remember { mutableStateMapOf<Int, String>() }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) recording = true }

    if (recording) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            VoiceCapture(onCancel = { recording = false }, onSend = { file ->
                recording = false; busy = true; error = ""
                scope.launch {
                    runCatching { OpenRouter(context).transcribe(file) }
                        .onSuccess { text = (text + " " + it).trim() }
                        .onFailure { error = it.message?.lineSequence()?.firstOrNull().orEmpty() }
                    busy = false
                }
            }, modifier = Modifier.navigationBarsPadding().padding(bottom = 32.dp))
        }
        return
    }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text(t("چند نفر یک‌جا", "Many at once")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val d = drafts
                if (d == null) {
                    Text(t("اسم‌ها را بگو یا بنویس و هر کدام چقدر باید ازشان خبر بگیری. مثلاً: «سارا و علی هر هفته، مادربزرگ هر دو هفته، رضا فقط عیدها، آقای احمدی هر ۱۰ روز».",
                        "Say or type the names and how often to be in touch. E.g. “Sara and Ali every week, grandma every two weeks, Reza only on Eids”."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(text, { text = it.take(3000) }, Modifier.fillMaxWidth().heightIn(min = 110.dp), shape = RoundedCornerShape(14.dp), enabled = !busy)
                    Button(onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) recording = true
                        else mic.launch(Manifest.permission.RECORD_AUDIO)
                    }, enabled = !busy) { Icon(Icons.Rounded.Mic, null); Spacer(Modifier.width(6.dp)); Text(t("گفتن با صدا", "Speak")) }
                    if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(t("این‌ها را فهمیدم؛ اگر لازم بود سطح را عوض کن.", "This is what I understood; change a level if needed."), style = MaterialTheme.typography.bodySmall)
                    d.forEachIndexed { i, p ->
                        val fallback = p.levelId ?: levels.firstOrNull { it.everyDays == p.everyDays && it.occasions.isEmpty() && !it.birthday }?.id
                        val shown = levelOf[i] ?: fallback
                        Column {
                            Text(p.name + if (shown == null && p.everyDays != null) t(" (هر ${n(p.everyDays)} روز)", " (every ${p.everyDays} days)") else "", fontWeight = FontWeight.Bold)
                            ChoiceChips(levels.map { it.id }, shown ?: "", { id -> levels.first { it.id == id }.let { it.emoji + " " + it.name } }, { levelOf[i] = it })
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
                    runCatching { OpenRouter(context).extractPeople(text, levels) }
                        .onSuccess { r -> if (r.isEmpty()) error = t("اسمی پیدا نشد.", "No names found.") else drafts = r }
                        .onFailure { error = it.message?.lineSequence()?.firstOrNull().orEmpty() }
                    busy = false
                }
            }) { Text(t("بفهم", "Understand")) }
            else TextButton(onClick = {
                var current = levels
                val people = d.mapIndexed { i, p ->
                    var id = levelOf[i] ?: p.levelId
                    if (id == null && p.everyDays != null) {
                        // a gap that no level has yet: make one for it
                        val existing = current.firstOrNull { it.everyDays == p.everyDays && it.occasions.isEmpty() && !it.birthday }
                        id = existing?.id ?: Relations.newLevelId().also { nid ->
                            current = current + RelLevel(nid, t("هر ${n(p.everyDays)} روز", "Every ${p.everyDays} days"), "🗓️", everyDays = p.everyDays)
                        }
                    }
                    Person(name = p.name, note = p.note, levelId = id ?: current.first().id)
                }
                if (current != levels) Relations.saveLevels(context, current)
                Relations.addMany(context, people); onDismiss()
            }) { Text(t("افزودن ${n(d.size)} نفر", "Add ${d.size}")) }
        },
        dismissButton = { TextButton(onClick = { if (drafts != null) drafts = null else onDismiss() }) { Text(if (drafts != null) t("برگشت", "Back") else t("بستن", "Close")) } })
}

/**
 * Occasions to tick, by calendar (Hijri, Persian, Gregorian). Used for a level's occasions and for a person's own ones.
 * [selected] holds "CAL:month:day" keys; other keys in it (such as the birthday key) are left alone by the buttons.
 */
@Composable
fun OccasionPicker(selected: Set<String>, onChange: (Set<String>) -> Unit) {
    var cal by remember { mutableStateOf(CalendarSystem.HIJRI) }
    val all = remember { Occasions.greetingChoices() }
    val lang = AppDisplay.language
    val ofCal = all.filter { it.calendar == cal }
    ChoiceChips(listOf(CalendarSystem.HIJRI, CalendarSystem.PERSIAN, CalendarSystem.GREGORIAN), cal,
        { c -> Dates.calendarName(c, lang) + " (" + n(all.count { it.calendar == c && it.key in selected }) + ")" }, { cal = it })
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton(onClick = { onChange(selected + ofCal.map { it.key }) }) { Text(t("همه", "All")) }
        TextButton(onClick = { onChange(selected - ofCal.map { it.key }.toSet()) }) { Text(t("هیچ‌کدام", "None")) }
    }
    ofCal.forEach { o ->
        Row(Modifier.fillMaxWidth().clickable { onChange(if (o.key in selected) selected - o.key else selected + o.key) }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(o.key in selected, { onChange(if (it) selected + o.key else selected - o.key) })
            Column {
                Text(o.title, style = MaterialTheme.typography.bodyMedium)
                Text(n(o.day) + " " + Dates.monthName(o.month, o.calendar, lang), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ---------------- levels ----------------

/** The levels: each with a gap, occasions and which kinds of contact count. Also opened from Settings → Features. */
@Composable
fun RelationsLevelsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var list by remember { mutableStateOf(Relations.levels(context)) }
    var editing by remember { mutableStateOf<RelLevel?>(null) }
    val counts = remember(list) { Relations.people(context).groupingBy { it.levelId }.eachCount() }
    fun commit(next: List<RelLevel>) { list = next; Relations.saveLevels(context, next) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(t("سطح‌های ارتباط", "Levels")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                list.forEach { l ->
                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth().clickable { editing = l }) {
                        Column(Modifier.padding(12.dp)) {
                            Text(l.emoji + " " + l.name + "  (" + n(counts[l.id] ?: 0) + ")", fontWeight = FontWeight.Bold)
                            Text(levelRuleText(l), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                OutlinedButton(onClick = { editing = RelLevel(Relations.newLevelId(), "", "👤", everyDays = 14) }, Modifier.fillMaxWidth()) { Text(t("+ سطح تازه", "+ New level")) }
                TextButton(onClick = { commit(RelationsLogic.defaultLevels()) }) { Text(t("بازگرداندن سطح‌های پیش‌فرض", "Restore the default levels")) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("بستن", "Close")) } })
    editing?.let { l ->
        LevelEditDialog(l, isNew = list.none { it.id == l.id }, canDelete = list.size > 1, onDismiss = { editing = null },
            onSave = { saved -> editing = null; commit(if (list.any { it.id == saved.id }) list.map { if (it.id == saved.id) saved else it } else list + saved) },
            onDelete = {
                editing = null
                // the people of a deleted level move to the first level left
                val rest = list.filter { it.id != l.id }
                Relations.people(context).filter { it.levelId == l.id }.forEach { Relations.save(context, it.copy(levelId = rest.first().id)) }
                commit(rest)
            })
    }
}

private fun levelRuleText(l: RelLevel): String = buildList {
    if (l.everyDays > 0) add(if (l.everyDays == 7) t("هر هفته", "weekly") else t("هر ${n(l.everyDays)} روز", "every ${l.everyDays} days"))
    if (l.occasions.isNotEmpty()) add(t("${n(l.occasions.size)} مناسبت", "${l.occasions.size} occasions"))
    if (l.birthday) add(t("تولد", "birthday"))
    add(ContactKind.entries.filter { l.accepts(it) }.joinToString(" ") { kindLabel(it).take(2) })
}.joinToString(" • ")

@Composable
private fun LevelEditDialog(level: RelLevel, isNew: Boolean, canDelete: Boolean, onDismiss: () -> Unit, onSave: (RelLevel) -> Unit, onDelete: () -> Unit) {
    var name by remember { mutableStateOf(level.name) }
    var emoji by remember { mutableStateOf(level.emoji) }
    var every by remember { mutableStateOf(if (level.everyDays > 0) level.everyDays.toString() else "") }
    var occasions by remember { mutableStateOf(level.occasions.toSet()) }
    var birthday by remember { mutableStateOf(level.birthday) }
    var kinds by remember { mutableIntStateOf(level.kinds) }
    val everyDays = every.toIntOrNull() ?: 0
    val valid = name.isNotBlank() && (everyDays > 0 || occasions.isNotEmpty() || birthday)
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (isNew) t("سطح تازه", "New level") else t("ویرایش سطح", "Edit level")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(emoji, { emoji = it.take(4) }, Modifier.width(80.dp), singleLine = true, shape = RoundedCornerShape(14.dp))
                    OutlinedTextField(name, { name = it.take(40) }, Modifier.weight(1f), singleLine = true, label = { Text(t("اسم سطح", "Name")) }, shape = RoundedCornerShape(14.dp))
                }
                OutlinedTextField(every, { every = Dates.asciiDigits(it, 4) }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(14.dp),
                    label = { Text(t("هر چند روز یک بار (خالی = بدون فاصله)", "Every how many days (empty = none)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(7, 14, 30, 90).forEach { d -> AssistChip(onClick = { every = d.toString() }, label = { Text(n(d)) }) }
                }
                Text(t("مناسبت‌هایی که باید تبریک بگویی", "Occasions to greet them on"), style = MaterialTheme.typography.labelLarge)
                OccasionPicker(occasions) { occasions = it }
                Row(Modifier.fillMaxWidth().clickable { birthday = !birthday }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(birthday, { birthday = it }); Text(t("تولد خودِ آدم (تاریخش را در مشخصاتش می‌نویسی؛ شمسی، میلادی یا قمری)", "The person's own birthday (set on the person; any calendar)"))
                }
                Text(t("چه چیزی «انجام شد» حساب شود؟", "What counts as done?"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ContactKind.entries.forEach { k ->
                        FilterChip(kinds and k.bit != 0, { val next = kinds xor k.bit; if (next != 0) kinds = next }, { Text(kindLabel(k)) })
                    }
                }
                if (!valid) Text(t("اسم و دست‌کم یکی از «فاصله»، «مناسبت» یا «تولد» لازم است.", "A name and at least one of gap, occasion or birthday is needed."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = {
            onSave(level.copy(name = name.trim(), emoji = emoji.ifBlank { "👤" }, everyDays = everyDays.coerceIn(0, 3650), occasions = occasions.toList(), birthday = birthday, kinds = kinds))
        }) { Text(t("ذخیره", "Save")) } },
        dismissButton = { Row {
            if (!isNew && canDelete) TextButton(onClick = onDelete) { Text(t("حذف", "Delete"), color = MaterialTheme.colorScheme.error) }
            TextButton(onClick = onDismiss) { Text(t("انصراف", "Cancel")) }
        } })
}

// ---------------- statistics ----------------

@Composable
private fun StatsTab(items: List<RelationsLogic.Item>, levels: List<RelLevel>) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    var days by rememberSaveable { mutableIntStateOf(90) }
    val since = if (days == 0) 0L else System.currentTimeMillis() - days * 86_400_000L
    val logs by produceState(emptyList<ContactLog>(), days, Relations.tick) { value = withContext(Dispatchers.IO) { Relations.logs(context, null, since) } }
    val total = remember(logs) { RelationsLogic.tally(logs) }
    val byPerson = remember(logs) { logs.groupBy { it.personId } }
    val names = remember(items) { items.associate { it.person.id to it.person } }
    val levelById = remember(levels) { levels.associateBy { it.id } }
    val scheme = MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30 to t("۳۰ روز", "30 days"), 90 to t("۳ ماه", "3 months"), 0 to t("همه", "All")).forEach { (d, label) ->
                    FilterChip(days == d, { days = d }, { Text(label) })
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(t("به موقع", "On time"), total.done, scheme.secondary, Modifier.weight(1f))
                StatTile(t("با تعویق", "Late"), total.late, LateColor, Modifier.weight(1f))
                StatTile(t("انجام‌نشده", "Missed"), total.missed, scheme.error, Modifier.weight(1f))
            }
        }
        item { Text(total.rate?.let { t("نرخ انجام: ${n(it)}٪ (با تعویق‌ها)", "Done rate: $it% (late ones count)") } ?: t("هنوز چیزی ثبت نشده.", "Nothing logged yet."),
            style = MaterialTheme.typography.bodyMedium) }
        if (logs.isNotEmpty()) {
            item { SectionHeader(t("بر اساس سطح", "By level")) }
            levels.forEach { l ->
                val t0 = RelationsLogic.tally(logs.filter { it.levelId == l.id })
                if (t0.total > 0) item(key = "lv" + l.id) { LevelBar(l.emoji + " " + l.name, t0) }
            }
            item { SectionHeader(t("بیشترین دیرکرد و انجام‌نشده", "Most late or missed")) }
            val rows = byPerson.entries.map { (id, ls) -> Triple(id, RelationsLogic.tally(ls), RelationsLogic.averageGapDays(ls, zone)) }
                .filter { it.second.late + it.second.missed > 0 }.sortedByDescending { it.second.late + it.second.missed * 2 }.take(10)
            if (rows.isEmpty()) item { Text(t("همه‌چیز به موقع بوده 👏", "Everything was on time 👏"), style = MaterialTheme.typography.bodyMedium) }
            rows.forEach { (id, tl, gap) ->
                val person = names[id]
                item(key = "pp$id") {
                    val target = person?.let { levelById[it.levelId]?.everyDays }?.takeIf { it > 0 }
                    LevelBar((person?.name ?: t("حذف‌شده", "Removed")) + (gap?.let { g -> " • " + t("میانگین ${n(g)} روز", "avg $g days") + (target?.let { t(" از هدف ${n(it)}", " of goal $it") } ?: "") } ?: ""), tl)
                }
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: Int, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = modifier) {
        Column(Modifier.padding(12.dp)) {
            Text(n(value), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = color)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** A name with its counts and a thin bar: on time, late, missed. */
@Composable
private fun LevelBar(title: String, t0: RelationsLogic.Tally) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("✓${n(t0.done)}  ◔${n(t0.late)}  ✗${n(t0.missed)}", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (t0.done > 0) Box(Modifier.weight(t0.done.toFloat()).fillMaxHeight().background(scheme.secondary))
            if (t0.late > 0) Box(Modifier.weight(t0.late.toFloat()).fillMaxHeight().background(LateColor))
            if (t0.missed > 0) Box(Modifier.weight(t0.missed.toFloat()).fillMaxHeight().background(scheme.error))
        }
    }
}

// ---------------- the settings card ----------------

@Composable
fun RelationsPluginCard() {
    val context = LocalContext.current
    val on = rememberPluginOn(Plugin.RELATIONS)
    var digest by remember { mutableStateOf(Relations.digestOn(context)) }
    var minutes by remember { mutableIntStateOf(Relations.digestMinutes(context)) }
    var pickTime by remember { mutableStateOf(false) }
    var levels by remember { mutableStateOf(false) }
    SettingsCard(t("ارتباطات", "Relationships"), Icons.Rounded.Groups,
        summary = t("یادآوری خبر گرفتن از آدم‌ها، سطح‌ها و آمار", "Staying in touch: levels, a daily summary and stats"), collapsible = true, startExpanded = on) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t("ارتباطات روشن باشد", "Turn on relationships"), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(on, { Plugins.setEnabled(context, Plugin.RELATIONS, it) })
        }
        Text(t("آدم‌هایی را که می‌خواهی مرتب ازشان خبر بگیری در «سطح»‌ها بگذار (هفتگی، دو هفته‌ای، ماهی، فقط مناسبت‌ها…). برای هر نفر یک موعد حساب می‌شود، از آخرین باری که ارتباط گرفتی؛ در فهرست یادآوری‌ها نمی‌آیند و فقط خلاصهٔ روزانه و عقب‌افتاده‌ها دیده می‌شوند. با دکمهٔ 🤝 بالای صفحهٔ خانه باز می‌شود. اسم و شماره‌ها فقط روی گوشی می‌مانند (و با همگام‌سازی ابری رمزشده)، و به گروه‌ها نمی‌روند.",
            "Put the people you want to stay in touch with into levels (weekly, fortnightly, monthly, only on occasions…). Each person gets one due day, counted from your last contact; they stay out of the reminder list and you only see a daily summary and who is late. Open it with the 🤝 button on Home. Names and numbers stay on the phone (encrypted if cloud sync is on) and never go to groups."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (on) {
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("خلاصهٔ روزانه", "Daily summary"), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(digest, { digest = it; Relations.setDigestOn(context, it) })
            }
            if (digest) OutlinedButton(onClick = { pickTime = true }, Modifier.fillMaxWidth()) {
                Text(t("ساعت خلاصه: ", "Summary time: ") + Dates.formatTime(minutes / 60, minutes % 60, AppDisplay.language))
            }
            OutlinedButton(onClick = { levels = true }, Modifier.fillMaxWidth()) { Text(t("ویرایش سطح‌ها", "Edit levels")) }
        }
    }
    if (pickTime) TimePickerSheet(minutes / 60, minutes % 60, { pickTime = false }) { h, m -> pickTime = false; minutes = h * 60 + m; Relations.setDigestMinutes(context, minutes) }
    if (levels) RelationsLevelsDialog { levels = false }
}
