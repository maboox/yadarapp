package com.yadavard.app

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId

/**
 * Local SQLite storage. Version 5 replaced the older schema; version 6 adds "missed" counters and the
 * outcome history in place, keeping every row.
 */
class ReminderStore(context: Context) : SQLiteOpenHelper(context, "reminders.db", null, 12) {
    override fun onCreate(db: SQLiteDatabase) { createTable(db); createHistory(db); createNotes(db); addSyncColumns(db); createTxns(db); createRelations(db); createMeds(db) }

    // Safety net: the statistics table must exist whatever path the database took to get here.
    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        if (!db.isReadOnly) runCatching { createHistory(db); createNotes(db); createGone(db); createTxns(db); createRelations(db); createMeds(db) }
    }

    /** 7 → 8: what cloud sync and groups need; every existing row gets its own stable id. */
    private fun addSyncColumns(db: SQLiteDatabase) {
        for (sql in listOf(
            "ALTER TABLE reminders ADD COLUMN uid TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE reminders ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE reminders ADD COLUMN group_id TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE reminders ADD COLUMN g_assignee TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE reminders ADD COLUMN g_mode TEXT NOT NULL DEFAULT 'one'",
            "ALTER TABLE reminders ADD COLUMN g_notify INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE reminders ADD COLUMN g_done TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE notes ADD COLUMN uid TEXT NOT NULL DEFAULT ''",
        )) runCatching { db.execSQL(sql) }
        db.execSQL("UPDATE reminders SET uid = lower(hex(randomblob(16))) WHERE uid = ''")
        db.execSQL("UPDATE reminders SET updated_at = created_at WHERE updated_at = 0")
        db.execSQL("UPDATE notes SET uid = lower(hex(randomblob(16))) WHERE uid = ''")
        createGone(db)
    }

    /** Money: one row per entry of income or expense (9: new). */
    private fun createTxns(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS transactions (
            id INTEGER PRIMARY KEY AUTOINCREMENT, uid TEXT NOT NULL DEFAULT '', amount INTEGER NOT NULL, income INTEGER NOT NULL DEFAULT 0,
            category TEXT NOT NULL DEFAULT 'other', note TEXT NOT NULL DEFAULT '', happened_at INTEGER NOT NULL,
            created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL DEFAULT 0)""")
        db.execSQL("CREATE INDEX IF NOT EXISTS txn_time ON transactions(happened_at)")
    }

    /** Relationships: the people to keep in touch with and every contact (or skip) you logged (11: new). */
    private fun createRelations(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS rel_people (
            id INTEGER PRIMARY KEY AUTOINCREMENT, uid TEXT NOT NULL DEFAULT '', name TEXT NOT NULL, phone TEXT NOT NULL DEFAULT '',
            contact_key TEXT NOT NULL DEFAULT '', level_id TEXT NOT NULL DEFAULT '', last_at INTEGER NOT NULL DEFAULT 0,
            base_at INTEGER NOT NULL DEFAULT 0, skip_occ INTEGER NOT NULL DEFAULT 0, snooze_day INTEGER NOT NULL DEFAULT 0,
            birth TEXT NOT NULL DEFAULT '', note TEXT NOT NULL DEFAULT '', created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL DEFAULT 0,
            own_every INTEGER NOT NULL DEFAULT 0, occasions TEXT NOT NULL DEFAULT '', own_occ INTEGER NOT NULL DEFAULT 0)""")
        // 11 → 12: what a person can have of their own
        for (sql in listOf("ALTER TABLE rel_people ADD COLUMN own_every INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE rel_people ADD COLUMN occasions TEXT NOT NULL DEFAULT ''", "ALTER TABLE rel_people ADD COLUMN own_occ INTEGER NOT NULL DEFAULT 0")) runCatching { db.execSQL(sql) }
        db.execSQL("""CREATE TABLE IF NOT EXISTS rel_log (
            id INTEGER PRIMARY KEY AUTOINCREMENT, person_id INTEGER NOT NULL, person_uid TEXT NOT NULL DEFAULT '', at INTEGER NOT NULL,
            due_day INTEGER NOT NULL DEFAULT 0, kind TEXT NOT NULL, outcome TEXT NOT NULL, level_id TEXT NOT NULL DEFAULT '')""")
        db.execSQL("CREATE INDEX IF NOT EXISTS rel_log_person ON rel_log(person_id)")
    }

    /** Medicine: the medicines (with times, schedule and stock) and every dose taken, skipped or missed (12: new). */
    private fun createMeds(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS meds (
            id INTEGER PRIMARY KEY AUTOINCREMENT, uid TEXT NOT NULL DEFAULT '', name TEXT NOT NULL, form TEXT NOT NULL DEFAULT 'PILL',
            strength TEXT NOT NULL DEFAULT '', unit TEXT NOT NULL DEFAULT '', times TEXT NOT NULL DEFAULT '', schedule TEXT NOT NULL DEFAULT 'EVERY_N',
            every_n INTEGER NOT NULL DEFAULT 1, weekdays INTEGER NOT NULL DEFAULT 0, start_day INTEGER NOT NULL DEFAULT 0, end_day INTEGER NOT NULL DEFAULT 0,
            stock REAL NOT NULL DEFAULT 0, low_days INTEGER NOT NULL DEFAULT 5, pack_size REAL NOT NULL DEFAULT 0, food TEXT NOT NULL DEFAULT 'ANY',
            note TEXT NOT NULL DEFAULT '', active INTEGER NOT NULL DEFAULT 1, nag_min INTEGER NOT NULL DEFAULT 0,
            created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL DEFAULT 0)""")
        db.execSQL("""CREATE TABLE IF NOT EXISTS med_log (
            id INTEGER PRIMARY KEY AUTOINCREMENT, med_id INTEGER NOT NULL, med_uid TEXT NOT NULL DEFAULT '', scheduled_at INTEGER NOT NULL DEFAULT 0,
            at INTEGER NOT NULL, dose REAL NOT NULL DEFAULT 0, status TEXT NOT NULL)""")
        db.execSQL("CREATE INDEX IF NOT EXISTS med_log_med ON med_log(med_id, scheduled_at)")
    }

    /** Reminders and notes deleted here that the cloud copy still has to hear about. */
    private fun createGone(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS sync_gone (uid TEXT PRIMARY KEY, kind TEXT NOT NULL, at INTEGER NOT NULL)")
    }

    private fun createNotes(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS notes (
            id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, body TEXT NOT NULL DEFAULT '',
            color INTEGER NOT NULL DEFAULT 0, pinned INTEGER NOT NULL DEFAULT 0,
            created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)""")
    }

    private fun createHistory(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS history (
            id INTEGER PRIMARY KEY AUTOINCREMENT, reminder_id INTEGER NOT NULL, title TEXT NOT NULL,
            category TEXT NOT NULL, repeating INTEGER NOT NULL DEFAULT 0, occurrence_at INTEGER NOT NULL,
            outcome TEXT NOT NULL, recorded_at INTEGER NOT NULL)""")
        db.execSQL("CREATE INDEX IF NOT EXISTS history_time ON history(recorded_at)")
    }

    private fun createTable(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE reminders (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            title TEXT NOT NULL, note TEXT NOT NULL DEFAULT '',
            category TEXT NOT NULL DEFAULT 'GENERAL', important INTEGER NOT NULL DEFAULT 0,
            alert_style TEXT NOT NULL DEFAULT 'NOTIFICATION',
            first_at INTEGER NOT NULL, next_at INTEGER NOT NULL,
            unit TEXT NOT NULL, every_n INTEGER NOT NULL DEFAULT 1, weekdays INTEGER NOT NULL DEFAULT 0,
            month_day INTEGER NOT NULL DEFAULT 0, offset_days INTEGER NOT NULL DEFAULT 0, until_at INTEGER,
            lead_minutes INTEGER NOT NULL DEFAULT 0, nag_minutes INTEGER NOT NULL DEFAULT 0,
            zone TEXT NOT NULL, calendar_type TEXT NOT NULL DEFAULT 'PERSIAN',
            done INTEGER NOT NULL DEFAULT 0, completed_at INTEGER NOT NULL DEFAULT 0,
            completed_count INTEGER NOT NULL DEFAULT 0,
            pending_at INTEGER NOT NULL DEFAULT 0, alerted_at INTEGER NOT NULL DEFAULT 0,
            snooze_at INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL DEFAULT 0,
            missed_count INTEGER NOT NULL DEFAULT 0, missed INTEGER NOT NULL DEFAULT 0)""")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion >= 5) {
            // 5 → 6: new columns and the history table; existing rows stay untouched.
            runCatching { db.execSQL("ALTER TABLE reminders ADD COLUMN missed_count INTEGER NOT NULL DEFAULT 0") }
            runCatching { db.execSQL("ALTER TABLE reminders ADD COLUMN missed INTEGER NOT NULL DEFAULT 0") }
            runCatching { db.execSQL("ALTER TABLE reminders ADD COLUMN offset_days INTEGER NOT NULL DEFAULT 0") }
            createHistory(db)
            createNotes(db)
            addSyncColumns(db)
            createTxns(db)
            createRelations(db)
            createMeds(db)
            return
        }
        // Older versions (1-4) all used a "reminders" table with a subset of these columns.
        val migrated = mutableListOf<Reminder>()
        runCatching {
            db.rawQuery("SELECT * FROM reminders", null).use { c ->
                fun long(name: String): Long = c.getColumnIndex(name).let { if (it < 0 || c.isNull(it)) 0L else c.getLong(it) }
                fun str(name: String): String? = c.getColumnIndex(name).let { if (it < 0 || c.isNull(it)) null else c.getString(it) }
                while (c.moveToNext()) {
                    if (long("cloud_deleted") != 0L) continue
                    val unit = runCatching { RepeatUnit.valueOf(str("unit") ?: "NONE") }.getOrDefault(RepeatUnit.NONE)
                    val firedAt = long("fired_at")
                    var nextAt = long("next_at")
                    var pendingAt = 0L
                    val done = long("done") == 1L
                    if (!done && nextAt == 0L && firedAt > 0) {
                        pendingAt = firedAt
                        if (unit == RepeatUnit.NONE || unit == RepeatUnit.AFTER_DONE_DAYS) nextAt = firedAt
                    }
                    val untilIndex = c.getColumnIndex("until_at")
                    migrated += Reminder(
                        id = long("id"), title = str("title") ?: continue, note = str("note").orEmpty(),
                        firstAt = long("first_at"), nextAt = nextAt, unit = unit,
                        every = long("every_n").toInt().coerceAtLeast(1), weekdays = long("weekdays").toInt(),
                        monthDay = long("month_day").toInt(),
                        untilAt = if (untilIndex < 0 || c.isNull(untilIndex)) null else c.getLong(untilIndex),
                        leadMinutes = long("lead_minutes").toInt(), zone = str("zone") ?: ZoneId.systemDefault().id,
                        calendar = runCatching { CalendarSystem.valueOf(str("calendar_type") ?: "PERSIAN") }.getOrDefault(CalendarSystem.PERSIAN),
                        done = done, completedAt = long("completed_at"), pendingAt = pendingAt,
                        alertedAt = if (pendingAt > 0) firedAt else 0, snoozeAt = long("snooze_at"))
                }
            }
        }
        db.execSQL("DROP TABLE IF EXISTS reminders")
        db.execSQL("DROP TABLE IF EXISTS reminders_local")
        createTable(db)
        createHistory(db)
        createNotes(db)
        addSyncColumns(db)
        migrated.forEach { db.insertOrThrow("reminders", null, values(it.copy(uid = newUid())).apply { put("id", it.id) }) }
    }

    private fun values(r: Reminder) = ContentValues().apply {
        put("title", r.title); put("note", r.note); put("category", r.category)
        put("important", if (r.important) 1 else 0); put("alert_style", r.alertStyle.name)
        put("first_at", r.firstAt); put("next_at", r.nextAt); put("unit", r.unit.name)
        put("every_n", r.every); put("weekdays", r.weekdays); put("month_day", r.monthDay); put("offset_days", r.offsetDays)
        if (r.untilAt == null) putNull("until_at") else put("until_at", r.untilAt)
        put("lead_minutes", r.leadMinutes); put("nag_minutes", r.nagMinutes)
        put("zone", r.zone); put("calendar_type", r.calendar.name)
        put("done", if (r.done) 1 else 0); put("completed_at", r.completedAt); put("completed_count", r.completedCount)
        put("pending_at", r.pendingAt); put("alerted_at", r.alertedAt); put("snooze_at", r.snoozeAt)
        put("created_at", r.createdAt); put("missed_count", r.missedCount); put("missed", if (r.missed) 1 else 0)
        put("uid", r.uid); put("updated_at", r.updatedAt); put("group_id", r.groupId); put("g_assignee", r.assignee)
        put("g_mode", r.groupMode); put("g_notify", if (r.notifyOthers) 1 else 0); put("g_done", r.doneBy)
    }

    /**
     * Saves [r]. [touch] marks it changed now (so cloud sync sends it); a copy that came from the cloud or a group
     * keeps its own time.
     */
    @Synchronized
    fun save(r0: Reminder, touch: Boolean = true): Reminder {
        val r = r0.copy(uid = r0.uid.ifEmpty { newUid() }, updatedAt = if (touch) System.currentTimeMillis() else r0.updatedAt)
        val db = writableDatabase
        if (r.id == 0L) return r.copy(id = db.insertOrThrow("reminders", null, values(r)))
        val updated = db.update("reminders", values(r), "id=?", arrayOf(r.id.toString()))
        if (updated == 0) db.insertOrThrow("reminders", null, values(r).apply { put("id", r.id) })
        return r
    }

    @Synchronized
    fun delete(id: Long) {
        // the cloud copy has to hear about it (group reminders are handled by the group)
        get(id)?.takeIf { !it.inGroup && it.uid.isNotEmpty() }?.let { gone(it.uid, "reminder") }
        writableDatabase.delete("reminders", "id=?", arrayOf(id.toString()))
    }

    fun gone(uid: String, kind: String) {
        writableDatabase.insertWithOnConflict("sync_gone", null, ContentValues().apply { put("uid", uid); put("kind", kind); put("at", System.currentTimeMillis()) },
            SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Deleted items not sent to the cloud yet: uid → kind. */
    fun goneList(): Map<String, String> = readableDatabase.query("sync_gone", null, null, null, null, null, null).use { c ->
        buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
    }

    @Synchronized
    fun forgetGone(uids: Collection<String>) = uids.forEach { writableDatabase.delete("sync_gone", "uid=?", arrayOf(it)) }

    fun byUid(uid: String): Reminder? = readableDatabase.query("reminders", null, "uid=?", arrayOf(uid), null, null, null).use { c ->
        if (c.moveToFirst()) read(c) else null
    }

    /** Group reminders (kept apart from your own: they never show in the home list, stats or points). */
    fun groupItems(groupId: String? = null): List<Reminder> = readableDatabase.query("reminders", null,
        if (groupId == null) "group_id != ''" else "group_id = ?", groupId?.let { arrayOf(it) }, null, null, "next_at ASC").use { c ->
        buildList { while (c.moveToNext()) add(read(c)) }
    }

    @Synchronized
    fun deleteGroup(groupId: String) { writableDatabase.delete("reminders", "group_id = ?", arrayOf(groupId)) }

    fun get(id: Long): Reminder? = readableDatabase.query("reminders", null, "id=?", arrayOf(id.toString()),
        null, null, null).use { c -> if (c.moveToFirst()) read(c) else null }

    /** Your own reminders (not those of groups). */
    fun all(): List<Reminder> = readableDatabase.query("reminders", null, "group_id = ''", null, null, null, "next_at ASC").use { c ->
        buildList { while (c.moveToNext()) add(read(c)) }
    }

    private fun read(c: Cursor): Reminder {
        fun long(name: String) = c.getLong(c.getColumnIndexOrThrow(name))
        fun int(name: String) = c.getInt(c.getColumnIndexOrThrow(name))
        fun str(name: String) = c.getString(c.getColumnIndexOrThrow(name))
        fun opt(name: String) = c.optString(name)
        val until = c.getColumnIndexOrThrow("until_at")
        return Reminder(
            id = long("id"), title = str("title"), note = str("note"),
            category = str("category")?.takeIf { it.isNotBlank() } ?: CategoryGuess.GENERAL,
            important = int("important") == 1,
            alertStyle = runCatching { AlertStyle.valueOf(str("alert_style")) }.getOrDefault(AlertStyle.NOTIFICATION),
            firstAt = long("first_at"), nextAt = long("next_at"),
            unit = runCatching { RepeatUnit.valueOf(str("unit")) }.getOrDefault(RepeatUnit.NONE),
            every = int("every_n"), weekdays = int("weekdays"), monthDay = int("month_day"),
            offsetDays = c.getColumnIndex("offset_days").let { if (it < 0) 0 else c.getInt(it) },
            untilAt = if (c.isNull(until)) null else c.getLong(until),
            leadMinutes = int("lead_minutes"), nagMinutes = int("nag_minutes"), zone = str("zone"),
            calendar = runCatching { CalendarSystem.valueOf(str("calendar_type")) }.getOrDefault(CalendarSystem.PERSIAN),
            done = int("done") == 1, completedAt = long("completed_at"), completedCount = int("completed_count"),
            pendingAt = long("pending_at"), alertedAt = long("alerted_at"), snoozeAt = long("snooze_at"),
            createdAt = long("created_at"), missedCount = int("missed_count"), missed = int("missed") == 1,
            uid = opt("uid"), updatedAt = c.getColumnIndex("updated_at").let { if (it < 0) 0L else c.getLong(it) },
            groupId = opt("group_id"), assignee = opt("g_assignee"), groupMode = opt("g_mode").ifEmpty { "one" },
            notifyOthers = c.getColumnIndex("g_notify").let { it >= 0 && c.getInt(it) == 1 }, doneBy = opt("g_done"))
    }

    private fun Cursor.optString(name: String): String = getColumnIndex(name).let { if (it < 0 || isNull(it)) "" else getString(it) }

    @Synchronized
    fun saveNote(n0: Note): Note {
        val n = n0.copy(uid = n0.uid.ifEmpty { newUid() })
        val v = ContentValues().apply {
            put("title", n.title); put("body", n.body); put("color", n.color); put("pinned", if (n.pinned) 1 else 0)
            put("created_at", n.createdAt); put("updated_at", n.updatedAt); put("uid", n.uid)
        }
        val db = writableDatabase
        if (n.id == 0L) return n.copy(id = db.insertOrThrow("notes", null, v))
        if (db.update("notes", v, "id=?", arrayOf(n.id.toString())) == 0) db.insertOrThrow("notes", null, v.apply { put("id", n.id) })
        return n
    }

    @Synchronized
    fun deleteNote(id: Long) {
        readableDatabase.query("notes", arrayOf("uid"), "id=?", arrayOf(id.toString()), null, null, null).use { c ->
            if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotEmpty() }?.let { gone(it, "note") }
        }
        writableDatabase.delete("notes", "id=?", arrayOf(id.toString()))
    }

    // ---------------- relationships ----------------

    private fun readPerson(c: Cursor) = Person(id = c.getLong(c.getColumnIndexOrThrow("id")), uid = c.getString(c.getColumnIndexOrThrow("uid")),
        name = c.getString(c.getColumnIndexOrThrow("name")), phone = c.getString(c.getColumnIndexOrThrow("phone")),
        contactKey = c.getString(c.getColumnIndexOrThrow("contact_key")), levelId = c.getString(c.getColumnIndexOrThrow("level_id")),
        lastAt = c.getLong(c.getColumnIndexOrThrow("last_at")), baseAt = c.getLong(c.getColumnIndexOrThrow("base_at")),
        skipOcc = c.getLong(c.getColumnIndexOrThrow("skip_occ")), snoozeDay = c.getLong(c.getColumnIndexOrThrow("snooze_day")),
        birth = c.getString(c.getColumnIndexOrThrow("birth")), note = c.getString(c.getColumnIndexOrThrow("note")),
        ownEvery = c.getInt(c.getColumnIndexOrThrow("own_every")),
        occasions = c.getString(c.getColumnIndexOrThrow("occasions")).split(',').filter { it.isNotBlank() },
        ownOccasions = c.getInt(c.getColumnIndexOrThrow("own_occ")) == 1,
        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")), updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at")))

    fun people(): List<Person> = readableDatabase.query("rel_people", null, null, null, null, null, "name COLLATE NOCASE ASC").use { c ->
        buildList { while (c.moveToNext()) add(readPerson(c)) }
    }

    fun personByUid(uid: String): Person? = readableDatabase.query("rel_people", null, "uid=?", arrayOf(uid), null, null, null).use { c ->
        if (c.moveToFirst()) readPerson(c) else null
    }

    /** Saves [p0]; [touch] marks it changed now so cloud sync sends it (a copy from the cloud keeps its own time). */
    @Synchronized
    fun savePerson(p0: Person, touch: Boolean = true): Person {
        val p = p0.copy(uid = p0.uid.ifEmpty { newUid() }, updatedAt = if (touch) System.currentTimeMillis() else p0.updatedAt)
        val v = ContentValues().apply {
            put("uid", p.uid); put("name", p.name); put("phone", p.phone); put("contact_key", p.contactKey); put("level_id", p.levelId)
            put("last_at", p.lastAt); put("base_at", p.baseAt); put("skip_occ", p.skipOcc); put("snooze_day", p.snoozeDay)
            put("birth", p.birth); put("note", p.note); put("created_at", p.createdAt); put("updated_at", p.updatedAt)
            put("own_every", p.ownEvery); put("occasions", p.occasions.joinToString(",")); put("own_occ", if (p.ownOccasions) 1 else 0)
        }
        val db = writableDatabase
        if (p.id == 0L) return p.copy(id = db.insertOrThrow("rel_people", null, v))
        if (db.update("rel_people", v, "id=?", arrayOf(p.id.toString())) == 0) db.insertOrThrow("rel_people", null, v.apply { put("id", p.id) })
        return p
    }

    @Synchronized
    fun deletePerson(id: Long) {
        readableDatabase.query("rel_people", arrayOf("uid"), "id=?", arrayOf(id.toString()), null, null, null).use { c ->
            if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotEmpty() }?.let { gone(it, "person") }
        }
        writableDatabase.delete("rel_log", "person_id=?", arrayOf(id.toString()))
        writableDatabase.delete("rel_people", "id=?", arrayOf(id.toString()))
    }

    @Synchronized
    fun addLog(l: ContactLog): ContactLog = l.copy(id = writableDatabase.insertOrThrow("rel_log", null, ContentValues().apply {
        put("person_id", l.personId); put("person_uid", l.personUid); put("at", l.at); put("due_day", l.dueDay)
        put("kind", l.kind); put("outcome", l.outcome); put("level_id", l.levelId)
    }))

    fun logs(personId: Long? = null, since: Long = 0): List<ContactLog> = readableDatabase.query("rel_log", null,
        if (personId == null) "at >= ?" else "person_id = ? AND at >= ?",
        if (personId == null) arrayOf(since.toString()) else arrayOf(personId.toString(), since.toString()),
        null, null, "at DESC").use { c ->
        buildList {
            while (c.moveToNext()) add(ContactLog(c.getLong(c.getColumnIndexOrThrow("id")), c.getLong(c.getColumnIndexOrThrow("person_id")),
                c.getString(c.getColumnIndexOrThrow("person_uid")), c.getLong(c.getColumnIndexOrThrow("at")), c.getLong(c.getColumnIndexOrThrow("due_day")),
                c.getString(c.getColumnIndexOrThrow("kind")), c.getString(c.getColumnIndexOrThrow("outcome")), c.getString(c.getColumnIndexOrThrow("level_id"))))
        }
    }

    /** Takes back the newest log of a person (Undo) and returns it. */
    @Synchronized
    fun removeLastLog(personId: Long): ContactLog? {
        val last = logs(personId).firstOrNull() ?: return null
        writableDatabase.delete("rel_log", "id=?", arrayOf(last.id.toString()))
        return last
    }

    /** Replaces all logs of a person with [list] (a copy from the cloud). */
    @Synchronized
    fun replaceLogs(personId: Long, personUid: String, list: List<ContactLog>) {
        writableDatabase.delete("rel_log", "person_id=?", arrayOf(personId.toString()))
        list.forEach { addLog(it.copy(id = 0, personId = personId, personUid = personUid)) }
    }

    // ---------------- medicine ----------------

    private fun timesText(list: List<MedTime>) = list.joinToString(",") { "${it.minute}:${it.dose}" }
    private fun timesOf(text: String): List<MedTime> = text.split(',').mapNotNull { part ->
        val bits = part.split(':')
        val m = bits.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null
        MedTime(m.coerceIn(0, 1439), bits.getOrNull(1)?.toDoubleOrNull() ?: 1.0)
    }

    private fun readMed(c: Cursor) = Med(id = c.getLong(c.getColumnIndexOrThrow("id")), uid = c.getString(c.getColumnIndexOrThrow("uid")),
        name = c.getString(c.getColumnIndexOrThrow("name")), form = c.getString(c.getColumnIndexOrThrow("form")),
        strength = c.getString(c.getColumnIndexOrThrow("strength")), unit = c.getString(c.getColumnIndexOrThrow("unit")),
        times = timesOf(c.getString(c.getColumnIndexOrThrow("times"))).ifEmpty { listOf(MedTime(8 * 60, 1.0)) },
        schedule = c.getString(c.getColumnIndexOrThrow("schedule")), everyN = c.getInt(c.getColumnIndexOrThrow("every_n")),
        weekdays = c.getInt(c.getColumnIndexOrThrow("weekdays")), startDay = c.getLong(c.getColumnIndexOrThrow("start_day")),
        endDay = c.getLong(c.getColumnIndexOrThrow("end_day")), stock = c.getDouble(c.getColumnIndexOrThrow("stock")),
        lowDays = c.getInt(c.getColumnIndexOrThrow("low_days")), packSize = c.getDouble(c.getColumnIndexOrThrow("pack_size")),
        food = c.getString(c.getColumnIndexOrThrow("food")), note = c.getString(c.getColumnIndexOrThrow("note")),
        active = c.getInt(c.getColumnIndexOrThrow("active")) == 1, nagMin = c.getInt(c.getColumnIndexOrThrow("nag_min")),
        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")), updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at")))

    fun meds(): List<Med> = readableDatabase.query("meds", null, null, null, null, null, "active DESC, name COLLATE NOCASE ASC").use { c ->
        buildList { while (c.moveToNext()) add(readMed(c)) }
    }

    fun medById(id: Long): Med? = readableDatabase.query("meds", null, "id=?", arrayOf(id.toString()), null, null, null).use { c ->
        if (c.moveToFirst()) readMed(c) else null
    }

    fun medByUid(uid: String): Med? = readableDatabase.query("meds", null, "uid=?", arrayOf(uid), null, null, null).use { c ->
        if (c.moveToFirst()) readMed(c) else null
    }

    @Synchronized
    fun saveMed(m0: Med, touch: Boolean = true): Med {
        val m = m0.copy(uid = m0.uid.ifEmpty { newUid() }, updatedAt = if (touch) System.currentTimeMillis() else m0.updatedAt)
        val v = ContentValues().apply {
            put("uid", m.uid); put("name", m.name); put("form", m.form); put("strength", m.strength); put("unit", m.unit)
            put("times", timesText(m.times)); put("schedule", m.schedule); put("every_n", m.everyN); put("weekdays", m.weekdays)
            put("start_day", m.startDay); put("end_day", m.endDay); put("stock", m.stock); put("low_days", m.lowDays)
            put("pack_size", m.packSize); put("food", m.food); put("note", m.note); put("active", if (m.active) 1 else 0)
            put("nag_min", m.nagMin); put("created_at", m.createdAt); put("updated_at", m.updatedAt)
        }
        val db = writableDatabase
        if (m.id == 0L) return m.copy(id = db.insertOrThrow("meds", null, v))
        if (db.update("meds", v, "id=?", arrayOf(m.id.toString())) == 0) db.insertOrThrow("meds", null, v.apply { put("id", m.id) })
        return m
    }

    @Synchronized
    fun deleteMed(id: Long) {
        readableDatabase.query("meds", arrayOf("uid"), "id=?", arrayOf(id.toString()), null, null, null).use { c ->
            if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotEmpty() }?.let { gone(it, "med") }
        }
        writableDatabase.delete("med_log", "med_id=?", arrayOf(id.toString()))
        writableDatabase.delete("meds", "id=?", arrayOf(id.toString()))
    }

    @Synchronized
    fun addMedLog(l: MedLog): MedLog = l.copy(id = writableDatabase.insertOrThrow("med_log", null, ContentValues().apply {
        put("med_id", l.medId); put("med_uid", l.medUid); put("scheduled_at", l.scheduledAt); put("at", l.at); put("dose", l.dose); put("status", l.status)
    }))

    fun medLogs(medId: Long? = null, since: Long = 0): List<MedLog> = readableDatabase.query("med_log", null,
        if (medId == null) "at >= ?" else "med_id = ? AND at >= ?",
        if (medId == null) arrayOf(since.toString()) else arrayOf(medId.toString(), since.toString()), null, null, "at DESC").use { c ->
        buildList {
            while (c.moveToNext()) add(MedLog(c.getLong(c.getColumnIndexOrThrow("id")), c.getLong(c.getColumnIndexOrThrow("med_id")),
                c.getString(c.getColumnIndexOrThrow("med_uid")), c.getLong(c.getColumnIndexOrThrow("scheduled_at")), c.getLong(c.getColumnIndexOrThrow("at")),
                c.getDouble(c.getColumnIndexOrThrow("dose")), c.getString(c.getColumnIndexOrThrow("status"))))
        }
    }

    @Synchronized
    fun removeMedLog(id: Long) { writableDatabase.delete("med_log", "id=?", arrayOf(id.toString())) }

    @Synchronized
    fun replaceMedLogs(medId: Long, medUid: String, list: List<MedLog>) {
        writableDatabase.delete("med_log", "med_id=?", arrayOf(medId.toString()))
        list.forEach { addMedLog(it.copy(id = 0, medId = medId, medUid = medUid)) }
    }

    // ---------------- money ----------------

    /** Saves [t0]; [touch] marks it changed now (so cloud sync sends it), a copy from the cloud keeps its own time. */
    @Synchronized
    fun saveTxn(t0: Txn, touch: Boolean = true): Txn {
        val t = t0.copy(uid = t0.uid.ifEmpty { newUid() }, updatedAt = if (touch) System.currentTimeMillis() else t0.updatedAt)
        val v = ContentValues().apply {
            put("uid", t.uid); put("amount", t.amount); put("income", if (t.income) 1 else 0); put("category", t.category)
            put("note", t.note); put("happened_at", t.at); put("created_at", t.createdAt); put("updated_at", t.updatedAt)
        }
        val db = writableDatabase
        if (t.id == 0L) return t.copy(id = db.insertOrThrow("transactions", null, v))
        if (db.update("transactions", v, "id=?", arrayOf(t.id.toString())) == 0) db.insertOrThrow("transactions", null, v.apply { put("id", t.id) })
        return t
    }

    @Synchronized
    fun deleteTxn(id: Long) {
        readableDatabase.query("transactions", arrayOf("uid"), "id=?", arrayOf(id.toString()), null, null, null).use { c ->
            if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotEmpty() }?.let { gone(it, "txn") }
        }
        writableDatabase.delete("transactions", "id=?", arrayOf(id.toString()))
    }

    private fun readTxn(c: Cursor) = Txn(id = c.getLong(c.getColumnIndexOrThrow("id")), uid = c.getString(c.getColumnIndexOrThrow("uid")),
        amount = c.getLong(c.getColumnIndexOrThrow("amount")), income = c.getInt(c.getColumnIndexOrThrow("income")) == 1,
        category = c.getString(c.getColumnIndexOrThrow("category")), note = c.getString(c.getColumnIndexOrThrow("note")),
        at = c.getLong(c.getColumnIndexOrThrow("happened_at")), createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
        updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at")))

    /** Entries that happened in [from, to), newest first. */
    fun txns(from: Long = 0, to: Long = Long.MAX_VALUE): List<Txn> = readableDatabase.query("transactions", null,
        "happened_at >= ? AND happened_at < ?", arrayOf(from.toString(), to.toString()), null, null, "happened_at DESC, id DESC").use { c ->
        buildList { while (c.moveToNext()) add(readTxn(c)) }
    }

    fun txnByUid(uid: String): Txn? = readableDatabase.query("transactions", null, "uid=?", arrayOf(uid), null, null, null).use { c ->
        if (c.moveToFirst()) readTxn(c) else null
    }

    fun notes(): List<Note> = readableDatabase.query("notes", null, null, null, null, null, "pinned DESC, updated_at DESC").use { c ->
        buildList {
            while (c.moveToNext()) add(Note(c.getLong(c.getColumnIndexOrThrow("id")), c.getString(c.getColumnIndexOrThrow("title")),
                c.getString(c.getColumnIndexOrThrow("body")), c.getInt(c.getColumnIndexOrThrow("color")),
                c.getInt(c.getColumnIndexOrThrow("pinned")) == 1, c.getLong(c.getColumnIndexOrThrow("created_at")),
                c.getLong(c.getColumnIndexOrThrow("updated_at")), c.optString("uid")))
        }
    }

    @Synchronized
    fun record(r: Reminder, occurrenceAt: Long, done: Boolean, now: Long) {
        writableDatabase.insertOrThrow("history", null, ContentValues().apply {
            put("reminder_id", r.id); put("title", r.title); put("category", r.category)
            put("repeating", if (r.unit != RepeatUnit.NONE) 1 else 0); put("occurrence_at", occurrenceAt)
            // done from the day after it was due = "LATE" (still a done outcome everywhere except the third colour in the stats)
            val zone = r.zoneId
            val late = done && java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
                .isAfter(java.time.Instant.ofEpochMilli(occurrenceAt).atZone(zone).toLocalDate())
            put("outcome", if (late) "LATE" else if (done) "DONE" else "MISSED"); put("recorded_at", now)
        })
    }

    /** Removes the newest outcome of a reminder (used by "Undo"). */
    @Synchronized
    fun unrecordLast(reminderId: Long) {
        writableDatabase.execSQL("DELETE FROM history WHERE id = (SELECT MAX(id) FROM history WHERE reminder_id = ?)", arrayOf<Any>(reminderId))
    }

    /** Takes out a reminder's "not done" outcomes (it was deleted, so they no longer count) and gives them back for "Undo". */
    @Synchronized
    fun takeMissed(reminderId: Long): List<ContentValues> {
        val rows = readableDatabase.query("history", null, "reminder_id = ? AND outcome = 'MISSED'", arrayOf(reminderId.toString()),
            null, null, null).use { c -> buildList { while (c.moveToNext()) add(ContentValues().also { android.database.DatabaseUtils.cursorRowToContentValues(c, it); it.remove("id") }) } }
        writableDatabase.delete("history", "reminder_id = ? AND outcome = 'MISSED'", arrayOf(reminderId.toString()))
        return rows
    }

    @Synchronized
    fun putBack(rows: List<ContentValues>) = rows.forEach { writableDatabase.insert("history", null, it) }

    fun history(since: Long = 0): List<HistoryEntry> = readableDatabase.query("history", null, "recorded_at >= ?",
        arrayOf(since.toString()), null, null, "recorded_at ASC").use { c ->
        buildList {
            while (c.moveToNext()) add(HistoryEntry(c.getLong(c.getColumnIndexOrThrow("reminder_id")), c.getString(c.getColumnIndexOrThrow("title")),
                c.getString(c.getColumnIndexOrThrow("category")), c.getInt(c.getColumnIndexOrThrow("repeating")) == 1,
                c.getLong(c.getColumnIndexOrThrow("occurrence_at")),
                c.getString(c.getColumnIndexOrThrow("outcome")).let { it == "DONE" || it == "LATE" },
                c.getLong(c.getColumnIndexOrThrow("recorded_at")), c.getString(c.getColumnIndexOrThrow("outcome")) == "LATE"))
        }
    }
}

