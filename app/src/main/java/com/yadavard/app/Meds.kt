package com.yadavard.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Medicine and health (a feature you switch on in Settings → Features): each medicine has its times of day, how much each
 * time, how often, a course, a food rule and a stock. A notification comes at each time with "Taken", "In 10 minutes" and
 * "Skip"; every "Taken" takes that dose from the stock, and when the stock is about to run out you are told in time.
 * Everything stays on the phone (encrypted if cloud sync is on) and never goes to groups.
 */
object Meds {
    var tick by mutableIntStateOf(0)
        private set

    // Silent channels: like the reminders, the app plays the sound itself (the reminders' sound, or the medicine's own).
    private const val CHANNEL = "yadar_meds_v2"
    private const val CHANNEL_RING = "yadar_meds_ring_v2"
    /** One notification for every dose that waits now, so medicines of the same time come together. */
    const val ALERT_ID = 72_000_001
    private const val ACTION_ALARM = "com.yadavard.app.meds.ALARM"
    const val ACTION_TAKE = "com.yadavard.app.meds.TAKE"
    const val ACTION_SNOOZE = "com.yadavard.app.meds.SNOOZE"
    const val ACTION_SKIP = "com.yadavard.app.meds.SKIP"
    const val ACTION_REFILL = "com.yadavard.app.meds.REFILL"
    const val EXTRA_MED = "med"
    const val EXTRA_AT = "at"
    const val EXTRA_MEDS = "meds"
    const val EXTRA_ATS = "ats"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("meds", Context.MODE_PRIVATE)
    private fun store(context: Context) = Repo.store(context)
    private fun zone() = ZoneId.systemDefault()
    private fun fa(context: Context) = Prefs.language(context) == AppLanguage.FA

    fun enabled(context: Context): Boolean = prefs(context).getBoolean("on", false)
    fun setEnabled(context: Context, on: Boolean) { prefs(context).edit().putBoolean("on", on).apply(); tick++; schedule(context) }

    fun refresh() { tick++ }

    // ---------------- settings ----------------

    /** A dose taken within this many minutes of its time counts as on time. */
    fun onTimeMin(context: Context) = prefs(context).getInt("on_time", MedLogic.ON_TIME_MIN)
    fun setOnTimeMin(context: Context, m: Int) { prefs(context).edit().putInt("on_time", m).apply() }
    /** A dose nobody recorded this many minutes after its time counts as missed. */
    fun missAfterMin(context: Context) = prefs(context).getInt("miss_after", MedLogic.MISS_AFTER_MIN)
    fun setMissAfterMin(context: Context, m: Int) { prefs(context).edit().putInt("miss_after", m).apply() }
    fun snoozeMin(context: Context) = prefs(context).getInt("snooze", 10)
    fun setSnoozeMin(context: Context, m: Int) { prefs(context).edit().putInt("snooze", m).apply() }
    /** "RING": rings like an alarm with a full-screen medicine page; "NOTIFY": a notification with a sound. */
    fun alertMode(context: Context) = prefs(context).getString("alert", "RING") ?: "RING"
    fun setAlertMode(context: Context, mode: String) { prefs(context).edit().putString("alert", mode).apply() }
    /** The medicine's own sound (a ringtone uri), or null for the same sound as the reminders. */
    fun sound(context: Context): String? = prefs(context).getString("sound", null)
    fun setSound(context: Context, uri: String?) { prefs(context).edit().putString("sound", uri).apply() }
    fun soundUri(context: Context): Uri? = sound(context)?.let { runCatching { Uri.parse(it) }.getOrNull() }
    fun soundName(context: Context): String {
        val custom = sound(context) ?: return if (fa(context)) "مثل یادآوری‌ها" else "Same as reminders"
        return runCatching { android.media.RingtoneManager.getRingtone(context, Uri.parse(custom))?.getTitle(context) }.getOrNull() ?: custom
    }
    /** The default "warn me this many days before it runs out" for a new medicine. */
    fun defaultLowDays(context: Context) = prefs(context).getInt("low_days", 5)
    fun setDefaultLowDays(context: Context, d: Int) { prefs(context).edit().putInt("low_days", d).apply() }

