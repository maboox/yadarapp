package com.yadavard.app

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** A location reminder: say [title] when you get to (or leave) a circle of [radius] metres, now or [delayMin] later. */
data class PlaceAlert(
    val id: Long,
    val title: String,
    val note: String = "",
    val lat: Double,
    val lng: Double,
    val radius: Int = 300,
    val place: String = "",
    /** "ENTER" or "EXIT". */
    val trigger: String = "ENTER",
    val delayMin: Int = 0,
    val once: Boolean = false,
    val ring: Boolean = false,
    val active: Boolean = true,
    /** Where you were at the last check: null = not known yet. */
    val inside: Boolean? = null,
    /** When the delayed alert is due (0 = none waiting). */
    val pendingAt: Long = 0,
    val firedAt: Long = 0,
)

object PlaceLogic {
    const val MIN_RADIUS = 50
    const val MAX_RADIUS = 20_000
    const val MAX_DELAY_MIN = 24 * 60

    /** Metres between two points (haversine). */
    fun distance(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
        return 2 * r * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /**
     * Inside or outside, with a margin so a shaky fix on the edge does not flip it: you are in once you are within the
     * circle, and out only once you are clearly past it (the larger of 50 m and the fix's accuracy, at most the radius).
     */
    fun insideNow(a: PlaceAlert, lat: Double, lng: Double, accuracy: Float): Boolean? {
        val d = distance(a.lat, a.lng, lat, lng)
        val margin = maxOf(50.0, accuracy.toDouble()).coerceAtMost(a.radius.toDouble())
        return when {
            d <= a.radius -> true
            d > a.radius + margin -> false
            else -> a.inside // on the edge: keep what it was
        }
    }

    sealed class Step {
        /** Nothing to say; maybe the state changed. */
        data class Keep(val alert: PlaceAlert) : Step()
        /** Say it now. */
        data class Fire(val alert: PlaceAlert) : Step()
    }

    /**
     * One location fix for one alert. The first fix only learns where you are (no alert for being somewhere already).
     * A crossing that matches the trigger fires now, or sets [PlaceAlert.pendingAt]; crossing back before then
     * cancels it (10 minutes after arriving means you are still there).
     */
    fun onFix(a: PlaceAlert, lat: Double, lng: Double, accuracy: Float, now: Long): Step {
        if (!a.active) return Step.Keep(a)
        // a fix too rough for this circle tells nothing
        if (accuracy > maxOf(a.radius * 2f, 500f)) return due(a, now)
        val inside = insideNow(a, lat, lng, accuracy) ?: return due(a, now)
        val was = a.inside
        var next = a.copy(inside = inside)
        if (was == null || was == inside) return due(next, now)
        val matches = (a.trigger == "ENTER" && inside) || (a.trigger == "EXIT" && !inside)
        next = if (matches) {
            if (a.delayMin <= 0) return Step.Fire(next.copy(pendingAt = 0))
            next.copy(pendingAt = now + a.delayMin * 60_000L)
        } else next.copy(pendingAt = 0)
        return Step.Keep(next)
    }

    /** A delayed alert whose time came. */
    fun due(a: PlaceAlert, now: Long): Step =
        if (a.active && a.pendingAt in 1..now) Step.Fire(a.copy(pendingAt = 0)) else Step.Keep(a)

    /** After it fired: a once-only alert switches itself off. */
    fun afterFire(a: PlaceAlert, now: Long) = a.copy(firedAt = now, pendingAt = 0, active = a.active && !a.once)

    fun radiusText(m: Int, fa: Boolean): String = when {
        m >= 1000 && m % 1000 == 0 -> if (fa) "${Dates.digits((m / 1000).toString(), AppLanguage.FA)} کیلومتر" else "${m / 1000} km"
        m >= 1000 -> if (fa) "${Dates.digits("%.1f".format(java.util.Locale.ROOT, m / 1000.0), AppLanguage.FA)} کیلومتر" else "%.1f km".format(java.util.Locale.ROOT, m / 1000.0)
        else -> if (fa) "${Dates.digits(m.toString(), AppLanguage.FA)} متر" else "$m m"
    }

    fun delayText(min: Int, fa: Boolean): String = when {
        min <= 0 -> if (fa) "همان لحظه" else "right away"
        min % 60 == 0 -> if (fa) "${Dates.digits((min / 60).toString(), AppLanguage.FA)} ساعت بعد" else "${min / 60} h later"
        min > 60 -> if (fa) "${Dates.digits((min / 60).toString(), AppLanguage.FA)} ساعت و ${Dates.digits((min % 60).toString(), AppLanguage.FA)} دقیقه بعد" else "${min / 60} h ${min % 60} min later"
        else -> if (fa) "${Dates.digits(min.toString(), AppLanguage.FA)} دقیقه بعد" else "$min min later"
    }
}
