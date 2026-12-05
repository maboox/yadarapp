package com.yadavard.app

import android.app.AppOpsManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

/**
 * Screen time (a feature you switch on in Settings → Features): with the phone's "usage access", it shows how long each
 * app was used today, and keeps the daily limits you set. Near a limit Yadimo (or a notification) says so; over it, a
 * NUDGE limit says it again now and then with something better to do, and a BLOCK limit covers the app with a full
 * screen that asks whether to stop or take a few more minutes. Nothing leaves the phone.
 */
object ScreenTime {
    var tick by mutableIntStateOf(0)
        private set

    private const val CHANNEL = "yadar_screen_v1"
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("screen_time", Context.MODE_PRIVATE)
    private fun zone() = ZoneId.systemDefault()
    private fun today() = LocalDate.now(zone())
    private fun startOfDay() = today().atStartOfDay(zone()).toInstant().toEpochMilli()

    fun enabled(context: Context): Boolean = prefs(context).getBoolean("on", false)
    fun setEnabled(context: Context, on: Boolean) { prefs(context).edit().putBoolean("on", on).apply(); tick++; ensureService(context) }

    /** Offer something better to do with the messages. */
    fun suggest(context: Context) = prefs(context).getBoolean("suggest", true)
    fun setSuggest(context: Context, on: Boolean) { prefs(context).edit().putBoolean("suggest", on).apply() }

    // ---------------- permission ----------------