    // ---------------- the data ----------------

    fun meds(context: Context): List<Med> = runCatching { store(context).meds() }.getOrDefault(emptyList())
    fun logs(context: Context, medId: Long? = null, since: Long = 0): List<MedLog> = runCatching { store(context).medLogs(medId, since) }.getOrDefault(emptyList())

    private fun changed(context: Context) {
        tick++
        CloudSync.soon(context)
        Backup.scheduleAuto(context)
        schedule(context)
    }

    fun save(context: Context, m: Med): Med = store(context).saveMed(m).also { changed(context) }
    fun delete(context: Context, m: Med) { store(context).deleteMed(m.id); changed(context); refreshAlert(context) }

    // ---------------- taking, skipping, undoing ----------------

    /** Records that [dose] of [med] planned for [scheduledAt] was taken now. Returns the log (for "Undo"). */
    fun take(context: Context, med: Med, scheduledAt: Long, dose: Double, now: Long = System.currentTimeMillis()): MedLog {
        val status = MedLogic.takenStatus(scheduledAt, now, onTimeMin(context))
        val log = store(context).addMedLog(MedLog(medId = med.id, medUid = med.uid, scheduledAt = scheduledAt, at = now, dose = dose, status = status))
        store(context).saveMed((store(context).medById(med.id) ?: med).let { it.copy(stock = (it.stock - dose).coerceAtLeast(0.0)) })
        clearSnooze(context, med.id, scheduledAt)
        changed(context)
        refreshAlert(context)
        checkLow(context)
        return log
    }

    /** A dose taken outside the plan (a medicine taken as needed, or an extra one). */
    fun takeExtra(context: Context, med: Med, dose: Double, now: Long = System.currentTimeMillis()): MedLog =
        take(context, med, 0, dose, now)

    fun skip(context: Context, med: Med, scheduledAt: Long, dose: Double, now: Long = System.currentTimeMillis()): MedLog {
        val log = store(context).addMedLog(MedLog(medId = med.id, medUid = med.uid, scheduledAt = scheduledAt, at = now, dose = dose, status = "SKIPPED"))
        clearSnooze(context, med.id, scheduledAt)
        changed(context)
        refreshAlert(context)
        return log
    }

    /** Takes a recorded dose back; a taken one puts its amount back into the stock. */
    fun undo(context: Context, log: MedLog) {
        store(context).removeMedLog(log.id)
        if (log.status == "TAKEN" || log.status == "LATE") store(context).medById(log.medId)?.let { m -> store(context).saveMed(m.copy(stock = m.stock + log.dose)) }
        changed(context)
    }

    fun refill(context: Context, med: Med, amount: Double) {
        store(context).medById(med.id)?.let { store(context).saveMed(it.copy(stock = it.stock + amount)) }
        setLowAlerted(context, med.id, 0)
        changed(context)
    }

    // ---------------- missed doses ----------------

    /** Records as missed the planned doses that nobody recorded and whose time passed long ago. Returns how many. */
    fun sweep(context: Context, now: Long = System.currentTimeMillis()): Int {
        val missAfter = missAfterMin(context)
        val meds = meds(context).filter { it.active }
        if (meds.isEmpty()) return 0
        val logs = logs(context, null, now - 5 * 86_400_000L)
        val missed = MedLogic.unrecordedMissed(meds, logs, now, zone(), 3, missAfter)
        missed.forEach { d ->
            store(context).addMedLog(MedLog(medId = d.med.id, medUid = d.med.uid, scheduledAt = d.at, at = d.at + missAfter * 60_000L, dose = d.dose, status = "MISSED"))
        }
        if (missed.isNotEmpty()) tick++
        return missed.size
    }

    // ---------------- today ----------------

    fun slotsToday(context: Context, now: Long = System.currentTimeMillis()): List<MedLogic.Slot> {
        val today = Instant.ofEpochMilli(now).atZone(zone()).toLocalDate()
        val meds = meds(context).filter { it.active }
        val logs = logs(context, null, now - 2 * 86_400_000L)
        return MedLogic.slots(meds, logs, today, now, zone(), missAfterMin(context))
    }

