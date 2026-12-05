package com.yadavard.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

/**
 * Money: income and expense, turned on in Settings. Entries are made by voice through the assistant (which shows a
 * card with a short countdown to correct it), typed in the quick box or entered by hand, and kept in the phone's
 * database next to the reminders (and in the cloud copy and backups, like them). Nothing here goes to a group.
 */
object Finance {
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("finance", Context.MODE_PRIVATE)

    /** Lets screens that show money (and the home button) refresh. */
    var tick by mutableIntStateOf(0)
        private set
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes
    fun bump() { _changes.value = _changes.value + 1; tick++ }

    fun enabled(context: Context): Boolean = prefs(context).getBoolean("on", false)
    fun setEnabled(context: Context, on: Boolean) { prefs(context).edit().putBoolean("on", on).apply(); tick++ }

    // ---------------- categories ----------------

    private var custom: MutableList<FCat>? = null

    private fun customList(context: Context): MutableList<FCat> = custom ?: synchronized(this) {
        custom ?: runCatching {
            val a = JSONArray(prefs(context).getString("custom", "[]"))
            MutableList(a.length()) { i ->
                val o = a.getJSONObject(i)
                val key = o.getString("k")
                val name = o.optString("n").ifBlank { key }
                FCat(key, name, name, o.optString("e", "📌"), FinanceCats.colorFor(key), o.optBoolean("i"))
            }
        }.getOrDefault(mutableListOf()).also { custom = it }
    }

    // The built-in categories can be renamed, given another emoji, or hidden (entries filed under them stay).
    private fun overrides(context: Context): JSONObject = runCatching { JSONObject(prefs(context).getString("overrides", "{}")!!) }.getOrDefault(JSONObject())
    private fun hiddenKeys(context: Context): Set<String> = prefs(context).getStringSet("hidden", emptySet()) ?: emptySet()

    /** The built-in categories as the user made them (renamed, other emoji), hidden ones included. */
    fun defaults(context: Context): List<FCat> {
        val o = overrides(context)
        return FinanceCats.defaults.map { c ->
            val e = o.optJSONObject(c.key) ?: return@map c
            val name = e.optString("n").trim()
            FCat(c.key, name.ifBlank { c.fa }, name.ifBlank { c.en }, e.optString("e").ifBlank { c.emoji }, c.color, c.income)
        }
    }

    fun isHidden(context: Context, key: String) = key in hiddenKeys(context)
    fun isEdited(context: Context, key: String) = overrides(context).has(key)

    /** "Other" (and the starting category of each kind) always stays, so a new entry always has somewhere to go. */
    fun canHide(key: String) = key != FinanceCats.OTHER && key != FinanceCats.default(true) && key != FinanceCats.default(false)

    fun setHidden(context: Context, key: String, hidden: Boolean) {
        if (hidden && !canHide(key)) return
        val set = hiddenKeys(context).toMutableSet().apply { if (hidden) add(key) else remove(key) }
        prefs(context).edit().putStringSet("hidden", set).apply()
        tick++
    }

    /** Renames a category or changes its emoji (built-in or the user's own); a blank name keeps the old one. */
    fun editCategory(context: Context, key: String, name: String, emoji: String) {
        if (FinanceCats.defaults.any { it.key == key }) {
            val o = overrides(context)
            o.put(key, JSONObject().put("n", name.trim().take(30)).put("e", emoji.trim().take(4)))
            prefs(context).edit().putString("overrides", o.toString()).apply()
        } else {
            val list = customList(context)
            val i = list.indexOfFirst { it.key == key }
            if (i < 0) return
            val nm = name.trim().take(30).ifBlank { list[i].fa }
            val c = list[i]
            list[i] = FCat(c.key, nm, nm, emoji.trim().ifBlank { c.emoji }, c.color, c.income)
            saveCustom(context)
        }
        tick++
    }

    /** A built-in category back to how it came. */
    fun resetCategory(context: Context, key: String) {
        val o = overrides(context); o.remove(key)
        prefs(context).edit().putString("overrides", o.toString()).apply()
        tick++
    }

    private fun saveCustom(context: Context) {
        prefs(context).edit().putString("custom", JSONArray().apply {
            customList(context).forEach { put(JSONObject().put("k", it.key).put("n", it.fa).put("e", it.emoji).put("i", it.income)) }
        }.toString()).apply()
    }

    /** The categories of one kind to choose from: the built-in ones (not hidden), then the ones the user made. */
    fun categories(context: Context, income: Boolean): List<FCat> {
        val hidden = hiddenKeys(context)
        return defaults(context).filter { it.income == income && it.key !in hidden } + customList(context).filter { it.income == income }
    }

    fun all(context: Context): List<FCat> = defaults(context) + customList(context)

    /** A category by key; an unknown key (e.g. made on another phone) shows as itself. */
    fun cat(context: Context, key: String): FCat =
        all(context).firstOrNull { it.key == key } ?: FCat(key, key, key, "📌", FinanceCats.colorFor(key))

    fun name(c: FCat) = t(c.fa, c.en)