fun newUid(): String = java.util.UUID.randomUUID().toString().replace("-", "")

/**
 * Single entry point for every change, used by the UI, notification actions, the alarm receiver and widgets,
 * so storage, alarms, notifications and widgets always stay in sync.
 */
object Repo {
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes
    @Volatile private var instance: ReminderStore? = null

    fun store(context: Context): ReminderStore = instance ?: synchronized(this) {
        instance ?: ReminderStore(context.applicationContext).also { instance = it; Categories.ensure(context) }
    }

    fun all(context: Context): List<Reminder> = store(context).all()

    /** After the Hijri correction changes: moves the next alert of every Hijri rule to its new day. */
    fun realignHijri(context: Context) {
        val now = System.currentTimeMillis()
        all(context).filter { it.calendar == CalendarSystem.HIJRI && it.repeating && !it.done && it.pendingAt == 0L }.forEach { r ->
            val next = Recurrence.nextAfter(r, now - 1) ?: return@forEach
            if (next != r.nextAt) save(context, r.copy(nextAt = next))
        }
    }

    fun get(context: Context, id: Long): Reminder? = store(context).get(id)

    /** Saves and reschedules; used for both user edits and alarm-state updates. */
    fun save(context: Context, r: Reminder): Reminder {
        val saved = store(context).save(r)
        if (saved.inGroup) { Scheduler.schedule(context, saved); changedQuietly(context); return saved }
        // brought back with "Undo": its "not done" outcomes come back too
        deletedMisses.remove(saved.id)?.let { runCatching { store(context).putBack(it) } }
        Scheduler.schedule(context, saved)
        if (r.id == 0L) runCatching { Game.onCreated(context, saved.id) }
        changed(context)
        return saved
    }

