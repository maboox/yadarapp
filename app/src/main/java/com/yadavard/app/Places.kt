package com.yadavard.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject

/**
 * Location reminders (an experimental feature, switched on from the admin's hidden menu): a place on the map, a radius,
 * arriving or leaving, right away or some minutes later. A small foreground service listens to the location at the
 * pace the user chose (always, or every few minutes to save battery) while any of them is on. When one is due it
 * becomes an ordinary reminder due now, so it rings with the reminders' own sound and style.
 * Everything stays on the phone.
 */
object Places {
    var tick by mutableIntStateOf(0)
        private set

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("places", Context.MODE_PRIVATE)

    /** The experimental switch (hidden menu): only then the feature shows at all. */
    fun labs(context: Context) = prefs(context).getBoolean("labs", false)
    fun setLabs(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("labs", on).apply()
        if (!on) setEnabled(context, false)
        Plugins.refresh()
    }

    fun enabled(context: Context) = labs(context) && prefs(context).getBoolean("on", false)
    fun setEnabled(context: Context, on: Boolean) { prefs(context).edit().putBoolean("on", on).apply(); tick++; ensureService(context) }

    /** How often to look: 0 = all the time (about every minute, with GPS), otherwise every so many minutes. */
    fun everyMin(context: Context) = prefs(context).getInt("every", 10)
    fun setEveryMin(context: Context, m: Int) { prefs(context).edit().putInt("every", m).apply(); tick++; restart(context) }

    // ---------------- the data ----------------

    @Synchronized
    fun all(context: Context): List<PlaceAlert> = runCatching {
        val a = JSONArray(prefs(context).getString("alerts", "[]"))
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { fromJson(it) } }
    }.getOrDefault(emptyList())

    @Synchronized
    private fun write(context: Context, list: List<PlaceAlert>) {
        prefs(context).edit().putString("alerts", JSONArray().apply { list.forEach { put(toJson(it)) } }.toString()).apply()
        tick++
    }

    fun save(context: Context, a: PlaceAlert) {
        val list = all(context)
        val item = if (a.id == 0L) a.copy(id = System.currentTimeMillis()) else a
        write(context, if (list.any { it.id == item.id }) list.map { if (it.id == item.id) item else it } else list + item)
        ensureService(context)
        lastFix?.let { check(context, it) }
    }

    fun delete(context: Context, a: PlaceAlert) { write(context, all(context).filterNot { it.id == a.id }); ensureService(context) }

    fun toJson(a: PlaceAlert): JSONObject = JSONObject().put("id", a.id).put("title", a.title).put("note", a.note)
        .put("lat", a.lat).put("lng", a.lng).put("radius", a.radius).put("place", a.place).put("trigger", a.trigger)
        .put("delay", a.delayMin).put("once", a.once).put("ring", a.ring).put("active", a.active)
        .put("inside", a.inside ?: JSONObject.NULL).put("pending", a.pendingAt).put("fired", a.firedAt)

    fun fromJson(o: JSONObject): PlaceAlert? {
        val title = o.optString("title").trim().ifBlank { return null }
        return PlaceAlert(id = o.optLong("id"), title = title.take(200), note = o.optString("note").take(1000),
            lat = o.optDouble("lat"), lng = o.optDouble("lng"),
            radius = o.optInt("radius", 300).coerceIn(PlaceLogic.MIN_RADIUS, PlaceLogic.MAX_RADIUS), place = o.optString("place").take(300),
            trigger = if (o.optString("trigger") == "EXIT") "EXIT" else "ENTER", delayMin = o.optInt("delay").coerceIn(0, PlaceLogic.MAX_DELAY_MIN),
            once = o.optBoolean("once"), ring = o.optBoolean("ring"), active = o.optBoolean("active", true),
            inside = if (o.isNull("inside") || !o.has("inside")) null else o.optBoolean("inside"),
            pendingAt = o.optLong("pending"), firedAt = o.optLong("fired"))
    }

    // ---------------- permissions ----------------

    fun hasLocation(context: Context) = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    fun hasBackground(context: Context) = Build.VERSION.SDK_INT < 29 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    // ---------------- checking ----------------

    @Volatile var lastFix: Location? = null
        private set

    /** One location fix: every alert learns where you are; the due ones become reminders. */
    @Synchronized
    fun check(context: Context, fix: Location) {
        lastFix = fix
        val now = System.currentTimeMillis()
        var changed = false
        val list = all(context).map { a ->
            when (val step = PlaceLogic.onFix(a, fix.latitude, fix.longitude, if (fix.hasAccuracy()) fix.accuracy else 100f, now)) {
                is PlaceLogic.Step.Fire -> { fire(context, step.alert); changed = true; PlaceLogic.afterFire(step.alert, now) }
                is PlaceLogic.Step.Keep -> { if (step.alert != a) changed = true; step.alert }
            }
        }
        if (changed) write(context, list)
        scheduleDue(context, list)
    }

    /** The time of a delayed alert came (from the alarm). */
    @Synchronized
    fun fireDue(context: Context) {
        val now = System.currentTimeMillis()
        var changed = false
        val list = all(context).map { a ->
            when (val step = PlaceLogic.due(a, now)) {
                is PlaceLogic.Step.Fire -> { fire(context, step.alert); changed = true; PlaceLogic.afterFire(step.alert, now) }
                is PlaceLogic.Step.Keep -> step.alert
            }
        }
        if (changed) write(context, list)
        scheduleDue(context, list)
    }

    private fun fire(context: Context, a: PlaceAlert) {
        val fa = Prefs.language(context) == AppLanguage.FA
        val where = a.place.ifBlank { if (fa) "مکانی که انتخاب کردی" else "the place you picked" }
        val note = listOf(if (a.trigger == "ENTER") (if (fa) "📍 رسیدی: $where" else "📍 You arrived: $where")
            else (if (fa) "📍 از اینجا رفتی: $where" else "📍 You left: $where"), a.note).filter { it.isNotBlank() }.joinToString("\n")
        val now = System.currentTimeMillis()
        runCatching {
            Repo.save(context, Reminder(title = a.title, note = note, firstAt = now + 2_000,
                alertStyle = if (a.ring) AlertStyle.ALARM else Prefs.defaultAlert(context)))
        }
    }

    private fun duePending(context: Context) = PendingIntent.getBroadcast(context, 71_701,
        Intent(context, PlaceReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun scheduleDue(context: Context, list: List<PlaceAlert>) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val at = list.filter { it.active && it.pendingAt > 0 }.minOfOrNull { it.pendingAt }
        if (at == null) { alarms.cancel(duePending(context)); return }
        runCatching {
            if (Scheduler.canExact(context)) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, duePending(context))
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, duePending(context))
        }
    }

    // ---------------- the service ----------------

    fun needed(context: Context) = enabled(context) && hasLocation(context) && all(context).any { it.active }

    /** Starts or stops the listening service as the alerts need. */
    fun ensureService(context: Context) {
        val app = context.applicationContext
        if (needed(app)) runCatching { ContextCompat.startForegroundService(app, Intent(app, PlaceService::class.java)) }
        else app.stopService(Intent(app, PlaceService::class.java))
    }

    private fun restart(context: Context) {
        val app = context.applicationContext
        app.stopService(Intent(app, PlaceService::class.java))
        ensureService(app)
    }

    const val CHANNEL = "yadar_places_v1"

    fun serviceNotification(context: Context): android.app.Notification {
        val fa = Prefs.language(context) == AppLanguage.FA
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, if (fa) "یادآور مکانی" else "Location reminders", NotificationManager.IMPORTANCE_MIN).apply { setSound(null, null) })
        val count = all(context).count { it.active }
        val every = everyMin(context)
        val text = if (fa) "${Dates.digits(count.toString(), AppLanguage.FA)} یادآور مکانی روشن است • " + (if (every == 0) "همیشه" else "هر ${Dates.digits(every.toString(), AppLanguage.FA)} دقیقه")
            else "$count location reminders on • " + (if (every == 0) "always" else "every $every min")
        return NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle(if (fa) "📍 حواسم به مکان‌ها هست" else "📍 Watching your places").setContentText(text)
            .setOngoing(true).setSilent(true).setPriority(NotificationCompat.PRIORITY_MIN).build()
    }
}

