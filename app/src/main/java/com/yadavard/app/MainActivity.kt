@file:OptIn(ExperimentalMaterial3Api::class)

package com.yadavard.app

import android.Manifest
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home as OutlinedHome
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private val command = mutableStateOf<Intent?>(null)
    private val onboarded = mutableStateOf(true)
    private val askRating = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AppDisplay.load(this)
        Notifier.ensureChannels(this)
        onboarded.value = Prefs.onboarded(this)
        if (onboarded.value) {
            Engagement.noteLaunch(this)
            // Only on a fresh start, so it appears the next time the user comes back, not in the middle of work.
            if (savedInstanceState == null) askRating.value = Engagement.shouldAskRating(this)
            lifecycleScope.launch { Engagement.sendStats(this@MainActivity) }
        }
        command.value = intent?.takeIf { it.action != Intent.ACTION_MAIN }
        setContent {
            YadarTheme {
                CompositionLocalProvider(LocalLayoutDirection provides
                    if (AppDisplay.language == AppLanguage.FA) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    if (onboarded.value) {
                        AppRoot(command.value) { command.value = null }
                        if (askRating.value) RatingDialog { askRating.value = false }
                    }
                    else OnboardingScreen { Prefs.setOnboarded(this); onboarded.value = true }
                }
            }
        }
    }

    /** Back from Bazaar's sign-in page (or reopened meanwhile): finish the login if it is ready. */
    private fun claimBazaarLogin() {
        if (!Account.bazaarPending(this)) return
        lifecycleScope.launch {
            runCatching { Account.claimBazaar(this@MainActivity) }.onSuccess { done ->
                if (done) {
                    Account.loginRequested.value = false
                    Toast.makeText(this@MainActivity, t("وارد شدی؛ خوش آمدی!", "Signed in, welcome!"), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        claimBazaarLogin()
        AppUpdate.check(this)
        YadimoTalk.schedule(this)
        Announce.schedule(this)
        Relations.schedule(this)
        Meds.schedule(this)
        Places.ensureService(this)
        ScreenTime.ensureService(this)
        lifecycleScope.launch { Announce.check(this@MainActivity, inApp = true) }
        // If an alarm is still ringing, always give the user its screen so it can be stopped.
        val ringing = AlertService.ringingId()
        if (ringing != 0L) runCatching {
            startActivity(Intent(this, AlarmActivity::class.java).setData(android.net.Uri.parse("yadar://alarm-screen/$ringing"))
                .putExtra(Notifier.EXTRA_ID, ringing).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.data?.host == "bazaar-login") { claimBazaarLogin(); return }
        setIntent(intent)
        command.value = intent
    }
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val _items = MutableStateFlow<List<Reminder>>(emptyList())
    val items: StateFlow<List<Reminder>> = _items
    private val _notes = MutableStateFlow<List<Note>>(emptyList())
    val notes: StateFlow<List<Note>> = _notes
    private val _now = MutableStateFlow(System.currentTimeMillis())
    val now: StateFlow<Long> = _now
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded
    private val context get() = getApplication<Application>()

    init {
        viewModelScope.launch { Repo.changes.collect { reload() } }
        viewModelScope.launch {
            while (true) {
                // Tick on the minute so relative times and overdue states stay fresh.
                delay(60_000L - System.currentTimeMillis() % 60_000L + 50)
                _now.value = System.currentTimeMillis()
            }
        }
        Account.load(context)
        // Yadimo's owned parts and look follow the account: fetched at start and right after signing in.
        viewModelScope.launch {
            Account.profile.map { it?.id }.distinctUntilChanged().collect { id ->
                if (!id.isNullOrBlank()) { YadimoShop.sync(context); withContext(Dispatchers.IO) { Game.sync(context) } }
            }
        }
        viewModelScope.launch {
            Account.refresh(context)
            // Tokens paid for on Bazaar but never added (app closed or offline during the purchase).
            Account.profile.value?.id?.let { id ->
                Billing.recover(context, id) { info ->
                    viewModelScope.launch {
                        runCatching { Billing.redeem(context, info) }
                    }
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            Scheduler.rescheduleAll(context)
            WidgetUpdater.update(context)
        }
    }

    private suspend fun reload() {
        _items.value = withContext(Dispatchers.IO) { Repo.all(context) }
        _notes.value = withContext(Dispatchers.IO) { Repo.notes(context) }
        withContext(Dispatchers.IO) { runCatching { Game.refresh(context) } }
        _now.value = System.currentTimeMillis()
        _loaded.value = true
    }

    fun refresh() { viewModelScope.launch { reload() } }

    // One writer thread keeps user actions in order (for example "done" followed by "undo").
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private fun io(block: () -> Unit) { viewModelScope.launch(writer) { block() } }
    // a group's reminders go to the group too
    fun save(r: Reminder, done: (Reminder) -> Unit = {}) = viewModelScope.launch {
        val saved = withContext(writer) { if (r.inGroup) Groups.saveItem(context, r) else Repo.save(context, r) }
        done(saved)
    }
    fun delete(r: Reminder) = io { if (r.inGroup) Groups.deleteItem(context, r) else Repo.delete(context, r) }
    fun complete(r: Reminder) = io { Repo.complete(context, r.id) }
    fun snooze(r: Reminder, minutes: Int) = io { Repo.snooze(context, r.id, minutes) }
    fun skip(r: Reminder) = io { Repo.skip(context, r.id) }
    fun miss(r: Reminder) = io { Repo.miss(context, r.id) }
    /** Undo of "done" / "not done": the earlier state comes back and the recorded outcome is forgotten. */
    fun undoOutcome(r: Reminder) = io { Repo.undoOutcome(context, r) }
    fun reopen(r: Reminder) = io { Repo.reopen(context, r.id) }
    fun saveNote(n: Note) = io { Repo.saveNote(context, n) }
    fun deleteNote(n: Note) = io { Repo.deleteNote(context, n.id) }
    /** Restores an exact earlier state, used by "Undo". */
    fun restore(r: Reminder) = io { if (r.inGroup) Groups.saveItem(context, r) else Repo.save(context, r) }
}

/**
 * The screens. The bar has Today, Calendar, the microphone, Tools and Me; NOTES opens from Tools, STATS and SETTINGS
 * from Me.
 */
enum class Tab { HOME, CALENDAR, TOOLS, NOTES, STATS, PROFILE, SETTINGS }

/** What the editor is opened with: an existing reminder or a pre-filled draft for a new one. */
data class EditorRequest(val original: Reminder?, val draft: Reminder?, val key: Long = System.nanoTime())

@Composable
fun AppRoot(command: Intent?, consumed: () -> Unit) {
    val context = LocalContext.current
    val vm: AppViewModel = viewModel()
    val items by vm.items.collectAsState()
    val notes by vm.notes.collectAsState()
    // null = closed; a Note with id 0 = new note.
    var noteEditor by remember { mutableStateOf<Note?>(null) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    val now by vm.now.collectAsState()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var editor by remember { mutableStateOf<EditorRequest?>(null) }
    var calendarDay by remember { mutableStateOf(LocalDate.now()) }
    var quickText by rememberSaveable { mutableStateOf("") }
    var permissionTick by remember { mutableIntStateOf(0) }
    var packExport by remember { mutableStateOf<Set<Long>?>(null) }
    var packImport by remember { mutableStateOf<Packs.Pack?>(null) }

    var showGroups by rememberSaveable { mutableStateOf(false) }
    var showFinance by rememberSaveable { mutableStateOf(false) }
    var showRelations by rememberSaveable { mutableStateOf(false) }
    var showMeds by rememberSaveable { mutableStateOf(false) }
    var showScreen by rememberSaveable { mutableStateOf(false) }
    var showPlaces by rememberSaveable { mutableStateOf(false) }
    // an entry the assistant proposed, to correct in the money screen
    var financeDraft by remember { mutableStateOf<Txn?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        permissionTick++; vm.refresh()
        // the cloud copy and the groups catch up whenever the app is opened
        CloudSync.soon(context, 2); Groups.load(context); Groups.soon(context, 1); SyncWork.ensure(context)
    }

    var capturing by remember { mutableStateOf(false) }
    val session by AssistantSession.state.collectAsState()
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!text.isNullOrBlank()) { quickText = text; tab = Tab.HOME }
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) capturing = true
        else Toast.makeText(context, t("برای ضبط صدا، اجازهٔ میکروفون لازم است.", "Microphone permission is needed to record."), Toast.LENGTH_LONG).show()
    }
    var voiceChoice by remember { mutableStateOf(false) }
    val loginRequested by Account.loginRequested.collectAsState()
    val bazaarSignIn = rememberBazaarSignIn()
    fun dictate() {
        try { speech.launch(speechIntent(context)) } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, t("تشخیص گفتار در دسترس نیست. اپ Google را نصب کن یا برای دستیار هوشمند وارد حسابت شو.",
                "Speech recognition is not available. Install the Google app or sign in to use the smart assistant."), Toast.LENGTH_LONG).show()
        }
    }
    fun startVoice() {
        // Signed in: record inside the app and let the AI transcribe and understand it. Signed out: offer to
        // sign in, or plain dictation through Google (avoiding vendor assistants such as Mi AI).
        if (!Account.isLoggedIn(context)) { voiceChoice = true; return }
        if (Ai.ready(context)) {
            if (androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED) capturing = true
            else micPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        dictate()
    }

    // Commands from notifications and widgets.
    LaunchedEffect(command) {
        val c = command ?: return@LaunchedEffect
        when (c.action) {
            Intent.ACTION_VIEW, Intent.ACTION_SEND -> {
                // A reminder pack opened from a messenger or file manager.
                @Suppress("DEPRECATION")
                val uri = c.data ?: c.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
                if (uri != null) runCatching { withContext(Dispatchers.IO) { Packs.parse(Packs.read(context, uri)) } }
                    .onSuccess { packImport = it }
                    .onFailure { Errors.show(it, t("پک باز نشد", "The pack could not be opened")) }
            }
            WidgetCommands.ADD -> { tab = Tab.HOME; editor = EditorRequest(null, null) }
            WidgetCommands.VOICE -> { tab = Tab.HOME; startVoice() }
            WidgetCommands.HOME -> tab = Tab.HOME
            WidgetCommands.CALENDAR -> tab = Tab.CALENDAR
            WidgetCommands.DAY -> {
                calendarDay = LocalDate.ofEpochDay(c.getLongExtra(WidgetCommands.EXTRA_DAY, LocalDate.now().toEpochDay()))
                tab = Tab.CALENDAR
            }
            WidgetCommands.NEW_NOTE -> { tab = Tab.NOTES; noteEditor = Note(title = "") }
            WidgetCommands.BUY -> { tab = Tab.SETTINGS; Account.buyRequested.value = true }
            WidgetCommands.GROUPS -> { tab = Tab.HOME; showGroups = true }
            WidgetCommands.RELATIONS -> { tab = Tab.HOME; showRelations = true }
            WidgetCommands.MEDS -> { tab = Tab.HOME; showMeds = true }
            WidgetCommands.SCREEN -> { tab = Tab.HOME; showScreen = true }
            WidgetCommands.EXPENSE -> {
                val draft = c.getStringExtra(WidgetCommands.EXTRA_EXPENSE)?.let { runCatching { Finance.fromJson(org.json.JSONObject(it)) }.getOrNull() }
                tab = Tab.HOME; financeDraft = draft; showFinance = true
            }
            WidgetCommands.OPEN_NOTE -> {
                val id = c.getLongExtra(WidgetCommands.EXTRA_ID, 0)
                tab = Tab.NOTES
                withContext(Dispatchers.IO) { Repo.note(context, id) }?.let { noteEditor = it }
            }
            WidgetCommands.EDIT_DRAFT -> {
                val draft = c.getStringExtra(WidgetCommands.EXTRA_DRAFT)?.let { runCatching { Backup.fromJson(org.json.JSONObject(it)) }.getOrNull() }
                val original = c.getLongExtra(WidgetCommands.EXTRA_ID, 0).takeIf { it != 0L }?.let { withContext(Dispatchers.IO) { Repo.get(context, it) } }
                if (draft != null) editor = EditorRequest(original, draft)
            }
            WidgetCommands.EDIT, Notifier.ACTION_OPEN -> {
                val id = c.getLongExtra(WidgetCommands.EXTRA_ID, 0).takeIf { it != 0L } ?: c.getLongExtra(Notifier.EXTRA_ID, 0)
                val r = withContext(Dispatchers.IO) { Repo.get(context, id) }
                if (r != null) editor = EditorRequest(r, null)
            }
        }
        consumed()
    }

    val showSaved: (Reminder) -> Unit = { r ->
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val when_ = if (r.nextAt > 0) Dates.formatDateTime(r.nextAt, r.zoneId, AppDisplay.calendar, AppDisplay.language, withYear = false) else ""
            val res = snackbar.showSnackbar(t("ثبت شد: ${r.title} • $when_", "Saved: ${r.title} • $when_"), t("ویرایش", "Edit"),
                duration = SnackbarDuration.Long)
            if (res == SnackbarResult.ActionPerformed) editor = EditorRequest(r, null)
        }
    }

    // deleting a repeating reminder asks whether to remove just this time or the whole series
    var deleteAsk by remember { mutableStateOf<Reminder?>(null) }
    val actions = remember(vm) {
        ReminderActions(
            open = { editor = EditorRequest(it, null) },
            create = { draft -> editor = EditorRequest(null, draft) },
            complete = { r ->
                vm.complete(r)
                scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    val res = snackbar.showSnackbar(t("«${r.title}» انجام شد ✓", "“${r.title}” done ✓"), t("برگرداندن", "Undo"),
                        duration = SnackbarDuration.Long)
                    if (res == SnackbarResult.ActionPerformed) vm.undoOutcome(r)
                }
            },
            miss = { r ->
                vm.miss(r)
                scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    val res = snackbar.showSnackbar(t("«${r.title}» انجام نشد (در آمار ثبت شد)", "“${r.title}” marked not done"), t("برگرداندن", "Undo"),
                        duration = SnackbarDuration.Long)
                    if (res == SnackbarResult.ActionPerformed) vm.undoOutcome(r)
                }
            },
            delete = { r ->
              if (r.unit != RepeatUnit.NONE && !r.inGroup && !r.done) deleteAsk = r
              else {
                vm.delete(r)
                scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    val res = snackbar.showSnackbar(t("«${r.title}» حذف شد", "“${r.title}” deleted"), t("برگرداندن", "Undo"),
                        duration = SnackbarDuration.Long)
                    if (res == SnackbarResult.ActionPerformed) vm.restore(r)
                }
              }
            },
            reopen = { r ->
                vm.reopen(r)
                scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    snackbar.showSnackbar(t("«${r.title}» به یادآوری‌ها برگشت", "“${r.title}” is back in your reminders"))
                }
            },
            share = { r -> packExport = setOf(r.id) },
            snooze = { r, m -> vm.snooze(r, m) },
            skip = { r -> vm.skip(r) },
            saved = showSaved,
            voice = ::startVoice,
            saveDirect = { r -> vm.save(r) { saved -> showSaved(saved) } },
            assistant = { text -> AssistantSession.startText(context, text, BubbleHost.APP) },
        )
    }

    // the notes feature can be switched off in Settings → Features; its tab goes with it
    val notesOn = rememberPluginOn(Plugin.NOTES)
    LaunchedEffect(notesOn, tab) { if (!notesOn && tab == Tab.NOTES) tab = Tab.HOME }
    BackHandler(enabled = editor == null && tab != Tab.HOME) {
        tab = when (tab) { Tab.SETTINGS, Tab.STATS -> Tab.PROFILE; Tab.NOTES -> Tab.TOOLS; else -> Tab.HOME }
    }
    // something in the settings needs attention (e.g. notification permission): a dot on the profile tab and the gear
    val settingsAlert = remember(permissionTick) { !allCriticalGranted(context) }

    // the glass look: the screen is recorded so the floating tab bar bends what scrolls under it, and the wallpaper
    // is recorded so the cards bend it
    val glass = glassOn
    val screenGlass = rememberGlassSource()
    val wallGlass = rememberGlassSource()
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(Modifier.fillMaxSize()) {
      Box(Modifier.fillMaxSize().then(if (glass) Modifier.glassSource(screenGlass) else Modifier)) {
        if (glass) GlassWallpaper(Modifier.fillMaxSize(), wallGlass)
        CompositionLocalProvider(LocalGlassWallpaper provides (if (glass) wallGlass else null)) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = { if (!glass) {
                val navColors = if (glassOn) NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = .14f),
                    selectedIconColor = MaterialTheme.colorScheme.primary, selectedTextColor = MaterialTheme.colorScheme.primary) else NavigationBarItemDefaults.colors()
                val navItems: @Composable RowScope.() -> Unit = {
                    NavigationBarItem(colors = navColors, selected = tab == Tab.HOME, onClick = { tab = Tab.HOME },
                        icon = { Icon(if (tab == Tab.HOME) Icons.Rounded.Home else Icons.Outlined.OutlinedHome, null) }, label = { Text(t("امروز", "Today")) })
                    NavigationBarItem(colors = navColors, selected = tab == Tab.CALENDAR, onClick = { tab = Tab.CALENDAR },
                        icon = { Icon(Icons.Rounded.CalendarMonth, null) }, label = { Text(t("تقویم", "Calendar")) })
                    // the assistant, always in the middle
                    Box(Modifier.weight(1f).height(72.dp), contentAlignment = Alignment.Center) {
                        Surface(onClick = { startVoice() }, shape = CircleShape, shadowElevation = 6.dp,
                            color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(60.dp).offset(y = (-6).dp)) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Mic, t("دستیار صوتی", "Voice assistant"), tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(28.dp))
                            }
                        }
                    }
                    NavigationBarItem(colors = navColors, selected = tab == Tab.TOOLS || tab == Tab.NOTES, onClick = { tab = Tab.TOOLS },
                        icon = { Icon(Icons.Rounded.Apps, null) }, label = { Text(t("ابزارها", "Tools")) })
                    NavigationBarItem(colors = navColors, selected = tab == Tab.PROFILE || tab == Tab.SETTINGS || tab == Tab.STATS, onClick = { tab = Tab.PROFILE },
                        icon = { BadgedBox(badge = { if (settingsAlert) Badge() }) { Icon(Icons.Rounded.AccountCircle, null) } },
                        label = { Text(t("من", "Me"), maxLines = 1) })
                }
                if (glassOn) {
                    // the glass look: a floating frosted capsule, like iOS's tab bar
                    val capsule = RoundedCornerShape(34.dp)
                    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 8.dp)) {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 0.dp, windowInsets = WindowInsets(0),
                            modifier = Modifier.clip(capsule).glassEdge(capsule), content = navItems)
                    }
                } else NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 0.dp, content = navItems)
            } },
            floatingActionButton = {
                if (glass) Unit
                else if (tab == Tab.HOME || tab == Tab.CALENDAR) ExtendedFloatingActionButton(
                    onClick = {
                        val draft = if (tab == Tab.CALENDAR && calendarDay != LocalDate.now()) draftOn(calendarDay) else null
                        editor = EditorRequest(null, draft)
                    },
                    icon = { Icon(Icons.Rounded.Add, null) }, text = { Text(t("یادآوری جدید", "New reminder")) },
                    containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
                else if (tab == Tab.NOTES) ExtendedFloatingActionButton(onClick = { noteEditor = Note(title = "") },
                    icon = { Icon(Icons.Rounded.Edit, null) }, text = { Text(t("یادداشت جدید", "New note")) },
                    containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
            },
        ) { scaffoldPadding ->
            // in the glass look the content runs under the floating bar (and leaves room for it at the end)
            val padding = if (glass) PaddingValues(top = scaffoldPadding.calculateTopPadding(), bottom = navInset + 92.dp) else scaffoldPadding
            AnimatedContent(tab, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "tab") { current ->
                when (current) {
                    Tab.HOME -> HomeScreen(items, now, padding, actions, quickText, { quickText = it }, permissionTick,
                        onFixPermissions = { tab = Tab.SETTINGS }, onProfile = { tab = Tab.PROFILE }, onGroups = { showGroups = true },
                        onFinance = { financeDraft = null; showFinance = true }, onRelations = { showRelations = true }, onMeds = { showMeds = true }, onScreenTime = { showScreen = true })
                    Tab.CALENDAR -> CalendarScreen(items, now, padding, calendarDay, { calendarDay = it }, actions)
                    Tab.NOTES -> NotesScreen(notes, padding, onOpen = { noteEditor = it ?: Note(title = "") },
                        onPin = { vm.saveNote(it.copy(pinned = !it.pinned)) }, onDelete = { vm.deleteNote(it) },
                        onSave = { vm.saveNote(it) })
                    Tab.TOOLS -> ToolsScreen(padding, now) { plugin ->
                        when (plugin) {
                            Plugin.NOTES -> tab = Tab.NOTES
                            Plugin.FINANCE -> { financeDraft = null; showFinance = true }
                            Plugin.MEDS -> showMeds = true
                            Plugin.RELATIONS -> showRelations = true
                            Plugin.SCREEN -> showScreen = true
                            Plugin.PLACES -> showPlaces = true
                            Plugin.GROUPS -> showGroups = true
                            Plugin.GAME -> tab = Tab.PROFILE
                        }
                    }
                    Tab.STATS -> StatsScreen(items, now, padding)
                    Tab.PROFILE -> ProfileScreen(padding, settingsAlert, onSettings = { tab = Tab.SETTINGS }, onHelp = { showHelp = true }, onStats = { tab = Tab.STATS }) { mission ->
                        // each mission takes you to where it is done
                        when (mission) {
                            "first_reminder" -> { tab = Tab.HOME; editor = EditorRequest(null, null) }
                            "customize" -> context.startActivity(Intent(context, YadimoWardrobeActivity::class.java))
                            "first_note" -> { tab = Tab.NOTES; noteEditor = Note(title = "") }
                            "voice3" -> { tab = Tab.HOME; startVoice() }
                            else -> tab = Tab.HOME
                        }
                    }
                    Tab.SETTINGS -> SettingsScreen(padding, items.size, permissionTick, onBack = { tab = Tab.PROFILE }, onPermissionChanged = { permissionTick++ },
                        onPackExport = { packExport = emptySet() }, onPackImport = { packImport = it }, onHelp = { showHelp = true })
                }
            }
        }
        }
      }
        // the glass look's bottom: the assistant orb, the liquid tab bar, and the new-item orb
        if (glass) {
            val tabs = listOf(
                LiquidTab(Icons.Rounded.Home, t("امروز", "Today")),
                LiquidTab(Icons.Rounded.CalendarMonth, t("تقویم", "Calendar")),
                LiquidTab(Icons.Rounded.Apps, t("ابزارها", "Tools")),
                LiquidTab(Icons.Rounded.AccountCircle, t("من", "Me"), badge = settingsAlert),
            )
            val index = when (tab) { Tab.HOME -> 0; Tab.CALENDAR -> 1; Tab.TOOLS, Tab.NOTES -> 2; else -> 3 }
            val canAdd = tab == Tab.HOME || tab == Tab.CALENDAR || tab == Tab.NOTES
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassOrb(Icons.Rounded.Mic, t("دستیار صوتی", "Voice assistant"), { startVoice() }, screenGlass, size = 60.dp, prominent = true)
                LiquidTabBar(tabs, index, { i -> tab = listOf(Tab.HOME, Tab.CALENDAR, Tab.TOOLS, Tab.PROFILE)[i] }, screenGlass, Modifier.weight(1f))
                if (canAdd) GlassOrb(if (tab == Tab.NOTES) Icons.Rounded.Edit else Icons.Rounded.Add, t("تازه", "New"), {
                    if (tab == Tab.NOTES) noteEditor = Note(title = "")
                    else editor = EditorRequest(null, if (tab == Tab.CALENDAR && calendarDay != LocalDate.now()) draftOn(calendarDay) else null)
                }, screenGlass, size = 60.dp)
            }
        }
        // Assistant: small recording pill at the bottom, floating bubbles at the top.
        if (session.host == BubbleHost.APP) AssistantBubbles(session, Modifier.align(Alignment.TopCenter).statusBarsPadding())
        // Now and then Yadimo peeks in from the side with a short line about the screen you are on.
        if (!capturing && editor == null && session.stage == AssistantSession.Stage.IDLE) YadimoPeekHost(tab, message = {
            val name = Prefs.userName(context).let { if (it.isBlank()) "" else t("، $it", ", $it") }
            val today = items.count { !it.done && (it.needsAttention(System.currentTimeMillis()) ||
                Dates.localDate(it.nextAt, it.zoneId) == LocalDate.now()) }
            // Each line at most once a day: the hello only on the first visit, then other short notes.
            when (tab) {
                Tab.HOME -> YadimoTalk.inApp(context, "hello", if (today > 0) t("سلام$name! امروز ${n(today)} کار داری", "Hi$name! ${today} things today") else t("سلام$name! امروز خلوته 🌿", "Hi$name! A quiet day 🌿"))
                    ?: YadimoTalk.inAppAny(context, listOfNotNull(
                        today.takeIf { it > 1 }?.let { "left" to t("هنوز ${n(it)} کار مونده؛ از پسش برمیای 💪", "$it still to go; you've got this 💪") },
                        "water" to t("یه لیوان آب بخور 💧", "Have a glass of water 💧"),
                        "voice" to t("هر کاری یادت اومد، فقط بگو 🎙️", "Remember something? Just say it 🎙️"),
                        "good" to t("داری خوب پیش می‌ری! ✨", "You're doing great! ✨")))
                Tab.CALENDAR -> YadimoTalk.inApp(context, "calendar", t("برنامهٔ روزهات اینجاست 📅", "Your days at a glance 📅"))
                Tab.TOOLS -> YadimoTalk.inApp(context, "tools", t("همهٔ ابزارهات اینجاست 🧰", "All your tools are here 🧰"))
                Tab.NOTES -> YadimoTalk.inApp(context, "notes", t("یه یادداشت تازه بنویسیم؟ ✍️", "Shall we write a note? ✍️"))
                Tab.STATS -> YadimoTalk.inApp(context, "stats", t("ببین چقدر خوب پیش رفتی! ⭐", "Look how well you did! ⭐"))
                Tab.PROFILE -> YadimoTalk.inApp(context, "profile", Game.state?.let { g -> g.levelEnd?.let { end -> t("${n(end - g.xp)} امتیاز دیگه تا سطح ${n(g.level + 1)}! 🚀", "${end - g.xp} points to level ${g.level + 1}! 🚀") } }
                    ?: t("اینجا می‌تونی من رو هم عوض کنی 😉", "You can dress me up here 😉"))
                Tab.SETTINGS -> YadimoTalk.inApp(context, "settings", t("هر چیزی رو می‌خوای تنظیم کن ⚙️", "Set things up your way ⚙️"))
            }
        // Bottom right, above the "new" button and the tab bar, whatever the language direction.
        }, modifier = Modifier.align(androidx.compose.ui.AbsoluteAlignment.BottomRight).navigationBarsPadding().padding(bottom = 170.dp))
        if (capturing) VoiceCapture(
            onCancel = { capturing = false },
            onSend = { file -> capturing = false; AssistantSession.startAudio(context, file, BubbleHost.APP) },
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 96.dp))
        packExport?.let { pre -> PackExportDialog(items, pre) { packExport = null } }
        if (loginRequested) LoginDialog { Account.loginRequested.value = false }
        GameCheerDialog()
        ErrorDialogHost()
        AnnounceDialog()
        if (bazaarSignIn.error.isNotBlank()) AlertDialog(onDismissRequest = { bazaarSignIn.error = "" },
            text = { Text(bazaarSignIn.error) },
            confirmButton = { TextButton(onClick = { bazaarSignIn.error = "" }) { Text(t("باشه", "OK")) } })
        if (voiceChoice) AlertDialog(onDismissRequest = { voiceChoice = false },
            icon = { Icon(Icons.Rounded.AutoAwesome, null) },
            title = { Text(t("دستیار هوشمند", "Smart assistant")) },
            text = { Text(t("برای اینکه هوش مصنوعی صدایت را بفهمد و خودش یادآوری بسازد، با حساب بازار وارد شو (توکن هدیه داری). یا فقط با تایپ صوتی گوگل متن را بنویس.",
                "Sign in with Cafe Bazaar so the AI understands your voice and creates reminders (free tokens included), or just dictate with Google.")) },
            confirmButton = { BazaarButton(Modifier) { voiceChoice = false; bazaarSignIn.start() } },
            dismissButton = { TextButton(onClick = { voiceChoice = false; dictate() }) { Text(t("تایپ صوتی ساده", "Plain dictation")) } })
        noteEditor?.let { current ->
            key(current.id, current.createdAt) {
                NoteEditor(current.takeIf { it.id != 0L }, onClose = { result ->
                    noteEditor = null
                    if (result != null) vm.saveNote(result)
                }, onDelete = { noteEditor = null; vm.deleteNote(it) })
            }
        }
        deleteAsk?.let { r ->
            AlertDialog(onDismissRequest = { deleteAsk = null },
                icon = { Icon(Icons.Rounded.Repeat, null) },
                title = { Text(t("«${r.title}» تکرار می‌شود", "“${r.title}” repeats")) },
                text = { Text(t("فقط همین بار را رد کنم و بقیهٔ تکرارها بماند، یا همهٔ تکرارهای این یادآوری حذف شود؟",
                    "Skip just this time and keep the rest, or delete every repeat of this reminder?")) },
                confirmButton = {
                    Column(horizontalAlignment = Alignment.End) {
                        TextButton(onClick = {
                            deleteAsk = null
                            vm.skip(r)
                            scope.launch {
                                snackbar.currentSnackbarData?.dismiss()
                                val res = snackbar.showSnackbar(t("«${r.title}» این بار رد شد", "“${r.title}” skipped this time"), t("برگرداندن", "Undo"), duration = SnackbarDuration.Long)
                                if (res == SnackbarResult.ActionPerformed) vm.restore(r)
                            }
                        }) { Text(t("فقط همین بار", "Only this time")) }
                        TextButton(onClick = {
                            deleteAsk = null
                            vm.delete(r)
                            scope.launch {
                                snackbar.currentSnackbarData?.dismiss()
                                val res = snackbar.showSnackbar(t("«${r.title}» با همهٔ تکرارهایش حذف شد", "“${r.title}” and all its repeats deleted"), t("برگرداندن", "Undo"), duration = SnackbarDuration.Long)
                                if (res == SnackbarResult.ActionPerformed) vm.restore(r)
                            }
                        }) { Text(t("همهٔ تکرارها", "All repeats"), color = MaterialTheme.colorScheme.error) }
                        TextButton(onClick = { deleteAsk = null }) { Text(t("انصراف", "Cancel")) }
                    }
                })
        }
        packImport?.let { pack -> PackImportDialog(pack) { packImport = null } }
        // money opens over the home screen too
        AnimatedVisibility(showFinance, enter = slideInVertically { it / 4 } + fadeIn(), exit = slideOutVertically { it / 4 } + fadeOut()) {
            FinanceScreen(financeDraft, onClose = { showFinance = false; financeDraft = null })
        }
        AnimatedVisibility(showPlaces, enter = slideInVertically { it / 4 } + fadeIn(), exit = slideOutVertically { it / 4 } + fadeOut()) {
            PlacesScreen(onClose = { showPlaces = false })
        }
        AnimatedVisibility(showScreen, enter = slideInVertically { it / 4 } + fadeIn(), exit = slideOutVertically { it / 4 } + fadeOut()) {
            ScreenTimeScreen(onClose = { showScreen = false })
        }
        // medicine and health open over the home screen as well
        AnimatedVisibility(showMeds, enter = slideInVertically { it / 4 } + fadeIn(), exit = slideOutVertically { it / 4 } + fadeOut()) {
            MedsScreen(onClose = { showMeds = false })
        }
        // relationships open over the home screen as well
        AnimatedVisibility(showRelations, enter = slideInVertically { it / 4 } + fadeIn(), exit = slideOutVertically { it / 4 } + fadeOut()) {
            RelationsScreen(onClose = { showRelations = false })
        }
        // the groups open over the home screen; the editor (for a group's reminder) opens over them
        AnimatedVisibility(showGroups, enter = slideInVertically { it / 4 } + fadeIn(), exit = slideOutVertically { it / 4 } + fadeOut()) {
            GroupsScreen(onClose = { showGroups = false }, onEdit = { editor = it }, actions = actions)
        }
        if (showHelp) HelpScreen { showHelp = false }
        var shown by remember { mutableStateOf<EditorRequest?>(null) }
        if (editor != null) shown = editor
        BackHandler(enabled = editor != null) { editor = null }
        AnimatedVisibility(editor != null, enter = slideInVertically { it / 3 } + fadeIn(), exit = slideOutVertically { it / 3 } + fadeOut()) {
            val request = shown
            if (request != null) {
                key(request.key) {
                    EditorScreen(request,
                        onClose = { editor = null },
                        onSave = { r ->
                            editor = null
                            vm.save(r) { saved -> if (request.original == null) actions.saved(saved) }
                        },
                        onDelete = { r -> editor = null; actions.delete(r) })
                }
            }
        }
    }
}

class ReminderActions(
    val open: (Reminder) -> Unit,
    val create: (Reminder?) -> Unit,
    val complete: (Reminder) -> Unit,
    val delete: (Reminder) -> Unit,
    val snooze: (Reminder, Int) -> Unit,
    val skip: (Reminder) -> Unit,
    val miss: (Reminder) -> Unit,
    val reopen: (Reminder) -> Unit,
    val share: (Reminder) -> Unit,
    val saved: (Reminder) -> Unit,
    val voice: () -> Unit,
    val saveDirect: (Reminder) -> Unit,
    val assistant: (String) -> Unit,
)

/** A draft reminder at 09:00 on [day], used when adding from a calendar day. */
fun draftOn(day: LocalDate): Reminder {
    val zone = java.time.ZoneId.systemDefault()
    return Reminder(title = "", firstAt = Dates.at(day, 9, 0, zone), zone = zone.id, calendar = AppDisplay.calendar)
}