    /** "Not done" outcomes of reminders deleted a moment ago, kept in case of "Undo". */
    private val deletedMisses = java.util.concurrent.ConcurrentHashMap<Long, List<ContentValues>>()

    /** Deleting a reminder also takes its "not done" outcomes out of the stats; what was done stays counted. */
    fun delete(context: Context, r: Reminder) {
        Scheduler.cancel(context, r.id)
        Notifier.cancel(context, r.id)
        runCatching { deletedMisses[r.id] = store(context).takeMissed(r.id) }
        store(context).delete(r.id)
        runCatching { Game.onDeleted(context, r) }
        changed(context)
    }

    fun complete(context: Context, id: Long): Reminder? {
        val r = get(context, id) ?: return null
        if (r.done) return r
        // a group's reminder: the group hears about it; nothing goes into your own stats or points
        if (r.inGroup) return Groups.markDone(context, r)
        Notifier.cancel(context, id)
        val now = System.currentTimeMillis()
        runCatching { store(context).record(r, ReminderLogic.occurrence(r).takeIf { it > 0 } ?: now, true, now) }
            .onFailure { android.util.Log.e("Yadar", "history write failed", it) }
        runCatching { YadimoPet.onDone(context) }
        return save(context, ReminderLogic.complete(r, now))
    }

