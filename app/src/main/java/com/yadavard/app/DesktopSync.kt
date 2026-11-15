package com.yadavard.app

import android.app.*
import android.content.*
import android.os.IBinder
import android.os.Bundle
import android.os.Build
import android.graphics.Color
import android.widget.*
import java.net.*
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.Base64
import java.util.concurrent.Executors
import java.time.Instant
import java.time.ZoneId
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject
import org.json.JSONArray

/** Explicit opt-in LAN bridge. The pairing secret never travels over the network. */
object DesktopSync {
    const val PORT = 8765
    @Volatile var running = false
    @Volatile var status = ""
    private fun prefs(c: Context) = c.getSharedPreferences("desktop_sync", Context.MODE_PRIVATE)
    @Synchronized fun secret(c: Context): String = prefs(c).getString("secret", null) ?: ByteArray(32).also {
        SecureRandom().nextBytes(it)
    }.joinToString("") { "%02x".format(it.toInt() and 255) }.also { prefs(c).edit().putString("secret", it).commit() }
    @Synchronized fun instance(c: Context): String = prefs(c).getString("instance", null) ?: UUID.randomUUID().toString().also {
        prefs(c).edit().putString("instance", it).commit()
    }
    fun reset(c: Context) { prefs(c).edit().remove("secret").commit(); secret(c) }
    fun addresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.flatMap { it.inetAddresses.toList() }
            .filter { it is Inet4Address && it.isSiteLocalAddress }.map { "http://${it.hostAddress}:$PORT" }.distinct()
    }.getOrDefault(emptyList())
    fun seal(c: Context, data: JSONObject): JSONObject {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = cipher(c, Cipher.ENCRYPT_MODE, iv)
        return JSONObject().put("iv", Base64.getEncoder().encodeToString(iv))
            .put("data", Base64.getEncoder().encodeToString(cipher.doFinal(data.toString().toByteArray(Charsets.UTF_8))))
    }
    fun open(c: Context, data: JSONObject): JSONObject {
        val iv = Base64.getDecoder().decode(data.getString("iv")); require(iv.size == 12)
        return JSONObject(String(cipher(c, Cipher.DECRYPT_MODE, iv).doFinal(Base64.getDecoder().decode(data.getString("data"))), Charsets.UTF_8))
    }
    private fun cipher(c: Context, mode: Int, iv: ByteArray): Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
        val key = secret(c).chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
    }
    fun json(r: Reminder): JSONObject = JSONObject().apply {
        put("id", r.id); put("title", r.title); put("note", r.note); put("firstAt", r.firstAt); put("nextAt", r.nextAt)
        put("unit", r.unit.name); put("every", r.every); put("weekdays", r.weekdays); put("monthDay", r.monthDay)
        put("persianMonth", r.persianMonth); put("leadMinutes", r.leadMinutes); put("untilAt", r.untilAt ?: JSONObject.NULL)
        put("zone", r.zone); put("calendar", r.calendar.name); put("done", r.done); put("lastCompletedAt", r.lastCompletedAt)
        put("lastFiredAt", r.lastFiredAt); put("snoozeAt", r.snoozeAt)
    }
    // Alarm delivery state is intentionally excluded: a fired notification is not an editing conflict.
    fun version(r: Reminder): String {
        val j = json(r); listOf("nextAt", "lastFiredAt", "snoozeAt").forEach { j.remove(it) }
        return MessageDigest.getInstance("SHA-256").digest(j.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    fun row(r: Reminder) = json(r).put("version", version(r))
    private fun parse(j: JSONObject, old: Reminder?): Reminder {
        val title = j.getString("title").trim(); val note = j.optString("note", "")
        val at = j.getLong("firstAt"); val every = j.getInt("every"); val days = j.optInt("weekdays")
        val monthDay = j.optInt("monthDay"); val lead = j.optInt("leadMinutes")
        val zone = j.getString("zone"); ZoneId.of(zone)
        val until = if (j.isNull("untilAt")) null else j.getLong("untilAt")
        require(title.isNotBlank() && title.length <= 200 && note.length <= 10000) { "عنوان یا توضیحات نامعتبر است" }
        require(at in 1..4102444800000L && every in 1..3650 && days in 0..127 && monthDay in 0..31 && lead in 0..525600)
        require(until == null || until >= at)
        val r = Reminder(id = old?.id ?: 0, title = title, note = note, firstAt = at,
            unit = RepeatUnit.valueOf(j.getString("unit")), every = every, weekdays = days, monthDay = monthDay,
            persianMonth = old?.persianMonth ?: 0, leadMinutes = lead, untilAt = until, zone = zone,
            calendar = CalendarSystem.valueOf(j.getString("calendar")))
        val schedulingChanged = old == null || old.firstAt != r.firstAt || old.unit != r.unit || old.every != r.every ||
            old.weekdays != r.weekdays || old.monthDay != r.monthDay || old.zone != r.zone || old.calendar != r.calendar || old.untilAt != r.untilAt
        return if (schedulingChanged) Occurrences.alignFirst(r) else r.copy(nextAt = old!!.nextAt,
            done = old.done, lastCompletedAt = old.lastCompletedAt, lastFiredAt = old.lastFiredAt, snoozeAt = old.snoozeAt)
    }
    @Synchronized fun request(c: Context, p: JSONObject): JSONObject {
        require(kotlin.math.abs(System.currentTimeMillis() - p.getLong("time")) < 300000) { "ساعت دستگاه‌ها را هماهنگ کنید" }
        val action = p.getString("action")
        if (action != "list") require(p.getString("instance") == instance(c)) { "گوشی تغییر کرده؛ اتصال را دوباره برقرار کنید" }
        ReminderStore(c).use { store ->
            val db = store.writableDatabase
            db.execSQL("CREATE TABLE IF NOT EXISTS desktop_receipts (op TEXT PRIMARY KEY, result TEXT NOT NULL)")
            if (action == "list") return JSONObject().put("instance", instance(c)).put("protocol", 1)
                .put("reminders", JSONArray().apply { store.all().forEach { put(row(it)) } })
            val op = p.getString("opId"); require(op.length in 16..100)
            var before: Reminder? = null; var after: Reminder? = null
            lateinit var result: JSONObject
            db.beginTransaction()
            try {
                val receipt = db.rawQuery("SELECT result FROM desktop_receipts WHERE op=?", arrayOf(op)).use { cur ->
                    if (cur.moveToFirst()) cur.getString(0) else null
                }
                if (receipt != null) { db.setTransactionSuccessful(); return JSONObject(receipt) }
                before = if (action == "create") null else store.get(p.getLong("id"))
                if (action != "create" && (before == null || version(before!!) != p.optString("baseVersion"))) {
                    return JSONObject().put("conflict", true).put("current", before?.let { row(it) } ?: JSONObject.NULL)
                }
                after = when(action) {
                    "create", "update" -> store.save(parse(p.getJSONObject("reminder"), before))
                    "delete" -> { store.delete(before!!.id); null }
                    "complete" -> {
                        val r = before!!; val now = System.currentTimeMillis()
                        val next = if(r.unit == RepeatUnit.AFTER_DONE_DAYS)
                            Instant.ofEpochMilli(now).atZone(ZoneId.of(r.zone)).plusDays(r.every.toLong()).toInstant().toEpochMilli() else r.nextAt
                        store.save(r.copy(nextAt = next, done = r.unit == RepeatUnit.NONE, lastCompletedAt = now, snoozeAt = 0))
                    }
                    else -> error("درخواست ناشناخته")
                }
                result = JSONObject().put("ok", true).put("reminder", after?.let { row(it) } ?: JSONObject.NULL)
                db.execSQL("INSERT INTO desktop_receipts (op,result) VALUES (?,?)", arrayOf(op, result.toString()))
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
            before?.let { ReminderAlarms.cancel(c, it) }; after?.let { ReminderAlarms.schedule(c, it) }
            WidgetUpdater.update(c)
            c.sendBroadcast(Intent("com.yadavard.app.DESKTOP_CHANGED").setPackage(c.packageName))
            return result
        }
    }
}

class DesktopSyncService : Service() {
    private var server: ServerSocket? = null
    private val executor = Executors.newSingleThreadExecutor()
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if(intent?.action == "stop") { stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("desktop_sync", "اتصال کامپیوتر", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 7001, Intent(this, DesktopSyncActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 7002, Intent(this, DesktopSyncService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)
        val notice = Notification.Builder(this, "desktop_sync").setSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle("یادار • اتصال کامپیوتر فعال است").setContentText("فقط در شبکهٔ مورد اعتماد استفاده کنید")
            .setContentIntent(open).setOngoing(true).addAction(Notification.Action.Builder(null, "توقف", stop).build()).build()
        if(Build.VERSION.SDK_INT >= 29) startForeground(7001, notice, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        else startForeground(7001, notice)
        if(server == null) {
            try {
                server = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(DesktopSync.PORT), 8) }
                DesktopSync.running = true; DesktopSync.status = ""
                executor.execute {
                    while(DesktopSync.running) try { server?.accept()?.use { handle(it) } ?: break }
                    catch(_: Exception) { if(server?.isClosed != false) break }
                }
            } catch(e: Exception) { DesktopSync.status = "اتصال شروع نشد: ${e.message}"; stopSelf() }
        }
        return START_NOT_STICKY
    }
    private fun handle(socket: Socket) {
        socket.soTimeout = 5000
        val input = socket.getInputStream().buffered()
        fun line(): String {
            val out = StringBuilder()
            while(true) { val n = input.read(); require(n >= 0); if(n == 10) return out.toString().trimEnd('\r'); require(out.length < 4096); out.append(n.toChar()) }
        }
        var origin = ""
        fun send(code: Int, body: String) {
            val bytes = body.toByteArray(Charsets.UTF_8)
            val cors = if(origin.startsWith("chrome-extension://") && origin.matches(Regex("chrome-extension://[a-p]{32}")))
                "Access-Control-Allow-Origin: $origin\r\nVary: Origin\r\n" else ""
            val head = "HTTP/1.1 $code ${if(code == 200) "OK" else "Error"}\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\nCache-Control: no-store\r\n${cors}Access-Control-Allow-Methods: POST, OPTIONS\r\nAccess-Control-Allow-Headers: Content-Type\r\nAccess-Control-Allow-Private-Network: true\r\n\r\n"
            socket.getOutputStream().apply { write(head.toByteArray(Charsets.US_ASCII)); write(bytes); flush() }
        }
        try {
            require(socket.inetAddress.isSiteLocalAddress || socket.inetAddress.isLoopbackAddress)
            val first = line().split(' '); require(first.size == 3 && first[1] == "/v1")
            var length = 0
            var headerBytes = 0
            while(true) {
                val l = line(); if(l.isEmpty()) break; headerBytes += l.length; require(headerBytes < 16384)
                val name = l.substringBefore(':').lowercase(); val value = l.substringAfter(':').trim()
                when(name) { "origin" -> origin = value; "content-length" -> length = value.toInt(); "transfer-encoding" -> error("Unsupported") }
            }
            if(origin.isNotEmpty() && !origin.matches(Regex("chrome-extension://[a-p]{32}"))) { send(403, "{}"); return }
            if(first[0] == "OPTIONS") { send(200, "{}"); return }
            require(first[0] == "POST" && length in 1..65536)
            val data = ByteArray(length); var read = 0
            while(read < length) { val n = input.read(data, read, length-read); require(n>0); read += n }
        val payload = try { DesktopSync.open(this, JSONObject(String(data, Charsets.UTF_8))) } catch(_: Exception) { send(401, "{}"); return }
        if(payload.optString("requestId").length !in 16..100) { send(400, "{}"); return }
            val reply = try { DesktopSync.request(this, payload) } catch(e: Exception) { JSONObject().put("error", e.message ?: "خطای درخواست") }
            reply.put("requestId", payload.getString("requestId"))
            send(200, DesktopSync.seal(this, reply).toString())
        } catch(_: Exception) { runCatching { send(400, "{}") } }
    }
    override fun onDestroy() { DesktopSync.running = false; runCatching { server?.close() }; executor.shutdownNow(); super.onDestroy() }
}

class DesktopSyncActivity : Activity() {
    private lateinit var info: TextView
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val tick = object : Runnable { override fun run() { render(); handler.postDelayed(this, 1500) } }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val density = resources.displayMetrics.density
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding((24*density).toInt(), (32*density).toInt(), (24*density).toInt(), 20); layoutDirection = android.view.View.LAYOUT_DIRECTION_RTL }
        fun label(s: String, size: Float = 17f) = TextView(this).apply { text = s; textSize = size; setTextColor(Color.rgb(35,28,60)); setPadding(0,12,0,12); box.addView(this) }
        label("اتصال یادار به کامپیوتر", 25f)
        label("گوشی و کامپیوتر را به یک وای‌فای وصل کنید. اتصال در پس‌زمینه با اعلان فعال می‌ماند؛ بعد از راه‌اندازی مجدد گوشی باید دوباره آن را روشن کنید. انتقال داده با کد اختصاصی رمزگذاری می‌شود.")
        info = label("")
        fun button(text: String, click: () -> Unit) { box.addView(Button(this).apply { this.text = text; setOnClickListener { click() } }) }
        button("شروع اتصال") {
            if(Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7001)
            try { startForegroundService(Intent(this, DesktopSyncService::class.java)) }
            catch(e: Exception) { DesktopSync.status = e.message ?: "شروع نشد" }
        }
        button("کپی اطلاعات اتصال") {
            val addr = DesktopSync.addresses().firstOrNull()
            if(addr == null) Toast.makeText(this, "ابتدا به وای‌فای متصل شوید", Toast.LENGTH_LONG).show()
            else { val data = JSONObject().put("url", addr).put("key", DesktopSync.secret(this)).toString()
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Yadar pairing", data))
                Toast.makeText(this, "در بخش اتصال افزونه وارد کنید؛ این کد را خصوصی نگه دارید", Toast.LENGTH_LONG).show() }
        }
        button("توقف اتصال") { stopService(Intent(this, DesktopSyncService::class.java)) }
        button("تغییر کد و قطع دسترسی کامپیوترها") {
            AlertDialog.Builder(this).setMessage("کد قبلی غیرفعال شود؟ باید افزونه را دوباره متصل کنید.")
                .setPositiveButton("تغییر کد") { _, _ -> DesktopSync.reset(this); render() }.setNegativeButton("انصراف", null).show()
        }
        label("اگر اتصال برقرار نشد، VPN را بررسی کنید و از وای‌فای مهمان استفاده نکنید. ممکن است محدودیت باتری گوشی سرویس را متوقف کند. اعلان یادآوری‌های گوشی مستقل از اتصال کامپیوتر ادامه دارد.", 14f)
        box.addView(Button(this).apply { text = "بازگشت"; setOnClickListener { finish() } })
        setContentView(ScrollView(this).apply { addView(box) })
    }
    private fun render() { info.text = "${if(DesktopSync.running) "● فعال" else "○ خاموش"}\n${DesktopSync.status}\n${DesktopSync.addresses().joinToString("\n")}\n\nکد اتصال:\n${DesktopSync.secret(this)}"; info.setTextIsSelectable(true) }
    override fun onResume() { super.onResume(); handler.post(tick) }
    override fun onPause() { handler.removeCallbacks(tick); super.onPause() }
}