    /** Makes a category of the user's own (or returns the one with that name). */
    fun addCategory(context: Context, name: String, emoji: String, income: Boolean): FCat {
        val key = name.trim().take(30)
        categories(context, income).firstOrNull { it.key.equals(key, true) || it.fa == key || it.en.equals(key, true) }?.let { return it }
        val c = FCat(key, key, key, emoji.ifBlank { "📌" }, FinanceCats.colorFor(key), income)
        customList(context).add(c)
        saveCustom(context)
        return c
    }

    /** The categories the user (or the assistant) made. */
    fun customCategories(context: Context): List<FCat> = customList(context).toList()

    /** Removes a category of the user's own; entries filed under it keep its name. */
    fun removeCategory(context: Context, key: String) {
        val list = customList(context)
        if (!list.removeAll { it.key == key }) return
        saveCustom(context)
        tick++
    }

    fun exportCategories(context: Context): JSONArray = JSONArray().apply {
        customList(context).forEach { put(JSONObject().put("k", it.key).put("n", it.fa).put("e", it.emoji).put("i", it.income)) }
    }

    fun importCategories(context: Context, a: JSONArray) {
        for (i in 0 until minOf(a.length(), 100)) {
            val o = a.optJSONObject(i) ?: continue
            val k = o.optString("k").trim()
            if (k.isNotBlank()) addCategory(context, k, o.optString("e"), o.optBoolean("i"))
        }
    }

    // ---------------- learning: a note you filed under a category goes there next time ----------------

    private fun noteKey(note: String): String = note.trim().lowercase().replace(Regex("\\s+"), " ").take(30)

    private fun learned(context: Context): JSONObject = runCatching { JSONObject(prefs(context).getString("learned", "{}")!!) }.getOrDefault(JSONObject())

    fun learn(context: Context, note: String, category: String) {
        val k = noteKey(note)
        if (k.length < 2) return
        val l = learned(context)
        l.put(k, category)
        // keep it small: the oldest ones go
        while (l.length() > 300) l.remove(l.keys().next())
        prefs(context).edit().putString("learned", l.toString()).apply()
    }

    /** The category key for a note: what was learned, else what the model proposed or made, else a guess. */
    fun resolveCategory(context: Context, note: String, proposed: String?, emoji: String?, income: Boolean): String {
        learned(context).optString(noteKey(note)).takeIf { it.isNotBlank() && all(context).any { c -> c.key == it && c.income == income } }?.let { return it }
        val p = proposed?.trim().orEmpty()
        if (p.isNotBlank() && p != "null") {
            all(context).firstOrNull { it.income == income && (it.key.equals(p, true) || it.fa == p || it.en.equals(p, true)) }?.let { return it.key }
            if (p.length in 2..30) return addCategory(context, p, emoji.orEmpty().take(8), income).key
        }
        return FinanceCats.guess(note, income)
    }

    // ---------------- entries ----------------

    private fun store(context: Context) = Repo.store(context)

    fun all(context: Context, from: Long, to: Long): List<Txn> = runCatching { store(context).txns(from, to) }.getOrDefault(emptyList())
    fun everything(context: Context): List<Txn> = runCatching { store(context).txns() }.getOrDefault(emptyList())

    fun save(context: Context, t: Txn): Txn {
        val saved = store(context).saveTxn(t)
        after(context)
        return saved
    }

    fun delete(context: Context, t: Txn) {
        store(context).deleteTxn(t.id)
        after(context)
    }

    private fun after(context: Context) {
        CloudSync.soon(context)
        Backup.scheduleAuto(context)
        bump()
    }

    fun sum(list: List<Txn>, income: Boolean) = list.filter { it.income == income }.sumOf { it.amount }

    // ---------------- passing an entry around (the assistant card → the editor, backups, the cloud) ----------------

    fun toJson(t: Txn): JSONObject = JSONObject().put("amount", t.amount).put("income", t.income).put("category", t.category)
        .put("note", t.note).put("at", t.at).put("createdAt", t.createdAt)

    fun fromJson(o: JSONObject): Txn? {
        val amount = o.optLong("amount")
        if (amount <= 0 || amount > Money.MAX) return null
        return Txn(amount = amount, income = o.optBoolean("income"), category = o.optString("category", FinanceCats.OTHER).ifBlank { FinanceCats.OTHER }.take(30),
            note = o.optString("note").take(200), at = o.optLong("at", System.currentTimeMillis()),
            createdAt = o.optLong("createdAt", System.currentTimeMillis()))
    }

    // ---------------- the assistant ----------------