    /** "Not done": the occurrence passed without being done. Recorded for statistics, unlike delete. */
    fun miss(context: Context, id: Long): Reminder? {
        val r = get(context, id) ?: return null
        if (r.done) return r
        if (r.inGroup) { Notifier.cancel(context, id); return save(context, ReminderLogic.miss(r, System.currentTimeMillis())) }
        Notifier.cancel(context, id)
        val now = System.currentTimeMillis()
        runCatching { store(context).record(r, ReminderLogic.occurrence(r).takeIf { it > 0 } ?: now, false, now) }
        return save(context, ReminderLogic.miss(r, now))
    }

    /** Records an earlier pending occurrence that a new one replaced without being done. */
    fun recordSuperseded(context: Context, r: Reminder, at: Long) {
        if (r.repeating && r.pendingAt > 0 && r.pendingAt != at)
            runCatching { store(context).record(r, r.pendingAt, false, System.currentTimeMillis()) }
    }

    /** Undo of "done" / "not done": restores the earlier state and forgets the recorded outcome. */
    /** Un-ticks a finished reminder; its history entry goes too so stats stay right. */
    fun reopen(context: Context, id: Long): Reminder? {
        val r = get(context, id) ?: return null
        if (!r.done) return r
        runCatching { store(context).unrecordLast(id) }
        return save(context, ReminderLogic.reopen(r, System.currentTimeMillis()))
    }

