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

    /** Something better to do, for the nudge and the full screen. */
    val suggestionsFa = listOf("یکم کتاب بخون 📖", "به یکی از خانواده زنگ بزن ☎️", "چند دقیقه قدم بزن 🚶", "یه لیوان آب بخور 💧",
        "چشم‌هات رو چند دقیقه استراحت بده 👀", "چند تا نفس عمیق بکش 🌿", "یه کار کوچیک از فهرستت رو انجام بده ✅", "با یکی از دوستات حرف بزن 💬")
    val suggestionsEn = listOf("Read a little 📖", "Call someone in your family ☎️", "Take a short walk 🚶", "Have a glass of water 💧",
        "Rest your eyes for a few minutes 👀", "Take a few deep breaths 🌿", "Do one small thing from your list ✅", "Talk to a friend 💬")
}