    /** How many things need you now: doses due and not recorded, and medicines running low (for the badge on Home). */
    fun attention(context: Context): Int {
        val due = slotsToday(context).count { it.state == MedLogic.State.DUE }
        return due + meds(context).count { MedLogic.isLow(it) }
    }

    // ---------------- snoozing ----------------

    private fun snoozes(context: Context): JSONObject = runCatching { JSONObject(prefs(context).getString("snoozes", "{}")!!) }.getOrDefault(JSONObject())
    private fun key(medId: Long, at: Long) = "$medId:$at"

    fun snooze(context: Context, med: Med, scheduledAt: Long, minutes: Int = snoozeMin(context)) {
        val s = snoozes(context)
        s.put(key(med.id, scheduledAt), System.currentTimeMillis() + minutes * 60_000L)
        prefs(context).edit().putString("snoozes", s.toString()).apply()
        tick++
        refreshAlert(context)
        schedule(context)
    }

    private fun clearSnooze(context: Context, medId: Long, at: Long) {
        val s = snoozes(context)
        if (s.has(key(medId, at))) { s.remove(key(medId, at)); prefs(context).edit().putString("snoozes", s.toString()).apply() }
    }

    // ---------------- the alarms ----------------

    private fun pending(context: Context) = PendingIntent.getBroadcast(context, 71_402,
        Intent(context, MedReceiver::class.java).setAction(ACTION_ALARM), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Sets the next alarm: the next planned dose, a snoozed one coming back, or tomorrow morning for the stock check. */
    fun schedule(context: Context) {
        val app = context.applicationContext
        val alarms = app.getSystemService(AlarmManager::class.java)
        if (!enabled(app)) { alarms.cancel(pending(app)); return }
        val now = System.currentTimeMillis()
        val meds = meds(app).filter { it.active }
        val logs = logs(app, null, now - 2 * 86_400_000L)
        val candidates = mutableListOf<Long>()
        MedLogic.nextDose(meds, logs, now, zone())?.let { candidates += it.at }
        val s = snoozes(app)
        s.keys().forEach { k -> val t = s.optLong(k); if (t > now) candidates += t }
        val g = nags(app)
        g.keys().forEach { k -> val t = g.optLong(k); if (t > now) candidates += t }
        // a daily look at the stock even when nothing else is planned
        candidates += LocalDate.now(zone()).plusDays(1).atTime(9, 0).atZone(zone()).toInstant().toEpochMilli()
        val at = (candidates.minOrNull() ?: return).coerceAtLeast(now + 1_000)
        runCatching {
            if (Scheduler.canExact(app)) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(app))
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(app))
        }
    }

    private fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        listOf("yadar_meds_v1", "yadar_meds_ring_v1").forEach { runCatching { manager.deleteNotificationChannel(it) } }
        manager.createNotificationChannel(NotificationChannel(CHANNEL, if (fa(context)) "دارو" else "Medicine", NotificationManager.IMPORTANCE_HIGH).apply {
            description = if (fa(context)) "وقت خوردن دارو و کم‌موجودی" else "Time to take a medicine and low stock"
            setSound(null, null); enableVibration(false)
        })
        manager.createNotificationChannel(NotificationChannel(CHANNEL_RING, if (fa(context)) "زنگ دارو" else "Medicine alarm", NotificationManager.IMPORTANCE_HIGH).apply {
            description = if (fa(context)) "زنگ و صفحهٔ کامل وقت دارو" else "Ringing full-screen alert for medicine"
            setSound(null, null); enableVibration(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        })
    }

    private fun action(context: Context, action: String, med: Med, at: Long, code: Int): PendingIntent = PendingIntent.getBroadcast(context, code,
        Intent(context, MedActionReceiver::class.java).setAction(action).setData(Uri.parse("yadar://med/${med.id}/$at/$action"))
            .putExtra(EXTRA_MED, med.id).putExtra(EXTRA_AT, at), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** An action on every dose of the alert at once ("Took them all", "Later"). */
    private fun groupAction(context: Context, action: String, slots: List<MedLogic.Slot>, code: Int): PendingIntent = PendingIntent.getBroadcast(context, code,
        Intent(context, MedActionReceiver::class.java).setAction(action).setData(Uri.parse("yadar://meds/all/$action"))
            .putExtra(EXTRA_MEDS, slots.map { it.dose.med.id }.toLongArray()).putExtra(EXTRA_ATS, slots.map { it.dose.at }.toLongArray()),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun foodText(food: String, fa: Boolean) = when (food) {
        "BEFORE" -> if (fa) "قبل از غذا" else "before a meal"; "AFTER" -> if (fa) "بعد از غذا" else "after a meal"
        "WITH" -> if (fa) "همراه غذا" else "with a meal"; "EMPTY" -> if (fa) "با معده خالی" else "on an empty stomach"; else -> ""
    }

    fun foodLabel(food: String) = foodText(food, AppDisplay.language == AppLanguage.FA)

    /** "Metformin 500 — 1 tablet • after a meal". */
    fun doseLine(slot: MedLogic.Slot, fa: Boolean): String {
        val med = slot.dose.med
        val name = med.name + if (med.strength.isNotBlank()) " ${med.strength}" else ""
        val rest = listOf(MedLogic.doseText(slot.dose.dose, med.unitText, fa), foodText(med.food, fa)).filter { it.isNotBlank() }.joinToString(" • ")
        return "💊 $name — $rest"
    }

    /** The doses that wait now and were not put off by the user: what the medicine alert shows. */
    fun waiting(context: Context, now: Long = System.currentTimeMillis()): List<MedLogic.Slot> {
        val s = snoozes(context)
        return slotsToday(context, now).filter { it.state == MedLogic.State.DUE && it.dose.at <= now && s.optLong(key(it.dose.med.id, it.dose.at)) <= now }
            .sortedWith(compareBy({ it.dose.at }, { it.dose.med.name }))
    }

    private fun openPage(context: Context): PendingIntent = PendingIntent.getActivity(context, 71_406,
        Intent(context, MedAlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /**
     * One notification for all the doses that wait, so medicines of the same time come together. [loud]: this is a new
     * alert (it rings, or sounds, by [alertMode]); otherwise the notification is only brought up to date, quietly.
     */
    private fun postAlert(context: Context, slots: List<MedLogic.Slot>, loud: Boolean) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (slots.isEmpty()) { MedRingService.quiet { nm.cancel(ALERT_ID) }; return }
        val ring = loud && alertMode(context) == "RING"
        val n = buildAlert(context, slots, ring) ?: return
        if (ring) {
            if (!MedRingService.start(context)) { Notifier.post(context, ALERT_ID, n); AlertSound.playOnce(context, alarm = true, soundUri(context)) }
            return
        }
        // a quiet update also ends the ringing
        MedRingService.quiet {
            Notifier.post(context, ALERT_ID, n)
            if (loud) AlertSound.notifyOnce(context, soundUri(context))
        }
    }

    /** The alert notification for [slots]; [ring]: the ringing, full-screen kind. */
    fun buildAlert(context: Context, slots: List<MedLogic.Slot>, ring: Boolean): android.app.Notification? {
        if (slots.isEmpty()) return null
        ensureChannel(context)
        val fa = fa(context)
        val lines = slots.map { doseLine(it, fa) }
        val time = Dates.formatTime(slots.first().dose.at, zone(), if (fa) AppLanguage.FA else AppLanguage.EN)
        val title = if (slots.size == 1) (if (fa) "💊 وقت داروی ${slots[0].dose.med.name}" else "💊 Time for ${slots[0].dose.med.name}")
            else (if (fa) "💊 وقت داروهات (${Dates.digits(slots.size.toString(), AppLanguage.FA)} دارو)" else "💊 Time for your medicines (${slots.size})")
        val style = NotificationCompat.InboxStyle().setBigContentTitle(title).setSummaryText(time)
        lines.forEach { style.addLine(it) }
        val single = slots.singleOrNull()
        val b = NotificationCompat.Builder(context, if (ring) CHANNEL_RING else CHANNEL).setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle(title).setContentText(if (single != null) lines[0] else lines.joinToString("، ") { it.removePrefix("💊 ").substringBefore(" — ") })
            .setStyle(style).setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(if (ring) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
            .setColor(0xFF12A594.toInt()).setColorized(ring).setContentIntent(openPage(context)).setAutoCancel(false).setOnlyAlertOnce(true).setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC).setOngoing(ring)
        if (ring) b.setFullScreenIntent(openPage(context), true)
        if (single != null) b.addAction(0, if (fa) "خوردم ✓" else "Taken ✓", action(context, ACTION_TAKE, single.dose.med, single.dose.at, 71_410))
        else b.addAction(0, if (fa) "همه رو خوردم ✓" else "Took them all ✓", groupAction(context, ACTION_TAKE, slots, 71_410))
        b.addAction(0, if (fa) "${Dates.digits(snoozeMin(context).toString(), AppLanguage.FA)} دقیقه بعد" else "In ${snoozeMin(context)} min", groupAction(context, ACTION_SNOOZE, slots, 71_411))
        if (single != null) b.addAction(0, if (fa) "رد کردن" else "Skip", action(context, ACTION_SKIP, single.dose.med, single.dose.at, 71_412))
        else b.addAction(0, if (fa) "تک‌تک…" else "One by one…", openPage(context))
        return b.build()
    }

    /** Shows the doses that wait in a quiet notification (after the ringing timed out). */
    fun showQuiet(context: Context) { if (enabled(context)) postAlert(context.applicationContext, waiting(context), loud = false) }

    /** Brings the alert up to date quietly (it stops ringing): after a dose was taken, skipped or put off. */
    fun refreshAlert(context: Context) {
        val app = context.applicationContext
        if (!enabled(app)) { MedRingService.quiet { app.getSystemService(NotificationManager::class.java).cancel(ALERT_ID) }; return }
        val nm = app.getSystemService(NotificationManager::class.java)
        // only touch it when it is showing (or ringing); otherwise a quiet one would appear before its time
        if (!MedRingService.ringing() && nm.activeNotifications.none { it.id == ALERT_ID }) return
        postAlert(app, waiting(app), loud = false)
    }

    // ---------------- running low ----------------

    private fun lowAlertedDay(context: Context, medId: Long): Long = prefs(context).getLong("low_$medId", 0)
    private fun setLowAlerted(context: Context, medId: Long, day: Long) { prefs(context).edit().putLong("low_$medId", day).apply() }

    /** Tells you once a day about each medicine that is running low. */
    fun checkLow(context: Context) {
        val app = context.applicationContext
        if (!enabled(app)) return
        val fa = fa(app)
        val today = LocalDate.now(zone()).toEpochDay()
        meds(app).filter { MedLogic.isLow(it) }.forEach { med ->
            if (lowAlertedDay(app, med.id) == today) return@forEach
            setLowAlerted(app, med.id, today)
            ensureChannel(app)
            val left = MedLogic.daysLeft(med) ?: 0
            val text = if (left <= 0) (if (fa) "${med.name} تمام شد؛ تمدیدش کن." else "${med.name} has run out; refill it.")
                else (if (fa) "${med.name}: برای ${Dates.digits(left.toString(), AppLanguage.FA)} روز دیگر دارو داری (${Dates.formatDate(LocalDate.now(zone()).plusDays(left.toLong()), Prefs.calendar(app), AppLanguage.FA, withYear = false)})."
                    else "${med.name}: $left days of stock left.")
            val open = PendingIntent.getActivity(app, 71_404, Intent(app, MainActivity::class.java).apply {
                this.action = WidgetCommands.MEDS; flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val b = NotificationCompat.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_stat_reminder)
                .setContentTitle(if (fa) "💊 دارو رو به اتمام است" else "💊 Running low").setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open).setAutoCancel(true)
            if (med.packSize > 0) b.addAction(0, if (fa) "تمدید کردم (+${Dates.digits(MedLogic.doseText(med.packSize, "", true).trim(), AppLanguage.FA)})" else "Refilled (+${MedLogic.doseText(med.packSize, "", false).trim()})",
                action(app, ACTION_REFILL, med, 0, 71_405 + (med.id % 1000).toInt()))
            Notifier.post(app, 72_500_000 + (med.id % 1000).toInt(), b.build())
        }
    }

    // ---------------- the alarm fires ----------------

    private fun alerted(context: Context): JSONObject = runCatching { JSONObject(prefs(context).getString("alerted", "{}")!!) }.getOrDefault(JSONObject())
    private fun nags(context: Context): JSONObject = runCatching { JSONObject(prefs(context).getString("nags", "{}")!!) }.getOrDefault(JSONObject())

    /** Alerts (once, together) for every dose that is due now (and again for put-off or repeating ones), then sets the next alarm. */
    fun fire(context: Context) {
        val app = context.applicationContext
        try {
            if (!enabled(app)) return
            ensureChannel(app)
            sweep(app)
            val now = System.currentTimeMillis()
            val s = snoozes(app)
            // snoozes of doses long gone are forgotten
            s.keys().asSequence().toList().forEach { k -> if (s.optLong(k) < now - 2 * 86_400_000L) s.remove(k) }
            val alerted = alerted(app)
            alerted.keys().asSequence().toList().forEach { k -> if (alerted.optLong(k) < now - 2 * 86_400_000L) alerted.remove(k) }
            val g = nags(app)
            g.keys().asSequence().toList().forEach { k -> if (g.optLong(k) < now - 2 * 86_400_000L) g.remove(k) }
            var loud = false
            waiting(app, now).forEach { slot ->
                val k = key(slot.dose.med.id, slot.dose.at)
                val snoozedUntil = s.optLong(k)
                val first = !alerted.has(k)
                // a repeat the medicine asks for, while nobody answers
                val nag = slot.dose.med.nagMin
                val repeat = nag > 0 && g.optLong(k) in 1..now
                if (first || snoozedUntil in 1..now || repeat) {
                    loud = true
                    alerted.put(k, now)
                    if (nag > 0) g.put(k, now + nag * 60_000L)
                    if (snoozedUntil in 1..now) s.remove(k)
                }
            }
            prefs(app).edit().putString("snoozes", s.toString()).putString("alerted", alerted.toString()).putString("nags", g.toString()).apply()
            if (loud) postAlert(app, waiting(app, now), loud = true) else refreshAlert(app)
            checkLow(app)
            tick++
        } finally { schedule(app) }
    }

    /** "Taken", "Later", "Skip" or "Refilled" on one dose, from a notification or the medicine page. */
    fun act(context: Context, action: String?, medId: Long, at: Long) {
        val med = store(context).medById(medId) ?: return
        val minute = Instant.ofEpochMilli(at).atZone(zone()).let { it.hour * 60 + it.minute }
        val dose = med.times.firstOrNull { it.minute == minute }?.dose ?: med.times.firstOrNull()?.dose ?: 1.0
        when (action) {
            ACTION_TAKE -> take(context, med, at, dose)
            ACTION_SNOOZE -> snooze(context, med, at)
            ACTION_SKIP -> skip(context, med, at, dose)
            ACTION_REFILL -> { refill(context, med, med.packSize); context.getSystemService(NotificationManager::class.java).cancel(72_500_000 + (med.id % 1000).toInt()) }
        }
    }

    // ---------------- backup and cloud ----------------

    fun medJson(m: Med, logs: List<MedLog>): JSONObject = JSONObject()
        .put("name", m.name).put("form", m.form).put("strength", m.strength).put("unit", m.unit)
        .put("times", JSONArray().apply { m.times.forEach { put(JSONObject().put("m", it.minute).put("d", it.dose)) } })
        .put("schedule", m.schedule).put("everyN", m.everyN).put("weekdays", m.weekdays).put("startDay", m.startDay).put("endDay", m.endDay)
        .put("stock", m.stock).put("lowDays", m.lowDays).put("packSize", m.packSize).put("food", m.food).put("note", m.note)
        .put("active", m.active).put("nagMin", m.nagMin).put("createdAt", m.createdAt)
        .put("log", JSONArray().apply {
            logs.take(120).forEach { l -> put(JSONObject().put("s", l.scheduledAt).put("at", l.at).put("d", l.dose).put("st", l.status)) }
        })

    fun medFromJson(o: JSONObject, id: Long = 0, uid: String = "", updatedAt: Long = 0): Med? {
        val name = o.optString("name").trim().take(80).ifBlank { return null }
        val times = o.optJSONArray("times")?.let { a -> (0 until minOf(a.length(), 24)).mapNotNull { i ->
            a.optJSONObject(i)?.let { MedTime(it.optInt("m").coerceIn(0, 1439), it.optDouble("d", 1.0).coerceIn(0.0, 1000.0)) }
        } }.orEmpty().ifEmpty { listOf(MedTime(8 * 60, 1.0)) }
        return Med(id = id, uid = uid, name = name, form = o.optString("form").takeIf { it in MedLogic.forms } ?: "PILL",
            strength = o.optString("strength").take(40), unit = o.optString("unit").take(20), times = times,
            schedule = o.optString("schedule").takeIf { it in listOf("EVERY_N", "WEEKDAYS", "AS_NEEDED") } ?: "EVERY_N",
            everyN = o.optInt("everyN", 1).coerceIn(1, 365), weekdays = o.optInt("weekdays") and 0x7F,
            startDay = o.optLong("startDay"), endDay = o.optLong("endDay"), stock = o.optDouble("stock", 0.0).coerceIn(0.0, 1_000_000.0),
            lowDays = o.optInt("lowDays", 5).coerceIn(0, 365), packSize = o.optDouble("packSize", 0.0).coerceIn(0.0, 1_000_000.0),
            food = o.optString("food").takeIf { it in listOf("ANY", "BEFORE", "AFTER", "WITH", "EMPTY") } ?: "ANY", note = o.optString("note").take(500),
            active = o.optBoolean("active", true), nagMin = o.optInt("nagMin").coerceIn(0, 240),
            createdAt = o.optLong("createdAt", System.currentTimeMillis()), updatedAt = updatedAt)
    }

    fun logsFromJson(o: JSONObject): List<MedLog> = o.optJSONArray("log")?.let { a ->
        (0 until minOf(a.length(), 500)).mapNotNull { i ->
            val l = a.optJSONObject(i) ?: return@mapNotNull null
            MedLog(medId = 0, medUid = "", scheduledAt = l.optLong("s"), at = l.optLong("at"), dose = l.optDouble("d"),
                status = l.optString("st").takeIf { it in listOf("TAKEN", "LATE", "SKIPPED", "MISSED") } ?: "TAKEN")
        }
    }.orEmpty()

    fun exportJson(context: Context): JSONArray? {
        val list = meds(context)
        if (list.isEmpty()) return null
        return JSONArray().apply { list.forEach { m -> put(medJson(m, logs(context, m.id)).put("uid", m.uid)) } }
    }

    fun importJson(context: Context, a: JSONArray) {
        val s = store(context)
        val have = s.meds().map { it.uid }.toSet()
        for (i in 0 until minOf(a.length(), 1000)) {
            val j = a.optJSONObject(i) ?: continue
            val uid = j.optString("uid").ifBlank { newUid() }
            if (uid in have) continue
            val m = medFromJson(j, uid = uid) ?: continue
            val saved = s.saveMed(m)
            s.replaceMedLogs(saved.id, saved.uid, logsFromJson(j))
        }
        tick++
        schedule(context)
    }
}

/** The alarm of the next dose. */
class MedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try { AppDisplay.load(context); Meds.fire(context) } finally { pending.finish() }
        }.start()
    }
}

/** "Taken", "In 10 minutes", "Skip" and "Refilled" from a notification. */
class MedActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try {
                val ids = intent.getLongArrayExtra(Meds.EXTRA_MEDS)
                val ats = intent.getLongArrayExtra(Meds.EXTRA_ATS)
                if (ids != null && ats != null) {
                    ids.zip(ats.toList()).forEach { (id, at) -> Meds.act(context, intent.action, id, at) }
                    return@Thread
                }
                Meds.act(context, intent.action, intent.getLongExtra(Meds.EXTRA_MED, 0), intent.getLongExtra(Meds.EXTRA_AT, 0))
            } finally { pending.finish() }
        }.start()
    }
}
