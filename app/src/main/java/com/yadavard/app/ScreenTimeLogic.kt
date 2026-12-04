package com.yadavard.app

// Pure code for the screen-time feature: how long each app was in front today, and what a limit says now. No Android
// imports, so it is covered by JVM unit tests.

/** A daily limit on one app. [mode]: NUDGE (Yadimo or a notification says so) or BLOCK (a full screen asks to stop or extend). */
data class AppLimit(val pkg: String, val label: String, val minutes: Int, val mode: String = "NUDGE", val warn: Boolean = true)

/** One foreground change of an app: [resumed] true when it came to the front, false when it left. */
data class UsageEvent(val time: Long, val pkg: String, val resumed: Boolean)

object ScreenTimeLogic {
    /** Warn this many minutes before a limit. */
    const val WARN_MIN = 5
    /** While over a NUDGE limit, say it again this often. */
    const val REPEAT_MIN = 10

    /** Time in front per app since [from], and the app in front now (if any). */
    data class Usage(val ms: Map<String, Long>, val current: String?)

    fun usage(events: List<UsageEvent>, from: Long, now: Long): Usage {
        val total = HashMap<String, Long>()
        val open = HashMap<String, Long>()
        var current: String? = null
        for (e in events.sortedBy { it.time }) {
            if (e.time > now) break
            if (e.resumed) {
                // another app coming to the front ends the one before (some phones skip its "paused")
                current?.takeIf { it != e.pkg }?.let { prev -> open.remove(prev)?.let { start -> total[prev] = (total[prev] ?: 0) + (e.time - maxOf(start, from)).coerceAtLeast(0) } }
                if (e.pkg !in open) open[e.pkg] = e.time
                current = e.pkg
            } else {
                open.remove(e.pkg)?.let { start -> total[e.pkg] = (total[e.pkg] ?: 0) + (e.time - maxOf(start, from)).coerceAtLeast(0) }
                if (current == e.pkg) current = null
            }
        }
        open.forEach { (pkg, start) -> total[pkg] = (total[pkg] ?: 0) + (now - maxOf(start, from)).coerceAtLeast(0) }
        return Usage(total, current)
    }

    enum class Level { OK, WARN, OVER }

    /** Where an app stands against its limit today ([extraMin]: minutes added with "a little more"). */
    fun level(usedMs: Long, limit: AppLimit, extraMin: Int = 0): Level {
        val allowed = (limit.minutes + extraMin) * 60_000L
        return when {
            usedMs >= allowed -> Level.OVER
            limit.warn && usedMs >= allowed - WARN_MIN * 60_000L -> Level.WARN
            else -> Level.OK
        }
    }

    /** Minutes left before the limit (0 when over). */
    fun minutesLeft(usedMs: Long, limit: AppLimit, extraMin: Int = 0): Int =
        (((limit.minutes + extraMin) * 60_000L - usedMs).coerceAtLeast(0) / 60_000L).toInt()

    /** "1 h 25 min" / "۱ ساعت و ۲۵ دقیقه". */
    fun durationText(ms: Long, fa: Boolean): String {
        val minutes = (ms / 60_000L).toInt()
        val h = minutes / 60; val m = minutes % 60
        val digits = { v: Int -> if (fa) Dates.digits(v.toString(), AppLanguage.FA) else v.toString() }
        return when {
            fa && h > 0 && m > 0 -> "${digits(h)} ساعت و ${digits(m)} دقیقه"
            fa && h > 0 -> "${digits(h)} ساعت"
            fa -> "${digits(m)} دقیقه"
            h > 0 && m > 0 -> "$h h $m min"
            h > 0 -> "$h h"
            else -> "$m min"
        }
    }

    /*
     * What Yadimo says. Kind and varied: no blame, no "instead of this, do that"; {app} is the app's name and {min}
     * the minutes left. [pick] goes through a whole list before any line comes back.
     */
    val warnFa = listOf(
        "{min} دقیقه از وقتِ {app} مانده ⏳",
        "یه خبر کوچیک: {min} دقیقهٔ دیگه وقتِ {app} تمومه 🙂",
        "گفتم بدونی؛ {app} هنوز {min} دقیقه وقت داره 🌱",
        "تا {min} دقیقهٔ دیگه به سقفی که برای {app} گذاشتی می‌رسی ⏳",
        "حواسم هست: {min} دقیقه از {app} باقی مونده ✨")
    val warnEn = listOf(
        "{min} minutes left on {app} ⏳",
        "Just so you know: {app} has {min} minutes left 🙂",
        "{min} more minutes on {app} today 🌱",
        "You'll reach the limit you set for {app} in {min} minutes ⏳",
        "Heads-up: {min} minutes of {app} left ✨")
    val overFa = listOf(
        "وقتی که برای {app} گذاشته بودی امروز تموم شد 🌙",
        "یه یادآوری دوستانه: قرارِ امروزت با {app} تموم شد ✨",
        "سقفِ امروزِ {app} پر شد؛ من فقط خبر دادم، تصمیم با خودته 💛",
        "به اندازه‌ای که خودت برای {app} گذاشتی رسیدی 🙂",
        "زمانِ امروزِ {app} تموم شده؛ فردا دوباره وقت داری 🌤",
        "قرارت با {app} برای امروز کامل شد 🌿")
    val overEn = listOf(
        "The time you set for {app} today is done 🌙",
        "A friendly reminder: today's time on {app} is over ✨",
        "You've reached today's limit for {app}; just letting you know, it's your call 💛",
        "That's the amount you planned for {app} today 🙂",
        "Today's time on {app} is used up; tomorrow brings a fresh one 🌤",
        "Your plan for {app} today is complete 🌿")
    /** Small kind things to add after a message; none of them says "instead". */
    val tipsFa = listOf(
        "یه لیوان آب هم می‌چسبه 💧", "چشم‌ها هم یه کم استراحت دوست دارن 👀", "چند تا نفس عمیق حال آدم رو خوب می‌کنه 🌿",
        "یه کش‌وقوس کوچیک به بدنت بده 🙆", "شاید وقتِ یه چای یا قهوه باشه ☕", "چند دقیقه قدم زدن هم حال می‌ده 🚶",
        "یه آهنگ دوست‌داشتنی گوش بده 🎵", "یه نگاه به پنجره و آسمون بنداز ☁️", "چند صفحه کتاب هم گزینهٔ خوبیه 📖")
    val tipsEn = listOf(
        "A glass of water might feel nice 💧", "Your eyes would enjoy a short rest 👀", "A few deep breaths can feel good 🌿",
        "Maybe a little stretch 🙆", "Could be time for a tea or coffee ☕", "A few minutes' walk feels good too 🚶",
        "Play a song you love 🎵", "Take a look out of the window ☁️", "A few pages of a book is nice too 📖")

    /** An index into a list of [size] lines that is not in [recent]; once all were used it starts over. */
    fun pick(size: Int, recent: List<Int>, random: Int): Int {
        if (size <= 1) return 0
        val used = recent.filter { it in 0 until size }.toSet()
        val free = (0 until size).filter { it !in used }.ifEmpty { (0 until size).filter { it != recent.lastOrNull() } }
        return free[Math.floorMod(random, free.size)]
    }

    /** The recent list after [index] was used; it is emptied when every line of the list has had its turn. */
    fun remember(size: Int, recent: List<Int>, index: Int): List<Int> {
        val next = recent.filter { it in 0 until size && it != index } + index
        return if (next.size >= size) listOf(index) else next
    }

    fun fill(line: String, app: String, minutes: String = "") = line.replace("{app}", app).replace("{min}", minutes)
}
