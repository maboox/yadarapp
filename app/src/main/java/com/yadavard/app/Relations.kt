package com.yadavard.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

/**
 * Relationships (a feature you switch on in Settings → Features): the people you want to stay in touch with, in levels
 * ("every week", "every two weeks", "only on Eids and birthdays"…). Each person has one due day, counted from your last
 * contact; they do not fill the reminder list. A daily summary says who is due, late ones show on Home, and the stats say
 * how on time you were. Everything stays on the phone (encrypted if cloud sync is on) and never goes to groups.
 */
object Relations {
    var tick by mutableIntStateOf(0)
        private set

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("relations", Context.MODE_PRIVATE)
    private fun store(context: Context) = Repo.store(context)
    private fun zone() = ZoneId.systemDefault()

    /** Lets screens read again (after the cloud brought something). */
    fun refresh() { tick++ }

    fun enabled(context: Context): Boolean = prefs(context).getBoolean("on", false)
    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("on", on).apply()
        tick++
        schedule(context)
    }

    // ---------------- levels ----------------

    fun levels(context: Context): List<RelLevel> {
        val raw = prefs(context).getString("levels", null) ?: return RelationsLogic.defaultLevels()
        return runCatching { levelsFromJson(JSONArray(raw)) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: RelationsLogic.defaultLevels()
    }

    fun saveLevels(context: Context, list: List<RelLevel>) {
        prefs(context).edit().putString("levels", levelsJson(list).toString()).putLong("levels_at", System.currentTimeMillis()).apply()
        changed(context)
    }

    fun levelsJson(list: List<RelLevel>): JSONArray = JSONArray().apply {
        list.forEach { l ->
            put(JSONObject().put("id", l.id).put("name", l.name).put("emoji", l.emoji).put("every", l.everyDays)
                .put("occ", JSONArray(l.occasions)).put("birthday", l.birthday).put("kinds", l.kinds))
        }
    }

    fun levelsFromJson(a: JSONArray): List<RelLevel> = (0 until minOf(a.length(), 40)).mapNotNull { i ->
        val o = a.optJSONObject(i) ?: return@mapNotNull null
        val id = o.optString("id").ifBlank { return@mapNotNull null }
        val occ = o.optJSONArray("occ")?.let { arr -> (0 until arr.length()).map { arr.optString(it) }.filter { RelationsLogic.parseKey(it) != null } }.orEmpty()
        RelLevel(id, o.optString("name").take(40).ifBlank { id }, o.optString("emoji").take(4).ifBlank { "👤" },
            o.optInt("every").coerceIn(0, 3650), occ, o.optBoolean("birthday"), o.optInt("kinds", 7).coerceIn(1, 7))
    }

    fun newLevelId(): String = "l" + java.util.UUID.randomUUID().toString().take(8)

    // ---------------- settings of the daily summary ----------------

    fun digestOn(context: Context) = prefs(context).getBoolean("digest", true)
    fun setDigestOn(context: Context, on: Boolean) { prefs(context).edit().putBoolean("digest", on).apply(); schedule(context) }
    /** Minutes after midnight. */
    fun digestMinutes(context: Context) = prefs(context).getInt("digest_at", 9 * 60)
    fun setDigestMinutes(context: Context, m: Int) { prefs(context).edit().putInt("digest_at", m).apply(); schedule(context) }

    // ---------------- people ----------------

    fun people(context: Context): List<Person> = runCatching { store(context).people() }.getOrDefault(emptyList())

    fun items(context: Context, today: LocalDate = LocalDate.now(zone())): List<RelationsLogic.Item> =
        RelationsLogic.items(people(context), levels(context), today, zone())

    fun logs(context: Context, personId: Long? = null, since: Long = 0): List<ContactLog> = runCatching { store(context).logs(personId, since) }.getOrDefault(emptyList())

    /** How many people are late (for the badge on Home). */
    fun lateCount(context: Context): Int = items(context).count { it.status == RelationsLogic.Status.LATE }

    private fun changed(context: Context) {
        tick++
        CloudSync.soon(context)
        Backup.scheduleAuto(context)
    }

    fun save(context: Context, p: Person): Person = store(context).savePerson(p).also { changed(context) }

    fun delete(context: Context, p: Person) { store(context).deletePerson(p.id); changed(context) }

    /** Adds several people at once (from the contacts or a spoken list); a name already there is not added twice. */
    fun addMany(context: Context, list: List<Person>): Int {
        val have = people(context).map { it.name.trim().lowercase() }.toMutableSet()
        var added = 0
        list.forEach { p -> if (p.name.isNotBlank() && have.add(p.name.trim().lowercase())) { store(context).savePerson(p); added++ } }
        if (added > 0) changed(context)
        return added
    }

    /**
     * Records that you kept in touch with [p] now in the way [kind]. It is DONE when it is on the due day or before, LATE
     * from the next day. Returns the person as it was before, for "Undo".
     */
    fun contact(context: Context, p: Person, kind: ContactKind, now: Long = System.currentTimeMillis()): Person {
        val level = levels(context).firstOrNull { it.id == p.levelId }
        val today = RelationsLogic.day(now, zone())
        val due = level?.let { RelationsLogic.nextDue(p, it, today, zone()) } ?: today
        store(context).addLog(ContactLog(personId = p.id, personUid = p.uid, at = now, dueDay = due.toEpochDay(), kind = kind.name,
            outcome = RelationsLogic.outcome(today, due), levelId = p.levelId))
        store(context).savePerson(p.copy(lastAt = now, snoozeDay = 0))
        changed(context)
        return p
    }

    /** "Not this time": counted as missed; an occasion is let go, a gap starts again from today. */
    fun skip(context: Context, p: Person, now: Long = System.currentTimeMillis()): Person {
        val level = levels(context).firstOrNull { it.id == p.levelId }
        val today = RelationsLogic.day(now, zone())
        val due = level?.let { RelationsLogic.nextDue(p, it, today, zone()) } ?: today
        store(context).addLog(ContactLog(personId = p.id, personUid = p.uid, at = now, dueDay = due.toEpochDay(), kind = "SKIP",
            outcome = "MISSED", levelId = p.levelId))
        // a skipped gap counts again from now; a skipped occasion is let go
        val gap = level?.let { RelationsLogic.intervalDue(p, it, zone()) }?.let { it == due } == true
        store(context).savePerson(p.copy(baseAt = if (gap) now else p.baseAt, skipOcc = if (gap) p.skipOcc else due.toEpochDay(), snoozeDay = 0))
        changed(context)
        return p
    }

    fun snooze(context: Context, p: Person, days: Int = 1) {
        store(context).savePerson(p.copy(snoozeDay = LocalDate.now(zone()).plusDays(days.toLong()).toEpochDay()))
        changed(context)
    }

    /** Takes back the last contact or skip of a person and puts the person back as [before]. */
    fun undo(context: Context, before: Person) {
        store(context).removeLastLog(before.id)
        store(context).savePerson(before)
        changed(context)
    }

    // ---------------- opening the other apps ----------------

    /** The number as international digits ("0912…" → "98912…"), for WhatsApp and Telegram links. */
    fun intlDigits(phone: String): String {
        var d = phone.filter { it.isDigit() }
        if (d.startsWith("00")) d = d.drop(2) else if (d.startsWith("0")) d = "98" + d.drop(1)
        return d
    }

    fun open(context: Context, uri: String, action: String = Intent.ACTION_VIEW): Boolean =
        runCatching { context.startActivity(Intent(action, android.net.Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

    // ---------------- cloud copy and backup ----------------

    fun personJson(p: Person, logs: List<ContactLog>): JSONObject = JSONObject()
        .put("name", p.name).put("phone", p.phone).put("contactKey", p.contactKey).put("level", p.levelId).put("lastAt", p.lastAt)
        .put("baseAt", p.baseAt).put("skipOcc", p.skipOcc).put("snoozeDay", p.snoozeDay).put("birth", p.birth).put("note", p.note)
        .put("createdAt", p.createdAt).put("ownEvery", p.ownEvery).put("occasions", JSONArray(p.occasions)).put("ownOcc", p.ownOccasions)
        .put("log", JSONArray().apply {
            logs.take(60).forEach { l -> put(JSONObject().put("at", l.at).put("due", l.dueDay).put("kind", l.kind).put("outcome", l.outcome).put("level", l.levelId)) }
        })

    fun personFromJson(o: JSONObject, id: Long = 0, uid: String = "", updatedAt: Long = 0): Person? {
        val name = o.optString("name").trim().take(80).ifBlank { return null }
        return Person(id = id, uid = uid, name = name, phone = o.optString("phone").take(40), contactKey = o.optString("contactKey").take(200),
            levelId = o.optString("level"), lastAt = o.optLong("lastAt"), baseAt = o.optLong("baseAt"), skipOcc = o.optLong("skipOcc"),
            snoozeDay = o.optLong("snoozeDay"), birth = o.optString("birth").takeIf { RelationsLogic.parseKey(it) != null }.orEmpty(),
            ownEvery = o.optInt("ownEvery").coerceIn(0, 3650),
            occasions = o.optJSONArray("occasions")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it == RelationsLogic.BIRTHDAY || RelationsLogic.parseKey(it) != null } }.orEmpty(),
            ownOccasions = o.optBoolean("ownOcc"),
            note = o.optString("note").take(500), createdAt = o.optLong("createdAt", System.currentTimeMillis()), updatedAt = updatedAt)
    }

    fun logsFromJson(o: JSONObject): List<ContactLog> = o.optJSONArray("log")?.let { a ->
        (0 until minOf(a.length(), 200)).mapNotNull { i ->
            val l = a.optJSONObject(i) ?: return@mapNotNull null
            ContactLog(personId = 0, personUid = "", at = l.optLong("at"), dueDay = l.optLong("due"), kind = l.optString("kind"),
                outcome = l.optString("outcome").takeIf { it in listOf("DONE", "LATE", "MISSED") } ?: "DONE", levelId = l.optString("level"))
        }
    }.orEmpty()

    /** Everything for the backup file. */
    fun exportJson(context: Context): JSONObject? {
        val list = people(context)
        if (list.isEmpty() && prefs(context).getString("levels", null) == null) return null
        return JSONObject().put("levels", levelsJson(levels(context))).put("people", JSONArray().apply {
            list.forEach { p -> put(personJson(p, logs(context, p.id)).put("uid", p.uid)) }
        })
    }

    /** From a backup file: levels are taken when this phone has none of its own; people that are not there yet are added. */
    fun importJson(context: Context, o: JSONObject) {
        if (prefs(context).getString("levels", null) == null) o.optJSONArray("levels")?.let { a ->
            runCatching { levelsFromJson(a) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { prefs(context).edit().putString("levels", levelsJson(it).toString()).apply() }
        }
        val s = store(context)
        val have = s.people().map { it.uid }.toSet()
        val arr = o.optJSONArray("people") ?: return
        for (i in 0 until minOf(arr.length(), 5000)) {
            val j = arr.optJSONObject(i) ?: continue
            val uid = j.optString("uid").ifBlank { newUid() }
            if (uid in have) continue
            val p = personFromJson(j, uid = uid) ?: continue
            val saved = s.savePerson(p)
            s.replaceLogs(saved.id, saved.uid, logsFromJson(j))
        }
        tick++
    }

    // ---------------- the daily summary ----------------

    private const val NOTIFICATION = 71_301
    private const val ACTION = "com.yadavard.app.relations.DIGEST"

    private fun pending(context: Context) = PendingIntent.getBroadcast(context, 71_302,
        Intent(context, RelationsReceiver::class.java).setAction(ACTION), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Sets (or cancels) the next daily summary. Safe to call often. */
    fun schedule(context: Context) {
        val app = context.applicationContext
        val alarms = app.getSystemService(AlarmManager::class.java)
        if (!enabled(app) || !digestOn(app)) { alarms.cancel(pending(app)); return }
        val now = java.time.ZonedDateTime.now(zone())
        val m = digestMinutes(app)
        var at = now.toLocalDate().atTime(m / 60, m % 60).atZone(zone())
        if (!at.isAfter(now)) at = at.plusDays(1)
        runCatching { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toInstant().toEpochMilli(), pending(app)) }
    }

    /** Posts the summary (when someone is due) and sets the next one. */
    fun fire(context: Context) {
        val app = context.applicationContext
        try {
            if (!enabled(app) || !digestOn(app)) return
            val today = LocalDate.now(zone())
            val due = RelationsLogic.todayList(items(app, today), today)
            val fa = Prefs.language(app) == AppLanguage.FA
            val text = RelationsLogic.digestText(due, today, fa) ?: return
            Notifier.ensureChannels(app)
            val open = PendingIntent.getActivity(app, NOTIFICATION, Intent(app, MainActivity::class.java).apply {
                action = WidgetCommands.RELATIONS
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val title = if (fa) "امروز با ${due.size.toString().let { Dates.digits(it, AppLanguage.FA) }} نفر در ارتباط باش" else "Keep in touch with ${due.size} today"
            val n = NotificationCompat.Builder(app, Notifier.CHANNEL_QUIET).setSmallIcon(R.drawable.ic_stat_reminder)
                .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open).setAutoCancel(true).build()
            Notifier.post(app, NOTIFICATION, n)
        } finally { schedule(app) }
    }
}

/** The daily summary of who to keep in touch with. */
class RelationsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try { AppDisplay.load(context); Relations.fire(context) } finally { pending.finish() }
        }.start()
    }
}