/** Listens to the location while location reminders are on, at the pace the user chose. */
class PlaceService : Service(), LocationListener {
    private var listening = false

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        val ok = runCatching { ServiceCompat.startForeground(this, 71_700, Places.serviceNotification(this), type) }.isSuccess
        if (!ok || !Places.needed(this)) { stopSelf(); return START_NOT_STICKY }
        if (!listening) {
            val lm = getSystemService(LocationManager::class.java)
            val every = Places.everyMin(this)
            val interval = if (every == 0) 60_000L else every * 60_000L
            val providers = buildList {
                if (every == 0 || every <= 5) add(LocationManager.GPS_PROVIDER)
                add(LocationManager.NETWORK_PROVIDER)
                add(LocationManager.PASSIVE_PROVIDER)
            }.filter { runCatching { lm.isProviderEnabled(it) || it == LocationManager.PASSIVE_PROVIDER }.getOrDefault(false) }
            providers.forEach { p ->
                runCatching { lm.requestLocationUpdates(p, if (p == LocationManager.PASSIVE_PROVIDER) 30_000L else interval, if (every == 0) 20f else 0f, this, Looper.getMainLooper()) }
            }
            // with "every few minutes", a GPS fix now and then too (only GPS knows small places well)
            if (every > 5) runCatching { lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, interval, 0f, this, Looper.getMainLooper()) }
            runCatching { lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)?.let { onLocationChanged(it) } }
            listening = true
        }
        return START_STICKY
    }

    override fun onLocationChanged(location: Location) {
        val app = applicationContext
        Thread { runCatching { Places.check(app, location) } }.start()
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    override fun onDestroy() {
        runCatching { getSystemService(LocationManager::class.java).removeUpdates(this) }
        listening = false
        super.onDestroy()
    }
}

/** The time of a delayed location reminder came. */
class PlaceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Thread { try { AppDisplay.load(context); Places.fireDue(context) } finally { pending.finish() } }.start()
    }
}
