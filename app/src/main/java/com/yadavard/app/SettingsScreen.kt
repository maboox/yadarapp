@file:OptIn(ExperimentalMaterial3Api::class)

package com.yadavard.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.media.RingtoneManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(padding: PaddingValues, count: Int, permissionTick: Int, onBack: () -> Unit, onPermissionChanged: () -> Unit,
                   onPackExport: () -> Unit = {}, onPackImport: (Packs.Pack) -> Unit = {}, onHelp: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_VARIABLE") val tick = permissionTick

    var snooze by remember { mutableIntStateOf(Prefs.snoozeMinutes(context)) }
    var ring by remember { mutableIntStateOf(Prefs.ringMinutes(context)) }
    var defaultAlert by remember { mutableStateOf(Prefs.defaultAlert(context)) }
    var defaultLead by remember { mutableIntStateOf(Prefs.defaultLead(context)) }
    var reliable by remember { mutableStateOf(Prefs.reliableMode(context)) }
    var vibrate by remember { mutableStateOf(Prefs.vibrate(context)) }
    var soundTick by remember { mutableIntStateOf(0) }
    var hidden by remember { mutableStateOf(false) }
    var pickingAlarmSound by remember { mutableStateOf(false) }
    val soundPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            val default = RingtoneManager.getDefaultUri(if (pickingAlarmSound) RingtoneManager.TYPE_ALARM else RingtoneManager.TYPE_NOTIFICATION)
            val value = uri?.takeIf { it != default && !RingtoneManager.isDefault(it) }?.toString()
            if (pickingAlarmSound) Prefs.setAlarmSound(context, value) else Prefs.setReminderSound(context, value)
            soundTick++
        }
    }
    fun pickSound(alarm: Boolean) {
        pickingAlarmSound = alarm
        val type = if (alarm) RingtoneManager.TYPE_ALARM else RingtoneManager.TYPE_NOTIFICATION
        soundPicker.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, if (alarm) RingtoneManager.TYPE_ALARM or RingtoneManager.TYPE_RINGTONE else type)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, RingtoneManager.getDefaultUri(type))
            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, AlertSound.soundUri(context, alarm))
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, if (alarm) t("صدای زنگ هشدار", "Alarm sound") else t("صدای اعلان", "Reminder sound"))
        })
    }

    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(Backup.export(Repo.all(context), Repo.notes(context), Finance.everything(context), Finance.exportCategories(context), Relations.exportJson(context), Meds.exportJson(context)).toByteArray()) } }
            }
            if (ok.isSuccess) Toast.makeText(context, t("فایل پشتیبان ذخیره شد ✓", "Backup saved ✓"), Toast.LENGTH_LONG).show()
            else Errors.show(ok.exceptionOrNull()!!, t("فایل پشتیبان ذخیره نشد", "The backup was not saved"))
        }
    }
    val packPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching { withContext(Dispatchers.IO) { Packs.parse(Packs.read(context, uri)) } }
                .onSuccess(onPackImport)
                .onFailure { Errors.show(it, t("پک باز نشد", "The pack could not be opened")) }
        }
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val json = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("empty")
                    Backup.restore(context, json, AppDisplay.language == AppLanguage.FA)
                }
            }
            result.onSuccess { Toast.makeText(context, t("${n(it)} یادآوری بازیابی شد ✓", "$it reminders restored ✓"), Toast.LENGTH_LONG).show() }
                .onFailure { Errors.show(it, t("بازیابی نشد", "Restore failed")) }
        }
    }

    LazyColumn(Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp,
            bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("بازگشت", "Back")) }
                Text(t("تنظیمات", "Settings"), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                FilledTonalButton(onClick = onHelp) {
                    Icon(Icons.Rounded.HelpOutline, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("راهنما", "Guide"))
                }
            }
        }
        item { AccountCard() }

        item {
            SettingsCard(t("سلامت اعلان‌ها", "Notification health"), Icons.Rounded.HealthAndSafety,
                summary = when {
                    !allCriticalGranted(context) -> t("چند مورد ضروری نیاز به توجه دارد", "Some essentials need attention")
                    !extrasGranted(context) -> t("ضروری‌ها آماده است ✓ • چند گزینهٔ اختیاری مانده", "Essentials ready ✓ • a few optional items left")
                    else -> t("همه‌چیز آماده است ✓", "All set ✓")
                },
                collapsible = true, startExpanded = !allCriticalGranted(context)) {
                Text(if (allCriticalGranted(context)) t("همه‌چیز آماده است؛ یادآوری‌ها سر وقت و با صدا می‌رسند ✓", "All set — reminders arrive on time and with sound ✓")
                    else t("موارد قرمز را درست کن تا هیچ یادآوری‌ای جا نماند.", "Fix the red items so no reminder is missed."),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Label(t("ضروری", "Essential"))
                PermissionChecklist(tick, onChanged = onPermissionChanged, group = PermGroup.ESSENTIAL)
                HorizontalDivider()
                Label(t("برای زنگ‌ها و اطمینان بیشتر (اختیاری)", "For alarms and extra reliability (optional)"))
                Text(t("اگر از «زنگ تمام‌صفحه» استفاده می‌کنی یا یادآوری‌ها گاهی دیر می‌رسند، این‌ها را هم فعال کن.",
                    "Enable these if you use full-screen alarms or reminders sometimes arrive late."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                PermissionChecklist(tick, onChanged = onPermissionChanged, group = PermGroup.EXTRA)
                if (Phone.isXiaomi) {
                    HorizontalDivider()
                    Label(t("مخصوص گوشی‌های شیائومی", "Xiaomi phones"))
                    Text(t("شیائومی برنامه‌ها را در پس‌زمینه سخت‌گیرانه می‌بندد؛ اگر یادآوری نرسید، این‌ها را هم بررسی کن.",
                        "Xiaomi closes background apps aggressively; check these if a reminder doesn't arrive."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    PermissionChecklist(tick, onChanged = onPermissionChanged, group = PermGroup.DEVICE)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { Notifier.showTest(context) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.NotificationsActive, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(t("اعلان آزمایشی", "Test notification"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalButton(onClick = {
                        Scheduler.scheduleTest(context, 10_000L, alarm = true)
                        Toast.makeText(context, t("گوشی را قفل کن؛ ۱۰ ثانیهٔ دیگر زنگ تمام‌صفحه می‌خورد.", "Lock the phone; a full-screen alarm rings in 10 seconds."),
                            Toast.LENGTH_LONG).show()
                    }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Alarm, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(t("آزمون زنگ", "Test alarm"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                OutlinedButton(onClick = {
                    Scheduler.scheduleTest(context, 60_000L, alarm = false)
                    Toast.makeText(context, t("برنامه را کامل ببند؛ یک دقیقهٔ دیگر اعلان می‌رسد.", "Close the app completely; a notification arrives in one minute."),
                        Toast.LENGTH_LONG).show()
                }, modifier = Modifier.fillMaxWidth()) { Text(t("آزمون اعلان در پس‌زمینه (۱ دقیقه بعد)", "Background test (in 1 minute)")) }
            }
        }

        item {
            SettingsCard(t("صدا و لرزش", "Sound & vibration"), Icons.Rounded.MusicNote,
                summary = t("صدای یادآوری، زنگ و لرزش", "Reminder sound, alarm and vibration"), collapsible = true) {
                @Suppress("UNUSED_VARIABLE") val readSound = soundTick
                SoundRow(t("صدای یادآوری", "Reminder sound"), AlertSound.soundName(context, alarm = false),
                    onPick = { pickSound(false) }, onPreview = { AlertSound.playOnce(context, alarm = false) })
                SoundRow(t("صدای زنگ تمام‌صفحه", "Alarm sound"), AlertSound.soundName(context, alarm = true),
                    onPick = { pickSound(true) }, onPreview = { AlertSound.playOnce(context, alarm = true) })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("لرزش", "Vibration"), Modifier.weight(1f))
                    Switch(vibrate, { vibrate = it; Prefs.setVibrate(context, it) })
                }
                Text(t("صدای یادآوری‌های معمولی از بلندی «اعلان» و زنگ تمام‌صفحه از بلندی «زنگ هشدار» گوشی پخش می‌شود. زنگ تمام‌صفحه در حالت بی‌صدا هم پخش می‌شود.",
                    "Regular reminders use the notification volume; alarms use the alarm volume and ring even in silent mode."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        item {
            SettingsCard(t("ظاهر و زبان", "Appearance"), Icons.Rounded.Palette,
                summary = t("زبان، تقویم، حالت روشن/تیره و تم", "Language, calendar, light/dark and theme"), collapsible = true) {
                Label(t("زبان", "Language"))
                Segmented(listOf(AppLanguage.FA to "فارسی", AppLanguage.EN to "English"), AppDisplay.language) {
                    AppDisplay.language = it; Prefs.setLanguage(context, it)
                    Notifier.ensureChannels(context); WidgetUpdater.update(context)
                }
                Label(t("تقویم", "Calendar"))
                Segmented(listOf(CalendarSystem.PERSIAN to t("شمسی", "Persian"), CalendarSystem.GREGORIAN to t("میلادی", "Gregorian")), AppDisplay.calendar) {
                    AppDisplay.calendar = it; Prefs.setCalendar(context, it); WidgetUpdater.update(context)
                }
                var hijriAdj by remember { mutableIntStateOf(Prefs.hijriAdjust(context)) }
                Label(t("تصحیح تاریخ قمری", "Hijri date correction"))
                Segmented(listOf(-1 to t("۱ روز عقب", "-1 day"), 0 to t("بدون تغییر", "None"), 1 to t("۱ روز جلو", "+1 day")), hijriAdj) {
                    hijriAdj = it; Prefs.setHijriAdjust(context, it)
                    val app = context.applicationContext
                    Thread { Repo.realignHijri(app); WidgetUpdater.update(app) }.start()
                }
                Text(t("تقویم قمری محاسبه می‌شود و ممکن است با رؤیت هلال یک روز فرق کند. امروز: ", "The Hijri calendar is calculated and can differ by a day from moon sighting. Today: ") +
                    Dates.formatDate(java.time.LocalDate.now(), CalendarSystem.HIJRI, AppDisplay.language),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Label(t("روشن یا تیره", "Light or dark"))
                Segmented(listOf(ThemeMode.SYSTEM to t("خودکار", "System"), ThemeMode.LIGHT to t("روشن", "Light"), ThemeMode.DARK to t("تیره", "Dark")),
                    AppDisplay.theme) { AppDisplay.theme = it; Prefs.setTheme(context, it) }
                Label(t("تم", "Theme style"))
                ThemePicker(AppDisplay.color) { AppDisplay.color = it; Prefs.setThemeColor(context, it); WidgetUpdater.update(context) }
                if (themeSpec(AppDisplay.color).adminOnly) Text(t("👑 «سلطنتی» فقط برای مدیر است: بنفش شب با طلایی و برقی که روی صفحه می‌دود.",
                    "👑 “Royal” is for the admin only: night purple with gold and a running shine."), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary)
                else if (themeSpec(AppDisplay.color).alwaysDark) Text(t("«نیمه‌شب» همیشه تیره است (مناسب صفحه‌های OLED).",
                    "“Midnight” is always dark (made for OLED screens)."), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        item {
            SettingsCard(t("پیش‌فرض‌های یادآوری", "Reminder defaults"), Icons.Rounded.Tune,
                summary = t("تعویق، نوع یادآوری، زودتر و مدت زنگ", "Snooze, alert type, advance notice, ring time"), collapsible = true) {
                Label(t("مدت تعویق", "Snooze length"))
                ChoiceChips(listOf(5, 10, 15, 30, 60), snooze, ::leadLabel, { snooze = it; Prefs.setSnoozeMinutes(context, it) })
                Label(t("نحوهٔ یادآوری پیش‌فرض", "Default alert"))
                Segmented(listOf(AlertStyle.NOTIFICATION to t("اعلان", "Notification"), AlertStyle.ALARM to t("زنگ تمام‌صفحه", "Alarm")), defaultAlert) {
                    defaultAlert = it; Prefs.setDefaultAlert(context, it)
                }
                Label(t("یادآوری زودتر پیش‌فرض", "Default advance notice"))
                ChoiceChips(listOf(0, 5, 15, 30, 60), defaultLead, ::leadLabel, { defaultLead = it; Prefs.setDefaultLead(context, it) })
                Label(t("مدت زنگ هشدار", "Alarm ring duration"))
                ChoiceChips(listOf(1, 3, 5, 10), ring, ::leadLabel, { ring = it; Prefs.setRingMinutes(context, it) })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t("حالت حداکثر دقت", "Maximum reliability"))
                        Text(t("زمان‌بندی مانند ساعت زنگ‌دار تا سیستم یادآوری را عقب نیندازد (آیکن ساعت در نوار وضعیت دیده می‌شود).",
                            "Schedules like an alarm clock so Android never delays it (shows an alarm icon in the status bar)."),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(reliable, {
                        reliable = it; Prefs.setReliableMode(context, it)
                        scope.launch(Dispatchers.IO) { Scheduler.rescheduleAll(context) }
                    })
                }
            }
        }

        item { CategoriesCard() }

        item {
            SettingsCard(t("اشتراک‌گذاری یادآوری‌ها", "Share reminders"), Icons.Rounded.Inventory2,
                summary = t("فرستادن و وارد کردن پک یادآوری", "Send and import reminder packs"), collapsible = true) {
                Text(t("چند یادآوری (مثلاً تولدهای خانواده) را در یک «پک» بفرست تا دیگران با یک لمس به یادیمو خودشان اضافه کنند.",
                    "Send a few reminders (e.g. family birthdays) as a pack others can add to their Yadimo with one tap."),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onPackExport, Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("ساخت پک", "Make pack"))
                    }
                    OutlinedButton(onClick = { packPicker.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }, Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("وارد کردن پک", "Import pack"))
                    }
                }
            }
        }

        item { PluginsHeader() }
        item { NotesPluginCard() }
        item { FinanceToggleCard() }
        item { GroupsToggleCard() }
        item { RelationsPluginCard() }
        item { MedsPluginCard() }
        item { ScreenTimePluginCard() }
        if (Places.labs(context)) item { PlacesPluginCard() }
        item { GamePluginCard() }
        item { AiCard() }

        item {
            // The hidden settings exist only for the admin account; for everyone else the icon is just an icon.
            val admin = Account.profile.collectAsState().value?.admin == true
            SettingsCard(t("پشتیبان‌گیری", "Backup"), Icons.Rounded.Backup, onIconHold = if (admin) ({ hidden = true }) else null,
                summary = t("${n(count)} یادآوری • همگام‌سازی ابری و فایل پشتیبان", "$count reminders • cloud sync and backup files"), collapsible = true) {
                CloudSyncSection()
                Text(t("${n(count)} یادآوری روی این گوشی ذخیره است. نسخه‌های جدید را روی همین نصب کن تا اطلاعات بماند. یادیمو بعد از هر تغییر یک نسخهٔ پشتیبان خودکار در پوشهٔ Download/Yadar می‌گذارد که با حذف برنامه هم پاک نمی‌شود؛ با «بازیابی» برش گردان. کلید هوش مصنوعی داخل پشتیبان نیست.",
                    "$count reminders on this phone. Install new versions over this one to keep your data. Yadimo also saves an automatic backup to Download/Yadar after every change, which survives uninstalling; bring it back with Restore. Your AI key is not included."),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { exportPicker.launch("yadar-backup.json") }, Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Upload, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("گرفتن نسخه", "Export"))
                    }
                    OutlinedButton(onClick = { importPicker.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }, Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("بازیابی", "Restore"))
                    }
                }
            }
        }

        item { UpdateSettingsRow() }
        item {
            val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""
            Text(t("یادیمو نسخهٔ ${n(version)}", "Yadimo $version"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(8.dp))
        }
    }
    if (hidden) androidx.compose.ui.window.Dialog(onDismissRequest = { hidden = false },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { hidden = false }) { Icon(Icons.Rounded.Close, t("بستن", "Close")) }
                    Text(t("تنظیمات پنهان", "Hidden settings"), style = MaterialTheme.typography.titleLarge)
                }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 48.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    item { AnnounceCard() }
                    item { LabsCard() }
                    item { AiCard(advancedUnlocked = true) }
                }
            }
        }
    }
}

/**
 * Cloud sync: a switch for signed-in users. Off, everything stays only on this phone (as before); on, an encrypted
 * copy is kept on the Yadimo server and a new phone gets it back by signing in.
 */
@Composable
private fun CloudSyncSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val profile by Account.profile.collectAsState()
    var on by remember(profile) { mutableStateOf(CloudSync.on(context)) }
    var confirmWipe by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(on, tick) { while (on) { kotlinx.coroutines.delay(3000); tick++ } }
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CloudSync, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                Spacer(Modifier.width(8.dp))
                Text(t("همگام‌سازی ابری", "Cloud sync"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer)
                Switch(on, {
                    if (profile == null) { Account.loginRequested.value = true; return@Switch }
                    on = it; CloudSync.setOn(context, it)
                })
            }
            Text(if (on) t("یادآوری‌ها، یادداشت‌ها و دسته‌هایت رمزنگاری‌شده روی سرور یادیمو هم نگه داشته می‌شود. روی گوشی جدید فقط وارد همین حساب شو و این را روشن کن تا همه‌چیز برگردد؛ روی دو گوشی هم با هم هماهنگ می‌ماند.",
                    "Your reminders, notes and categories are also kept, encrypted, on the Yadimo server. On a new phone just sign in and turn this on to get everything back; two phones stay in step.")
                else t("خاموش است: اطلاعاتت فقط روی همین گوشی است. با روشن کردنش (باید وارد حساب باشی) یک نسخهٔ رمزنگاری‌شده روی سرور یادیمو نگه داشته می‌شود تا با عوض شدن گوشی از دست نرود.",
                    "Off: your data is only on this phone. Turn it on (signed in) to keep an encrypted copy on the Yadimo server so a new phone gets it back."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
            if (on) {
                @Suppress("UNUSED_VARIABLE") val read = tick
                val last = CloudSync.lastSync(context)
                val err = CloudSync.lastError(context)
                if (err.isNotBlank()) ErrorBlock(Errors.explainText(err, t("آخرین همگام‌سازی انجام نشد", "The last sync failed")), MaterialTheme.colorScheme.onSecondaryContainer)
                else Text(when {
                    last > 0 -> t("آخرین همگام‌سازی: ", "Last synced: ") + Dates.formatDateTime(last, java.time.ZoneId.systemDefault(), AppDisplay.calendar, AppDisplay.language, withYear = false)
                    else -> t("در حال همگام‌سازی…", "Syncing…")
                }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { CloudSync.soon(context, 0) }) { Text(t("الان همگام کن", "Sync now")) }
                    TextButton(onClick = { confirmWipe = true }) { Text(t("پاک کردن نسخهٔ ابری", "Delete cloud copy")) }
                }
            }
        }
    }
    if (confirmWipe) AlertDialog(onDismissRequest = { confirmWipe = false },
        title = { Text(t("نسخهٔ ابری پاک شود؟", "Delete the cloud copy?")) },
        text = { Text(t("همه‌چیز روی این گوشی می‌ماند؛ فقط نسخهٔ روی سرور پاک و همگام‌سازی خاموش می‌شود.", "Everything stays on this phone; only the server copy is deleted and sync turns off.")) },
        confirmButton = { TextButton(onClick = {
            confirmWipe = false
            scope.launch {
                runCatching { kotlinx.coroutines.withContext(Dispatchers.IO) { CloudSync.wipe(context) } }
                    .onSuccess { on = false; Toast.makeText(context, t("نسخهٔ ابری پاک شد", "Cloud copy deleted"), Toast.LENGTH_SHORT).show() }
                    .onFailure { Errors.show(it, t("نسخهٔ ابری پاک نشد", "The cloud copy was not deleted")) }
            }
        }) { Text(t("پاک کن", "Delete")) } },
        dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text(t("انصراف", "Cancel")) } })
}

/** Turn money (income and expense) on or off; it starts off. */
@Composable
private fun FinanceToggleCard() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(Plugins.enabled(context, Plugin.FINANCE)) }
    SettingsCard(t("دخل و خرج", "Money"), Icons.Rounded.Toll,
        summary = t("ثبت با صدا یا دستی، دسته‌ها و گزارش ماهانه", "By voice or by hand, categories and a monthly report"), collapsible = true, startExpanded = on) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t("دخل و خرج روشن باشد", "Turn on money tracking"), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(on, { on = it; Plugins.setEnabled(context, Plugin.FINANCE, it) })
        }
        Text(t("با روشن کردنش، بالای صفحهٔ خانه دکمهٔ 💰 می‌آید. به دستیار بگو «۲۵۷ هزار اسنپ دادم از میدان آزادی تا ونک» یا «۱۰۰ تومن نان و ۳۰۰ تومن میوه خریدم» یا «حقوق گرفتم ۲۰ میلیون»؛ کارتی با مبلغ و دسته می‌بیند و چند ثانیه وقت داری اصلاحش کنی، بعد خودش ثبت می‌شود. در دکمهٔ 💰 هم می‌توانی دستی وارد کنی، گزارش ماهانه ببینی و خروجی CSV بگیری.\n\nعددی که بدون واحد گفته شود هزار تومان حساب می‌شود (صد تومن = ۱۰۰٬۰۰۰ تومان). ثبت با صدا مثل بقیهٔ کارهای دستیار نیاز به حساب و توکن دارد؛ ثبت دستی رایگان است و بی‌اینترنت کار می‌کند. اطلاعات مالی مثل یادآوری‌ها روی گوشی می‌ماند (و اگر همگام‌سازی ابری را روشن کرده باشی، رمزنگاری‌شده روی سرور هم هست) و به گروه‌ها نمی‌رود.",
            "Turning it on adds a 💰 button at the top of Home. Tell the assistant “I paid 257 thousand for a taxi from A to B”, “100 thousand for bread and 300 thousand for fruit” or “I got my 20 million salary”; you see a card with the amount and category, have a few seconds to correct it, then it saves itself. The 💰 button also lets you enter by hand, see a monthly report and export CSV.\n\nA number said without a unit counts as thousands of toman (“100 toman” = 100,000). Voice entry needs an account and tokens like the rest of the assistant; manual entry is free and works offline. Money data stays on the phone like your reminders (and encrypted on the server if you turn on cloud sync) and never goes to groups."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (on) { HorizontalDivider(); FinanceCategoriesEditor() }
    }
}