    fun undoOutcome(context: Context, previous: Reminder) {
        if (previous.inGroup) { Groups.undoDone(context, previous); return }
        runCatching { store(context).unrecordLast(previous.id) }
        save(context, previous)
    }

    fun notes(context: Context): List<Note> = runCatching { store(context).notes() }.getOrDefault(emptyList())
    fun note(context: Context, id: Long): Note? = notes(context).firstOrNull { it.id == id }
    fun saveNote(context: Context, n: Note): Note {
        // any change (even a pin) is a change for cloud sync
        val saved = store(context).saveNote(n.copy(updatedAt = maxOf(n.updatedAt, System.currentTimeMillis())))
        if (n.id == 0L) runCatching { Game.onNote(context) }
        changed(context); return saved
    }
    fun deleteNote(context: Context, id: Long) { store(context).deleteNote(id); changed(context) }

    fun history(context: Context, since: Long = 0): List<HistoryEntry> = runCatching { store(context).history(since) }.getOrDefault(emptyList())

    fun snooze(context: Context, id: Long, minutes: Int): Reminder? {
        val r = get(context, id) ?: return null
        if (r.done) return r
        Notifier.cancel(context, id)
        return save(context, ReminderLogic.snooze(r, System.currentTimeMillis(), minutes))
    }