    /**
     * What the assistant is told about money: how to report an entry (when money is on), or to point the user to
     * the setting (when it is off), so a spoken "۲۵۷ هزار اسنپ دادم" is never mistaken for a reminder.
     */
    fun promptActions(context: Context): String {
        if (!enabled(context)) return "- If the user reports spending or receiving money, do NOT create anything: say briefly that money tracking is off and can be turned on in Settings → Money."
        fun names(income: Boolean) = categories(context, income).joinToString(", ") { it.fa }
        val l = learned(context)
        val hints = l.keys().asSequence().toList().takeLast(30).joinToString("; ") { k -> "$k→" + cat(context, l.optString(k)).fa }
        return """- {"type":"expense","amount":<the number exactly as said>,"unit":"thousand|million|billion|toman|rial|none","income":false,"note":"<short Persian text: what it was for, plus the route or place if said>","category":"<one name from the lists below, or a NEW short Persian name>","emoji":"<one emoji, only for a NEW category>","date":"yyyy-MM-dd, or leave out for today"} when the user reports money they spent or received (e.g. «۲۵۷ هزار پول اسنپ دادم از میدان آزادی تا ونک»، «صد تومن نان خریدم»، «حقوق گرفتم ۲۰ میلیون»). income=true for money received. One action per amount: several amounts in one sentence are several actions. This is NOT a reminder unless they ask to be reminded.
  Money rules: "amount" is the number as said and "unit" is the unit word said (هزار or هزار تومان → thousand, میلیون → million, میلیارد → billion, تومن/تومان → toman, ریال → rial, no unit word → none); never multiply or convert it yourself. "note" is brief, e.g. "اسنپ از میدان آزادی تا ونک". Expense categories: ${names(false)}. Income categories: ${names(true)}.${if (hints.isNotBlank()) " Known: $hints." else ""}"""
    }

    /** One line about this month's money for the assistant, so it can answer "how much did I spend?". */
    fun contextLine(context: Context): String {
        if (!enabled(context)) return ""
        val zone = ZoneId.systemDefault()
        val cal = Prefs.calendar(context)
        val start = Dates.monthStart(LocalDate.now(zone), cal)
        val thisMonth = all(context, Dates.startOfDay(start, zone), Dates.startOfDay(Dates.shiftMonth(start, 1, cal), zone))
        val last = all(context, Dates.startOfDay(Dates.shiftMonth(start, -1, cal), zone), Dates.startOfDay(start, zone))
        val byCat = thisMonth.filter { !it.income }.groupBy { it.category }.mapValues { (_, v) -> v.sumOf { it.amount } }
            .entries.sortedByDescending { it.value }.take(6).joinToString(", ") { cat(context, it.key).fa + " " + Money.group(it.value) }
        return "MONEY (toman) this month: spent ${Money.group(sum(thisMonth, false))}, received ${Money.group(sum(thisMonth, true))}" +
            (if (byCat.isNotBlank()) "; by category: $byCat" else "") + "; last month: spent ${Money.group(sum(last, false))}, received ${Money.group(sum(last, true))}.\n"
    }

    /** An entry from what the model returned, or null when the amount makes no sense. */
    fun draftFrom(context: Context, a: JSONObject, text: String, zone: ZoneId): Txn? {
        val value = a.optString("amount").let { Money.asciiDigits(it).replace(Regex("[^0-9.]"), "") }.toDoubleOrNull() ?: return null
        val amount = Money.toman(value, a.optString("unit").takeIf { it != "null" })
        if (amount <= 0) return null
        val income = a.optBoolean("income", false) || a.optString("type").equals("income", true)
        val note = (a.optString("note").takeIf { it.isNotBlank() && it != "null" } ?: text).trim().take(200)
        val category = resolveCategory(context, note, a.optString("category").takeIf { a.has("category") && !a.isNull("category") }, a.optString("emoji"), income)
        val now = System.currentTimeMillis()
        // a day said by the model keeps the time of day of now
        val at = a.optString("date").takeIf { it.length >= 10 && it != "null" }?.let { d ->
            runCatching {
                val day = LocalDate.parse(d.take(10))
                val nowLocal = java.time.LocalTime.now(zone)
                Dates.at(day, nowLocal.hour, nowLocal.minute, zone).coerceAtMost(now)
            }.getOrNull()
        } ?: now
        return Txn(amount = amount, income = income, category = category, note = note, at = at)
    }

    /** The category and the note of an entry on one line, for the assistant's card. */
    fun describe(context: Context, t: Txn): String {
        val zone = ZoneId.systemDefault()
        val c = cat(context, t.category)
        val day = Dates.localDate(t.at, zone)
        return buildList {
            add(c.emoji + " " + name(c))
            if (t.note.isNotBlank()) add(t.note.take(80))
            if (day != LocalDate.now(zone)) add(Dates.friendlyDay(day, LocalDate.now(zone), AppDisplay.calendar, AppDisplay.language))
        }.joinToString(" • ")
    }

    /** A CSV file (opens in Excel; the BOM keeps Persian letters right). */
    fun csv(context: Context, list: List<Txn>): String {
        val zone = ZoneId.systemDefault()
        fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        return "﻿" + "date,type,amount_toman,category,note\n" + list.sortedBy { it.at }.joinToString("\n") { t ->
            listOf(Dates.localDate(t.at, zone).toString(), if (t.income) "income" else "expense", t.amount.toString(), q(cat(context, t.category).fa), q(t.note)).joinToString(",")
        } + "\n"
    }
}