/** Turn groups (shared reminders with family and friends) on or off; they start off. */
@Composable
private fun GroupsToggleCard() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(Groups.enabled(context)) }
    val profile by Account.profile.collectAsState()
    SettingsCard(t("گروه‌ها", "Groups"), Icons.Rounded.Groups,
        summary = t("یادآوری مشترک با خانواده و دوستان", "Shared reminders with family and friends"), collapsible = true, startExpanded = on) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t("گروه‌ها روشن باشد", "Turn on groups"), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(on, { on = it; Plugins.setEnabled(context, Plugin.GROUPS, it) })
        }
        Text(t("با روشن کردنش، بالای صفحهٔ خانه دکمهٔ 👥 می‌آید: گروه بساز (مثلاً «خانواده»)، دیگران را با نام کاربری دعوت کن و یادآوری مشترک داشته باشید: قبض‌ها، خرید، داروی مامان… هر یادآوری می‌تواند برای همه یا فقط یک نفر باشد. خاموش بماند، چیزی در برنامه عوض نمی‌شود.",
            "Turning it on adds a 👥 button at the top of the home screen: make a group (e.g. “Family”), invite people by username and share reminders: bills, shopping, mum's pills… each for everyone or just one person. Left off, nothing in the app changes."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (on && profile == null) Text(t("برای استفاده باید وارد حسابت شوی.", "You need to be signed in to use groups."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        else if (on && profile?.username.isNullOrBlank()) Text(t("یک نام کاربری هم لازم داری؛ از «پروفایل» انتخابش کن.", "You also need a username; pick one on your Profile."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun AiCard(advancedUnlocked: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ai = remember { AiSettings(context) }
    var hasKey by remember { mutableStateOf(ai.hasKey()) }
    var keyText by remember { mutableStateOf("") }
    var useAi by remember { mutableStateOf(Prefs.useAi(context)) }
    var model by remember { mutableStateOf(ai.model) }
    var audioModel by remember { mutableStateOf(ai.audioModel) }
    var pickingAudio by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf<List<OpenRouter.Model>>(emptyList()) }
    var picking by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var freeOnly by remember { mutableStateOf(false) }

    val account by Account.profile.collectAsState()
    var personal by remember { mutableStateOf(ai.personal) }
    var advanced by rememberSaveable { mutableStateOf(advancedUnlocked) }
    var baseUrl by remember { mutableStateOf(ai.baseUrl) }
    var server by remember { mutableStateOf(Account.server(context)) }

    SettingsCard(t("دستیار هوشمند", "Smart assistant"), Icons.Rounded.AutoAwesome,
        summary = t("دستیار برای ثبت سریع", "Assistant for quick add"), collapsible = !advancedUnlocked) {
        Text(t("ثبت سریع بدون اینترنت هم جمله‌های فارسی و انگلیسی را می‌فهمد. با ورود به حساب، دستیار یادیمو فعال می‌شود: با صدا یا متن یادآوری بساز، ویرایش کن، حذف کن، «انجام شد» بزن یا بپرس «این هفته چی دارم؟».",
            "Quick add works offline. Sign in to use the Yadimo assistant: create, edit, delete and complete reminders by voice or text, and ask “what do I have this week?”."),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t("دستیار هوشمند برای متن ثبت سریع", "Use the assistant for typed quick add"), Modifier.weight(1f))
            Switch(useAi && account != null, { useAi = it; Prefs.setUseAi(context, it) }, enabled = account != null)
        }
        // Own-key and server options live only in the hidden menu (hold the backup icon for 3 seconds).
        if (advanced) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t("از هوش مصنوعی خودم استفاده کن", "Use my own AI"))
                    Text(t("با کلید خودت (OpenRouter، اول‌ای‌آی، لیارا…) مستقیم وصل می‌شود و توکن یادیمو مصرف نمی‌کند. ورود به حساب همچنان لازم است.",
                        "Connects directly with your own key (OpenRouter, AvalAI, Liara…) and uses no Yadimo tokens. You still need to sign in."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(8.dp))
                Switch(personal, { personal = it; ai.personal = it })
            }
        }
        if (advanced && personal) {
            Text(t("سرویس", "Provider"), style = MaterialTheme.typography.labelLarge)
            val presets = listOf(OPENROUTER_URL to "OpenRouter", AVALAI_URL to t("اول‌ای‌آی", "AvalAI"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { (url, label) ->
                    FilterChip(baseUrl == url, { baseUrl = url; ai.baseUrl = url }, { Text(label) })
                }
                FilterChip(presets.none { it.first == baseUrl }, { if (presets.any { it.first == baseUrl }) baseUrl = "" }, { Text(t("سفارشی", "Custom")) })
            }
            if (presets.none { it.first == baseUrl }) OutlinedTextField(baseUrl, { baseUrl = it; ai.baseUrl = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(t("آدرس API (سازگار با OpenAI)", "API address (OpenAI-compatible)")) },
                placeholder = { Text("https://…/v1") }, shape = RoundedCornerShape(14.dp))
        OutlinedTextField(keyText, { keyText = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(if (hasKey) t("کلید ذخیره شده • برای تغییر وارد کن", "Key saved • type to replace") else t("کلید API", "API key")) },
            visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                if (keyText.isNotBlank()) { ai.saveKey(keyText); keyText = ""; hasKey = true }
                Toast.makeText(context, t("ذخیره شد", "Saved"), Toast.LENGTH_SHORT).show()
            }) { Text(t("ذخیرهٔ کلید", "Save key")) }
            if (hasKey) TextButton(onClick = { ai.saveKey(""); hasKey = false }) { Text(t("حذف کلید", "Remove key")) }
        }
        if (hasKey) {
            var testing by remember { mutableStateOf(false) }
            var testResult by remember { mutableStateOf("") }
            OutlinedButton(onClick = {
                testing = true; testResult = ""
                scope.launch {
                    testResult = try { OpenRouter(context).testKey() } catch (e: Exception) { "✗ " + (e.message ?: "") }
                    testing = false
                }
            }, enabled = !testing, modifier = Modifier.fillMaxWidth()) {
                if (testing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(t("آزمایش کلید", "Test key"))
            }
            if (testResult.isNotBlank()) Text(testResult, style = MaterialTheme.typography.bodySmall,
                color = if (testResult.startsWith("✗")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary)
        }
        fun load(audio: Boolean) {
            pickingAudio = audio; picking = true; loading = true; models = emptyList(); search = ""
            scope.launch {
                try { models = OpenRouter(context).models(transcription = audio) }
                catch (e: Exception) { Errors.show(e, t("فهرست مدل‌ها گرفته نشد", "Could not load the models")); picking = false }
                finally { loading = false }
            }
        }
        OutlinedButton(onClick = { load(false) }, enabled = hasKey, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                Text(t("مدل فهم متن", "Text model"))
                Text(model, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (hasKey && isSlowModel(model)) Text(t("این مدل کند است (مدل‌های رایگان یا «فکرکننده» ممکن است تا چند دقیقه طول بکشند). برای پاسخ سریع یکی از مدل‌های پیشنهادی را انتخاب کن.",
            "This model is slow (free or “thinking” models can take minutes). Pick a recommended model for quick answers."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        OutlinedButton(onClick = { load(true) }, enabled = hasKey, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                Text(t("مدل تبدیل صدا", "Voice model"))
                Text(audioModel, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        }
        if (advanced) {
            HorizontalDivider()
            // Mainly for testing a new server before the app ships with its final address.
            OutlinedTextField(server, { server = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(t("آدرس سرور یادیمو", "Yadimo server address")) }, shape = RoundedCornerShape(14.dp),
                trailingIcon = { TextButton(onClick = { Account.setServer(context, server); server = Account.server(context)
                    Toast.makeText(context, t("ذخیره شد", "Saved"), Toast.LENGTH_SHORT).show() }) { Text(t("ذخیره", "Save")) } })
        }
    }
    if (picking) AlertDialog(onDismissRequest = { picking = false }, title = { Text(t("انتخاب مدل", "Choose model")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text(t("جست‌وجو", "Search")) })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(freeOnly, { freeOnly = it }); Text(t("فقط رایگان", "Free only"))
                }
                if (pickingAudio) {
                    Text(t("پیشنهادی برای فارسی:", "Recommended:"), style = MaterialTheme.typography.labelLarge)
                    RECOMMENDED_AUDIO_MODELS.forEach { id ->
                        FilterChip(audioModel == id, { audioModel = id; ai.audioModel = id; picking = false }, { Text(id) })
                    }
                    HorizontalDivider()
                } else {
                    Text(t("پیشنهادی (سریع):", "Recommended (fast):"), style = MaterialTheme.typography.labelLarge)
                    RECOMMENDED_TEXT_MODELS.forEach { id ->
                        FilterChip(model == id, { model = id; ai.model = id; picking = false }, { Text(id) })
                    }
                    HorizontalDivider()
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                val shown = models.filter { (!freeOnly || it.free) && (search.isBlank() || it.name.contains(search, true) || it.id.contains(search, true)) }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(shown, key = { it.id }) { m ->
                        ListItem(headlineContent = { Text(m.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(m.id + if (m.free) t(" • رایگان", " • free") else "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            trailingContent = { if (m.id == (if (pickingAudio) audioModel else model)) Icon(Icons.Rounded.Check, null) },
                            modifier = Modifier.clickable {
                                if (pickingAudio) { audioModel = m.id; ai.audioModel = m.id } else { model = m.id; ai.model = m.id }
                                picking = false
                            })
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { picking = false }) { Text(t("بستن", "Close")) } })
}

@Composable
private fun SoundRow(label: String, value: String, onPick: () -> Unit, onPreview: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f).clickable(onClick = onPick).padding(vertical = 4.dp)) {
            Text(label)
            Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onPreview) { Icon(Icons.Rounded.PlayArrow, t("پخش", "Play")) }
        TextButton(onClick = onPick) { Text(t("تغییر", "Change")) }
    }
}

@Composable
private fun Label(text: String) = SettingLabel(text)

@Composable
fun SettingLabel(text: String) = Text(text, style = MaterialTheme.typography.labelLarge)

@Composable
private fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) = SettingSegmented(options, selected, onSelect)

@Composable
fun <T> SettingSegmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (value, label) ->
            SegmentedButton(selected == value, { onSelect(value) }, SegmentedButtonDefaults.itemShape(i, options.size)) {
                Text(label, maxLines = 1)
            }
        }
    }
}


/** Theme cards: each shows the theme's own background, card and header gradient. */
@Composable
private fun ThemePicker(selected: ThemeColor, onSelect: (ThemeColor) -> Unit) {
    val dark = isDarkTheme()
    val admin = Account.profile.collectAsState().value?.admin == true
    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(themes.filter { !it.adminOnly || admin || it.id == selected }, key = { it.id.name }) { spec ->
            val scheme = appColors(dark || spec.alwaysDark, spec.id)
            val isSelected = spec.id == selected
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(width = 86.dp, height = 116.dp).clip(RoundedCornerShape(spec.corner.dp * 0.7f))
                    .background(scheme.background)
                    .border(if (isSelected) 3.dp else 1.dp, if (isSelected) scheme.primary else scheme.outlineVariant, RoundedCornerShape(spec.corner.dp * 0.7f))
                    .clickable { onSelect(spec.id) }.padding(7.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(Modifier.fillMaxWidth().height(30.dp).clip(RoundedCornerShape(spec.corner.dp * 0.4f))
                            .background(androidx.compose.ui.graphics.Brush.linearGradient(spec.hero.map { Color(it) })))
                        repeat(3) { i ->
                            Row(Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(spec.corner.dp * 0.3f)).background(scheme.surfaceContainerLow)
                                .padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(6.dp).clip(CircleShape).background(listOf(scheme.primary, scheme.secondary, scheme.tertiary)[i]))
                                Spacer(Modifier.width(4.dp))
                                Box(Modifier.fillMaxWidth(0.7f).height(3.dp).clip(CircleShape).background(scheme.onSurfaceVariant.copy(alpha = 0.4f)))
                            }
                        }
                    }
                    if (isSelected) Icon(Icons.Rounded.CheckCircle, null, tint = scheme.primary,
                        modifier = Modifier.align(Alignment.BottomEnd).size(18.dp))
                }
                Spacer(Modifier.height(4.dp))
                Text(if (AppDisplay.language == AppLanguage.FA) spec.fa else spec.en, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