    fun skip(context: Context, id: Long): Reminder? {
        val r = get(context, id) ?: return null
        Notifier.cancel(context, id)
        return save(context, ReminderLogic.skip(r))
    }

    /** Something changed that the cloud or a group already knows about: refresh the screens and widgets only. */
    fun changedQuietly(context: Context) {
        _changes.value = _changes.value + 1
        WidgetUpdater.update(context)
    }

    fun changed(context: Context) {
        CloudSync.soon(context)
        _changes.value = _changes.value + 1
        WidgetUpdater.update(context)
        Backup.scheduleAuto(context)
        // Yadimo's "coming up" note follows the next reminder.
        YadimoTalk.schedule(context)
    }
}

/** JSON backup. Schema 2 stores every field; schema 1 files from older versions are still accepted. */
object Backup {
    private val executor = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
    private var pending: java.util.concurrent.ScheduledFuture<*>? = null
    const val AUTO_NAME = "yadar-auto-backup.json"

    /** Full single-reminder JSON (including id and alarm state), used to pass drafts between screens. */
    fun toJson(r: Reminder): JSONObject = JSONObject().apply {
        put("id", r.id); put("title", r.title); put("note", r.note); put("category", r.category)
        put("important", r.important); put("alertStyle", r.alertStyle.name); put("firstAt", r.firstAt); put("nextAt", r.nextAt)
        put("unit", r.unit.name); put("every", r.every); put("weekdays", r.weekdays); put("monthDay", r.monthDay); put("offsetDays", r.offsetDays)
        put("untilAt", r.untilAt ?: JSONObject.NULL); put("leadMinutes", r.leadMinutes); put("nagMinutes", r.nagMinutes)
        put("zone", r.zone); put("calendar", r.calendar.name); put("done", r.done); put("completedAt", r.completedAt)
        put("completedCount", r.completedCount); put("pendingAt", r.pendingAt); put("alertedAt", r.alertedAt)
        put("snoozeAt", r.snoozeAt); put("createdAt", r.createdAt); put("missedCount", r.missedCount); put("missed", r.missed)
    }

