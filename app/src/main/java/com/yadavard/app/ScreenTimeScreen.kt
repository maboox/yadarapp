@file:OptIn(ExperimentalMaterial3Api::class)

package com.yadavard.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Screen time: today's use of each app, and daily limits that Yadimo keeps. */
@Composable
fun ScreenTimeScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    BackHandler(onBack = onClose)
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { refresh++; ScreenTime.ensureService(context) }
    val access = remember(refresh) { ScreenTime.hasAccess(context) }
    val overlay = remember(refresh) { Phone.canOverlay(context) }
    val tick = ScreenTime.tick
    val usage by produceState(emptyList<Pair<String, Long>>(), refresh, tick, access) {
        value = if (!access) emptyList() else withContext(Dispatchers.IO) {
            ScreenTime.usageToday(context).ms.filter { (pkg, ms) -> ms >= 60_000 && ScreenTime.isLaunchable(context, pkg) }
                .toList().sortedByDescending { it.second }.take(30)
        }
    }
    val limits = remember(tick) { ScreenTime.limits(context) }
    var editing by remember { mutableStateOf<AppLimit?>(null) }
    var picking by remember { mutableStateOf(false) }
    val fa = AppDisplay.language == AppLanguage.FA

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Scaffold(containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(title = { Text(t("زمان صفحه", "Screen time")) },
                    navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, t("بستن", "Close")) } },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background))
            },
            floatingActionButton = {
                if (access) ExtendedFloatingActionButton(onClick = { picking = true }, icon = { Icon(Icons.Rounded.Add, null) },
                    text = { Text(t("محدودیت تازه", "New limit")) }, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
            }) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!access) item {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.tertiaryContainer) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(t("اجازهٔ «دسترسی به استفاده» لازم است", "“Usage access” is needed"), fontWeight = FontWeight.Bold)
                            Text(t("تا ببینم هر برنامه امروز چقدر باز بوده، در صفحه‌ای که باز می‌شود «یادیمو» را پیدا کن و اجازه را روشن کن. این اطلاعات فقط روی گوشی می‌ماند.",
                                "To see how long each app was open today, find Yadimo on the screen that opens and allow it. This stays on the phone."),
                                style = MaterialTheme.typography.bodySmall)
                            Button(onClick = { ScreenTime.openAccessSettings(context) }) { Text(t("دادن اجازه", "Allow")) }
                        }
                    }
                }
                if (access && !overlay) item {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(t("برای اینکه یادیمو روی برنامه‌ها بیاید و صفحهٔ «وقتت تمام شد» نشان داده شود، اجازهٔ «نمایش روی سایر برنامه‌ها» را هم بده.",
                                "To let Yadimo appear over apps and show the “time is up” screen, also allow “Display over other apps”."), style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = { runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                android.net.Uri.parse("package:" + context.packageName)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }) { Text(t("دادن اجازه", "Allow")) }
                        }
                    }
                }
                if (access) {
                    item {
                        val total = usage.sumOf { it.second }
                        Column {
                            Text(t("امروز", "Today"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(ScreenTimeLogic.durationText(total, fa), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (limits.isNotEmpty()) {
                        item { SectionHeader(t("محدودیت‌ها", "Limits"), limits.size) }
                        items(limits, key = { "l" + it.pkg }) { l ->
                            val used = usage.firstOrNull { it.first == l.pkg }?.second ?: 0L
                            val extra = ScreenTime.extra(context, l.pkg)
                            val level = ScreenTimeLogic.level(used, l, extra)
                            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth().clickable { editing = l }) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(l.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(if (l.mode == "BLOCK") t("صفحهٔ کامل", "Full screen") else t("پیام", "Message"), style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text(ScreenTimeLogic.durationText(used, fa) + t(" از ", " of ") + ScreenTimeLogic.durationText((l.minutes + extra) * 60_000L, fa) +
                                        if (extra > 0) t(" (با ${n(extra)} دقیقه تمدید)", " (incl. $extra extra)") else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = when (level) { ScreenTimeLogic.Level.OVER -> MaterialTheme.colorScheme.error; ScreenTimeLogic.Level.WARN -> LateColor; else -> MaterialTheme.colorScheme.onSurfaceVariant })
                                    LinearProgressIndicator({ (used.toFloat() / ((l.minutes + extra) * 60_000f)).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                        color = when (level) { ScreenTimeLogic.Level.OVER -> MaterialTheme.colorScheme.error; ScreenTimeLogic.Level.WARN -> LateColor; else -> MaterialTheme.colorScheme.primary })
                                }
                            }
                        }
                    }
                    item { SectionHeader(t("بیشترین استفادهٔ امروز", "Most used today"), usage.size) }
                    if (usage.isEmpty()) item { Text(t("هنوز چیزی ثبت نشده.", "Nothing yet."), style = MaterialTheme.typography.bodyMedium) }
                    val max = usage.maxOfOrNull { it.second } ?: 1L
                    items(usage, key = { "u" + it.first }) { (pkg, ms) ->
                        val label = remember(pkg) { ScreenTime.label(context, pkg) }
                        val limited = limits.firstOrNull { it.pkg == pkg }
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                            editing = limited ?: AppLimit(pkg, label, 30)
                        }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                LinearProgressIndicator({ ms.toFloat() / max }, Modifier.fillMaxWidth().height(5.dp).clip(CircleShape))
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(ScreenTimeLogic.durationText(ms, fa), style = MaterialTheme.typography.labelLarge)
                            Icon(if (limited != null) Icons.Rounded.Timer else Icons.Rounded.AddCircleOutline, t("محدودیت", "Limit"), Modifier.padding(start = 8.dp).size(20.dp),
                                tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
    editing?.let { l ->
        LimitDialog(l, exists = limits.any { it.pkg == l.pkg }, onDismiss = { editing = null },
            onSave = { saved -> editing = null; ScreenTime.saveLimits(context, limits.filter { it.pkg != saved.pkg } + saved) },
            onDelete = { editing = null; ScreenTime.saveLimits(context, limits.filter { it.pkg != l.pkg }) })
    }
    if (picking) AppPickerDialog(onDismiss = { picking = false }) { pkg, label -> picking = false; editing = limits.firstOrNull { it.pkg == pkg } ?: AppLimit(pkg, label, 30) }
}

@Composable
private fun LimitDialog(limit: AppLimit, exists: Boolean, onDismiss: () -> Unit, onSave: (AppLimit) -> Unit, onDelete: () -> Unit) {
    var minutes by remember { mutableIntStateOf(limit.minutes) }
    var custom by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(limit.mode) }
    var warn by remember { mutableStateOf(limit.warn) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(limit.label) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("سقف استفاده در روز", "Daily limit"), style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf(15, 30, 45, 60, 90, 120), minutes, { ScreenTimeLogic.durationText(it * 60_000L, AppDisplay.language == AppLanguage.FA) }, { minutes = it; custom = "" })
                OutlinedTextField(custom, { v -> custom = Dates.asciiDigits(v, 4); custom.toIntOrNull()?.takeIf { it in 1..1440 }?.let { minutes = it } },
                    Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(14.dp), label = { Text(t("یا چند دقیقه (دلخواه)", "Or minutes (any)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text(t("وقتی تمام شد", "When time is up"), style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf("NUDGE", "BLOCK"), mode, { if (it == "BLOCK") t("صفحهٔ کامل: خارج شو یا تمدید کن", "Full screen: stop or extend") else t("فقط پیام و پیشنهاد", "Just a message and a tip") }, { mode = it })
                Row(Modifier.fillMaxWidth().clickable { warn = !warn }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(warn, { warn = it }); Text(t("۵ دقیقه مانده به تمام شدن خبر بده", "Tell me 5 minutes before"))
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(limit.copy(minutes = minutes, mode = mode, warn = warn)) }) { Text(t("ذخیره", "Save")) } },
        dismissButton = { Row {
            if (exists) TextButton(onClick = onDelete) { Text(t("برداشتن محدودیت", "Remove limit"), color = MaterialTheme.colorScheme.error) }
            TextButton(onClick = onDismiss) { Text(t("انصراف", "Cancel")) }
        } })
}

@Composable
private fun AppPickerDialog(onDismiss: () -> Unit, onPick: (String, String) -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val apps by produceState<List<Pair<String, String>>?>(null) { value = withContext(Dispatchers.IO) { ScreenTime.launchableApps(context) } }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(t("کدام برنامه؟", "Which app?")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(14.dp), placeholder = { Text(t("جست‌وجو…", "Search…")) })
                val list = apps
                if (list == null) CircularProgressIndicator(Modifier.size(24.dp))
                else LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(list.filter { query.isBlank() || it.second.contains(query.trim(), true) }, key = { it.first }) { (pkg, label) ->
                        Text(label, Modifier.fillMaxWidth().clickable { onPick(pkg, label) }.padding(vertical = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }, confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text(t("بستن", "Close")) } })
}

// ---------------- the settings card ----------------

@Composable
fun ScreenTimePluginCard() {
    val context = LocalContext.current
    val on = rememberPluginOn(Plugin.SCREEN)
    var suggest by remember { mutableStateOf(ScreenTime.suggest(context)) }
    SettingsCard(t("زمان صفحه", "Screen time"), Icons.Rounded.HourglassBottom,
        summary = t("ببین هر برنامه چقدر استفاده شده و برایش سقف بگذار", "See how long each app is used and set limits"), collapsible = true, startExpanded = on) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t("زمان صفحه روشن باشد", "Turn on screen time"), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(on, { Plugins.setEnabled(context, Plugin.SCREEN, it) })
        }
        Text(t("با اجازهٔ «دسترسی به استفاده» می‌بینی هر برنامه امروز چقدر باز بوده و برای هر کدام سقف روزانه می‌گذاری (مثلاً اینستاگرام ۳۰ دقیقه). نزدیک سقف یادیمو از گوشهٔ صفحه خبر می‌دهد (یا یک اعلان)، و بعد از آن یا فقط یادآوری می‌کند و کار بهتری پیشنهاد می‌دهد، یا یک صفحهٔ کامل می‌آید که بپرسد خارج می‌شوی یا چند دقیقه تمدید می‌کنی. با دکمهٔ «زمان صفحه» در خانه باز می‌شود. همهٔ این اطلاعات فقط روی گوشی است.",
            "With “usage access” you see how long each app was open today and set a daily limit for any of them (e.g. Instagram 30 minutes). Near the limit Yadimo says so from the corner (or a notification); after it, either a reminder with something better to do, or a full screen asking whether to stop or take a few more minutes. Open it with Screen time on Home. All of this stays on the phone."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (on) Row(Modifier.fillMaxWidth().clickable { suggest = !suggest; ScreenTime.setSuggest(context, suggest) }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(suggest, { suggest = it; ScreenTime.setSuggest(context, it) })
            Text(t("کار بهتری پیشنهاد بده (کتاب، خانواده، قدم زدن…)", "Suggest something better (reading, family, a walk…)"))
        }
    }
}