    fun hasAccess(context: Context): Boolean = runCatching {
        val ops = context.getSystemService(AppOpsManager::class.java)
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= 29) ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), context.packageName)
            else ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), context.packageName)
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    fun openAccessSettings(context: Context) {
        val tries = listOf(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, android.net.Uri.parse("package:" + context.packageName)),
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        for (i in tries) if (runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }

    // ---------------- limits ----------------

    fun limits(context: Context): List<AppLimit> = runCatching {
        val a = JSONArray(prefs(context).getString("limits", "[]"))
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            AppLimit(o.optString("pkg").ifBlank { return@mapNotNull null }, o.optString("label"), o.optInt("min", 30).coerceIn(1, 1440),
                o.optString("mode", "NUDGE"), o.optBoolean("warn", true))
        }
    }.getOrDefault(emptyList())

    fun saveLimits(context: Context, list: List<AppLimit>) {
        prefs(context).edit().putString("limits", JSONArray().apply {
            list.forEach { put(JSONObject().put("pkg", it.pkg).put("label", it.label).put("min", it.minutes).put("mode", it.mode).put("warn", it.warn)) }
        }.toString()).apply()
        tick++
        ensureService(context)
    }

    /** Minutes added today to an app's limit with "a little more". */
    fun extra(context: Context, pkg: String): Int = prefs(context).getInt("extra_${today()}_$pkg", 0)
    fun addExtra(context: Context, pkg: String, minutes: Int) {
        prefs(context).edit().putInt("extra_${today()}_$pkg", extra(context, pkg) + minutes).apply()
        tick++
    }

    // ---------------- usage ----------------

    /** Today's foreground events from the phone. */
    private fun events(context: Context, from: Long, to: Long): List<UsageEvent> {
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return emptyList()
        val out = ArrayList<UsageEvent>()
        runCatching {
            val ev = usm.queryEvents(from, to)
            val e = UsageEvents.Event()
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e)
                when (e.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> out += UsageEvent(e.timeStamp, e.packageName, true)
                    UsageEvents.Event.ACTIVITY_PAUSED -> out += UsageEvent(e.timeStamp, e.packageName, false)
                }
            }
        }
        return out
    }

    fun usageToday(context: Context, now: Long = System.currentTimeMillis()): ScreenTimeLogic.Usage {
        if (!hasAccess(context)) return ScreenTimeLogic.Usage(emptyMap(), null)
        // events from a little before midnight, so an app already open at midnight is counted from midnight
        val from = startOfDay()
        return ScreenTimeLogic.usage(events(context, from - 3 * 3_600_000L, now), from, now)
    }

    /** What an app is called and whether it can be opened from the launcher (only such apps are listed). */
    fun label(context: Context, pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /** An app you open from the launcher (Yadimo itself included, so its own time shows too). */
    fun isLaunchable(context: Context, pkg: String): Boolean = pkg == context.packageName ||
        runCatching { context.packageManager.getLaunchIntentForPackage(pkg) != null }.getOrDefault(false)

    /** Apps that can be opened from the launcher, by name (for choosing one to limit). */
    fun launchableApps(context: Context): List<Pair<String, String>> = runCatching {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        pm.queryIntentActivities(intent, 0).map { it.activityInfo.packageName }.distinct().filter { it != context.packageName }
            .map { it to label(context, it) }.sortedBy { it.second.lowercase() }
    }.getOrDefault(emptyList())

    // ---------------- watching ----------------

    fun ensureService(context: Context) {
        val app = context.applicationContext
        val want = enabled(app) && limits(app).isNotEmpty() && hasAccess(app)
        if (want) runCatching { ContextCompat.startForegroundService(app, Intent(app, ScreenTimeService::class.java)) }
        else runCatching { app.stopService(Intent(app, ScreenTimeService::class.java)) }
    }

    private fun ensureChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, if (Prefs.language(context) == AppLanguage.FA) "زمان صفحه" else "Screen time", NotificationManager.IMPORTANCE_DEFAULT))
    }

    /** The quiet notification that keeps the watcher running. */
    fun ongoing(context: Context): android.app.Notification {
        ensureChannel(context)
        val fa = Prefs.language(context) == AppLanguage.FA
        val open = PendingIntent.getActivity(context, 71_501, Intent(context, MainActivity::class.java).setAction(WidgetCommands.SCREEN)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(context, Notifier.CHANNEL_QUIET).setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle(if (fa) "یادیمو مراقب زمان صفحه است" else "Yadimo is keeping your screen time")
            .setContentText(if (fa) "محدودیت‌های برنامه‌ها فعال است" else "App limits are on")
            .setOngoing(true).setSilent(true).setContentIntent(open).setPriority(NotificationCompat.PRIORITY_MIN).build()
    }

    private fun stateKey(kind: String, pkg: String) = "${kind}_${today()}_$pkg"

    /** Looks at the app in front once and says or shows what its limit needs. */
    fun check(context: Context) {
        val app = context.applicationContext
        val limits = limits(app).associateBy { it.pkg }
        if (limits.isEmpty()) return
        val now = System.currentTimeMillis()
        val usage = usageToday(app, now)
        val pkg = usage.current ?: return
        val limit = limits[pkg] ?: return
        val used = usage.ms[pkg] ?: 0L
        val extra = extra(app, pkg)
        val fa = Prefs.language(app) == AppLanguage.FA
        val p = prefs(app)
        when (ScreenTimeLogic.level(used, limit, extra)) {
            ScreenTimeLogic.Level.OK -> Unit
            ScreenTimeLogic.Level.WARN -> if (!p.contains(stateKey("warn", pkg) + "_" + extra)) {
                p.edit().putLong(stateKey("warn", pkg) + "_" + extra, now).apply()
                val left = ScreenTimeLogic.minutesLeft(used, limit, extra)
                val line = line(app, "warn", if (fa) ScreenTimeLogic.warnFa else ScreenTimeLogic.warnEn)
                say(app, ScreenTimeLogic.fill(line, limit.label, if (fa) Dates.digits(left.toString(), AppLanguage.FA) else left.toString()))
            }
            ScreenTimeLogic.Level.OVER -> {
                if (limit.mode == "BLOCK") {
                    val last = p.getLong(stateKey("shown", pkg), 0)
                    if (now - last > 15_000 && !LimitActivity.visible) {
                        p.edit().putLong(stateKey("shown", pkg), now).apply()
                        runCatching {
                            app.startActivity(Intent(app, LimitActivity::class.java).putExtra("pkg", pkg).putExtra("label", limit.label)
                                .putExtra("used", used).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                        }
                    }
                } else {
                    val last = p.getLong(stateKey("over", pkg), 0)
                    if (now - last >= ScreenTimeLogic.REPEAT_MIN * 60_000L) {
                        p.edit().putLong(stateKey("over", pkg), now).apply()
                        val tip = if (suggest(app)) " " + suggestion(app, fa) else ""
                        say(app, ScreenTimeLogic.fill(line(app, "over", if (fa) ScreenTimeLogic.overFa else ScreenTimeLogic.overEn), limit.label) + tip)
                    }
                }
            }
        }
    }

    /** Something better to do; a person you are late in contacting comes first when relationships are on. */
    fun suggestion(context: Context, fa: Boolean): String {
        if (Relations.enabled(context)) {
            val today = today()
            RelationsLogic.todayList(Relations.items(context, today), today).firstOrNull()?.let { item ->
                return if (fa) "راستی، شاید ${item.person.name} از شنیدن صدات خوشحال بشه 💛" else "By the way, ${item.person.name} might be glad to hear from you 💛"
            }
        }
        return line(context, "tip", if (fa) ScreenTimeLogic.tipsFa else ScreenTimeLogic.tipsEn)
    }

    /** A line from [lines] that was not said lately; the last ones used are kept per [kind]. */
    private fun line(context: Context, kind: String, lines: List<String>): String {
        val p = prefs(context)
        val key = "recent_$kind"
        val recent = p.getString(key, "").orEmpty().split(',').mapNotNull { it.toIntOrNull() }
        val i = ScreenTimeLogic.pick(lines.size, recent, kotlin.random.Random.nextInt())
        p.edit().putString(key, ScreenTimeLogic.remember(lines.size, recent, i).joinToString(",")).apply()
        return lines[i]
    }

    /** Yadimo says it from the corner (when Yadimo is on and may draw over apps), otherwise a notification. */
    private fun say(context: Context, text: String) {
        YadimoStore.ensure(context)
        if (YadimoStore.enabled && Phone.canOverlay(context)) {
            android.os.Handler(android.os.Looper.getMainLooper()).post { YadimoOverlay.show(context, text) {} }
            return
        }
        ensureChannel(context)
        val n = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle(if (Prefs.language(context) == AppLanguage.FA) "زمان صفحه" else "Screen time").setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setAutoCancel(true).build()
        Notifier.post(context, 71_502, n)
    }
}

/** Watches the app in front while the screen is on, only when limits are set. */
class ScreenTimeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        runCatching {
            ServiceCompat.startForeground(this, 71_503, ScreenTime.ongoing(this),
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        }.onFailure { stopSelf(); return }
        val power = getSystemService(PowerManager::class.java)
        job = scope.launch {
            while (true) {
                if (!ScreenTime.enabled(this@ScreenTimeService) || ScreenTime.limits(this@ScreenTimeService).isEmpty()) { stopSelf(); break }
                if (power.isInteractive) runCatching { ScreenTime.check(this@ScreenTimeService) }
                delay(if (power.isInteractive) 15_000 else 60_000)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() { job?.cancel(); super.onDestroy() }
}

/** The full screen of a BLOCK limit: stop now, or a few more minutes. */
class LimitActivity : ComponentActivity() {
    companion object { @Volatile var visible = false }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AppDisplay.load(this)
        val pkg = intent.getStringExtra("pkg").orEmpty()
        val label = intent.getStringExtra("label").orEmpty()
        val used = intent.getLongExtra("used", 0)
        val fa = AppDisplay.language == AppLanguage.FA
        val tip = if (ScreenTime.suggest(this)) ScreenTime.suggestion(this, fa) else ""
        fun home() {
            runCatching { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            finish()
        }
        fun more(minutes: Int) { ScreenTime.addExtra(this, pkg, minutes); finish() }
        setContent {
            YadarTheme(darkOverride = true) {
                CompositionLocalProvider(LocalLayoutDirection provides if (fa) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    BackHandler { home() }
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF14102A)) + heroColors().take(2)))) {
                        Column(Modifier.fillMaxSize().systemBarsPadding().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center) {
                            if (rememberYadimoEnabled()) YadimoView(YadimoMood.TALK, size = 180.dp) else Text("⏳", fontSize = 72.sp)
                            Spacer(Modifier.height(16.dp))
                            Text(t("وقت $label برای امروز تمام شد", "Your time on $label is up for today"), color = Color.White, fontSize = 24.sp,
                                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(8.dp))
                            Text(t("امروز ", "Today: ") + ScreenTimeLogic.durationText(used, fa), color = Color.White.copy(alpha = .85f), textAlign = TextAlign.Center)
                            if (tip.isNotBlank()) { Spacer(Modifier.height(16.dp)); Text(tip, color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center) }
                            Spacer(Modifier.height(32.dp))
                            Button(onClick = { home() }, Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(20.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = heroColors()[0])) {
                                Text(t("باشه، خارج می‌شوم", "OK, I'll stop"), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(onClick = { more(5) }) { Text(t("۵ دقیقهٔ دیگر", "5 more minutes"), color = Color.White) }
                                OutlinedButton(onClick = { more(15) }) { Text(t("۱۵ دقیقهٔ دیگر", "15 more minutes"), color = Color.White) }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() { super.onResume(); visible = true }
    override fun onPause() { super.onPause(); visible = false }
}