    fun fromJson(v: JSONObject): Reminder = Reminder(id = v.optLong("id"), title = v.getString("title"), note = v.optString("note"),
        category = v.optString("category").takeIf { it.isNotBlank() } ?: CategoryGuess.GENERAL,
        important = v.optBoolean("important"),
        alertStyle = runCatching { AlertStyle.valueOf(v.optString("alertStyle")) }.getOrDefault(AlertStyle.NOTIFICATION),
        firstAt = v.getLong("firstAt"), nextAt = v.optLong("nextAt"),
        unit = runCatching { RepeatUnit.valueOf(v.optString("unit")) }.getOrDefault(RepeatUnit.NONE),
        every = v.optInt("every", 1), weekdays = v.optInt("weekdays"), monthDay = v.optInt("monthDay"), offsetDays = v.optInt("offsetDays").coerceIn(-Recurrence.MAX_OFFSET, Recurrence.MAX_OFFSET),
        untilAt = if (v.isNull("untilAt")) null else v.optLong("untilAt"), leadMinutes = v.optInt("leadMinutes"),
        nagMinutes = v.optInt("nagMinutes"), zone = v.optString("zone", ZoneId.systemDefault().id),
        calendar = runCatching { CalendarSystem.valueOf(v.optString("calendar")) }.getOrDefault(CalendarSystem.PERSIAN),
        done = v.optBoolean("done"), completedAt = v.optLong("completedAt"), completedCount = v.optInt("completedCount"),
        pendingAt = v.optLong("pendingAt"), alertedAt = v.optLong("alertedAt"), snoozeAt = v.optLong("snoozeAt"),
        createdAt = v.optLong("createdAt", System.currentTimeMillis()), missedCount = v.optInt("missedCount"), missed = v.optBoolean("missed"))

    /** Debounced automatic backup to Download/Yadar, which survives uninstalling the app. */
    fun scheduleAuto(context: Context) {
        val app = context.applicationContext
        synchronized(this) {
            pending?.cancel(false)
            pending = executor.schedule({ runCatching { autoBackup(app) } }, 5, java.util.concurrent.TimeUnit.SECONDS)
        }
    }

    private fun autoBackup(context: Context) {
        if (android.os.Build.VERSION.SDK_INT < 29) return
        val items = Repo.all(context)
        val notes = Repo.notes(context)
        val money = Finance.everything(context)
        if (items.isEmpty() && notes.isEmpty() && money.isEmpty() && Relations.people(context).isEmpty() && Meds.meds(context).isEmpty()) return // never replace a good backup with an empty one
        val resolver = context.contentResolver
        val collection = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val dir = android.os.Environment.DIRECTORY_DOWNLOADS + "/Yadar/"
        // The online test build keeps its own file so the two installed apps never write over each other.
        val name = if (context.packageName.endsWith(".plus")) "yadar-plus-auto-backup.json" else AUTO_NAME
        val column = android.provider.MediaStore.MediaColumns.DISPLAY_NAME
        val pathColumn = android.provider.MediaStore.MediaColumns.RELATIVE_PATH
        // Only files created by this installation are visible here, so an older backup is never overwritten.
        val existing = resolver.query(collection, arrayOf(android.provider.MediaStore.MediaColumns._ID),
            "$column=? AND $pathColumn=?", arrayOf(name, dir), null)?.use { c ->
            if (c.moveToFirst()) android.content.ContentUris.withAppendedId(collection, c.getLong(0)) else null
        }
        val uri = existing ?: resolver.insert(collection, ContentValues().apply {
            put(column, name); put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/json"); put(pathColumn, dir)
        }) ?: return
        resolver.openOutputStream(uri, "wt")?.use { it.write(export(items, notes, money, Finance.exportCategories(context), Relations.exportJson(context), Meds.exportJson(context)).toByteArray()) }
    }

    fun export(items: List<Reminder>, notes: List<Note> = emptyList(), money: List<Txn> = emptyList(), moneyCategories: JSONArray = JSONArray(),
               relations: JSONObject? = null, meds: JSONArray? = null): String = JSONObject().put("app", "yadar").put("schema", 2)
        .put("exportedAt", System.currentTimeMillis())
        .put("transactions", JSONArray().apply { money.forEach { put(Finance.toJson(it)) } })
        .put("moneyCategories", moneyCategories)
        .apply { if (relations != null) put("relations", relations); if (meds != null) put("meds", meds) }
        .put("notes", JSONArray().apply {
            notes.forEach { n -> put(JSONObject().put("title", n.title).put("body", n.body).put("color", n.color)
                .put("pinned", n.pinned).put("createdAt", n.createdAt).put("updatedAt", n.updatedAt)) }
        })
        .put("categories", Categories.exportJson())
        .put("reminders", JSONArray().apply {
            items.forEach { r -> put(JSONObject().apply {
                put("title", r.title); put("note", r.note); put("category", r.category)
                put("important", r.important); put("alertStyle", r.alertStyle.name)
                put("firstAt", r.firstAt); put("nextAt", r.nextAt); put("unit", r.unit.name)
                put("every", r.every); put("weekdays", r.weekdays); put("monthDay", r.monthDay); put("offsetDays", r.offsetDays)
                put("untilAt", r.untilAt ?: JSONObject.NULL); put("leadMinutes", r.leadMinutes)
                put("nagMinutes", r.nagMinutes); put("zone", r.zone); put("calendar", r.calendar.name)
                put("done", r.done); put("lastCompletedAt", r.completedAt); put("completedCount", r.completedCount)
                put("createdAt", r.createdAt); put("missedCount", r.missedCount); put("missed", r.missed)
            }) }
        }).toString(2)

    /** Imports reminders that are not already present (same title and first date); returns the number added. */
    fun restore(context: Context, data: String, fa: Boolean): Int {
        val root = JSONObject(data)
        val schema = root.optInt("schema", 0)
        require(schema == 1 || schema == 2) { if (fa) "نسخهٔ فایل پشتیبان پشتیبانی نمی‌شود" else "Unsupported backup version" }
        val array = root.getJSONArray("reminders")
        require(array.length() <= 20_000) { if (fa) "فایل بیش از حد بزرگ است" else "Backup is too large" }
        root.optJSONArray("categories")?.let { Categories.importJson(context, it) }
        root.optJSONArray("moneyCategories")?.let { Finance.importCategories(context, it) }
        root.optJSONObject("relations")?.let { runCatching { Relations.importJson(context, it) } }
        root.optJSONArray("meds")?.let { runCatching { Meds.importJson(context, it) } }
        root.optJSONArray("transactions")?.let { arr ->
            val s = Repo.store(context)
            val have = s.txns().map { Triple(it.at, it.amount, it.note) }.toMutableSet()
            for (i in 0 until minOf(arr.length(), 50_000)) {
                val tx = arr.optJSONObject(i)?.let { Finance.fromJson(it) } ?: continue
                if (have.add(Triple(tx.at, tx.amount, tx.note))) s.saveTxn(tx)
            }
            Finance.bump()
        }
        root.optJSONArray("notes")?.let { arr ->
            val have = Repo.notes(context).map { it.title to it.createdAt }.toSet()
            for (i in 0 until minOf(arr.length(), 5000)) {
                val o = arr.optJSONObject(i) ?: continue
                val n = Note(title = o.optString("title").take(200), body = o.optString("body").take(20_000), color = o.optInt("color"),
                    pinned = o.optBoolean("pinned"), createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                    updatedAt = o.optLong("updatedAt", System.currentTimeMillis()))
                if ((n.title.isNotBlank() || n.body.isNotBlank()) && (n.title to n.createdAt) !in have) Repo.store(context).saveNote(n)
            }
        }
        val store = Repo.store(context)
        val existing = store.all().map { it.title to it.firstAt }.toMutableSet()
        val now = System.currentTimeMillis()
        var added = 0
        for (i in 0 until array.length()) {
            val v = array.getJSONObject(i)
            val title = v.getString("title").trim().take(200)
            val first = v.getLong("firstAt")
            if (title.isBlank() || !existing.add(title to first)) continue
            val zone = v.optString("zone", ZoneId.systemDefault().id).takeIf { runCatching { ZoneId.of(it) }.isSuccess }
                ?: ZoneId.systemDefault().id
            var r = Reminder(title = title, note = v.optString("note").take(4000),
                category = v.optString("category").takeIf { it.isNotBlank() } ?: CategoryGuess.GENERAL,
                important = v.optBoolean("important"),
                alertStyle = runCatching { AlertStyle.valueOf(v.optString("alertStyle", "NOTIFICATION")) }.getOrDefault(AlertStyle.NOTIFICATION),
                firstAt = first, nextAt = v.optLong("nextAt", first),
                unit = runCatching { RepeatUnit.valueOf(v.optString("unit", "NONE")) }.getOrDefault(RepeatUnit.NONE),
                every = v.optInt("every", 1).coerceIn(1, 10_000), weekdays = v.optInt("weekdays"),
                monthDay = v.optInt("monthDay").coerceIn(-1, 31),
                offsetDays = v.optInt("offsetDays").coerceIn(-Recurrence.MAX_OFFSET, Recurrence.MAX_OFFSET),
                untilAt = if (v.isNull("untilAt")) null else v.optLong("untilAt"),
                leadMinutes = v.optInt("leadMinutes").coerceIn(0, 525_600), nagMinutes = v.optInt("nagMinutes").coerceIn(0, 1440),
                zone = zone, calendar = runCatching { CalendarSystem.valueOf(v.optString("calendar", "PERSIAN")) }.getOrDefault(CalendarSystem.PERSIAN),
                done = v.optBoolean("done"), completedAt = v.optLong("lastCompletedAt"),
                completedCount = v.optInt("completedCount"), createdAt = v.optLong("createdAt", now),
                missedCount = v.optInt("missedCount"), missed = v.optBoolean("missed"))
            // A restored repeating series continues from its next future occurrence instead of replaying the past.
            if (!r.done && r.repeating && r.nextAt in 1 until now) r = r.copy(nextAt = Recurrence.nextAfter(r, now) ?: 0L,
                done = Recurrence.nextAfter(r, now) == null)
            store.save(r)
            added++
        }
        Scheduler.rescheduleAll(context)
        Repo.changed(context)
        return added
    }
}
