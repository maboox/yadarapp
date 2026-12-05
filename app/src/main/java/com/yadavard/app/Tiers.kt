package com.yadavard.app

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * What token purchases earn: bronze (under 200 tokens bought), silver (200–500), gold (500–1500), diamond (over
 * 1500); the admin has a medal of its own and a galaxy Yadimo. Nothing bought: no frame.
 * [metal] is dark, mid, highlight, mid, deep; [gem] is the inside; higher tiers add a second ring and set stones
 * ([stars]) and a stronger glow. (crest, wings, crown, sparkles, rays are no longer drawn.)
 */
enum class Tier(val fa: String, val en: String, val emoji: String, val metal: List<Long>, val gem: List<Long>, val glow: Long,
                val stars: Int, val double: Boolean = false, val crest: Boolean = false, val wings: Boolean = false,
                val crown: Boolean = false, val sparkles: Int = 0, val rays: Boolean = false) {
    BRONZE("برنزی", "Bronze", "🥉", listOf(0xFF5A2E12, 0xFFB8723C, 0xFFF6C79A, 0xFFA8602C, 0xFF4A240C), listOf(0xFF3A1A0B, 0xFF120703), 0xFFFF9A4A, 0),
    SILVER("نقره‌ای", "Silver", "🥈", listOf(0xFF5D6678, 0xFFC9D2E0, 0xFFFFFFFF, 0xFFAAB4C6, 0xFF4B5466), listOf(0xFF1D2A4D, 0xFF0A1022), 0xFFCFE0FF, 1,
        double = true, sparkles = 2),
    GOLD("طلایی", "Gold", "🥇", listOf(0xFF7A4E00, 0xFFE2A92A, 0xFFFFF2B0, 0xFFD69A1A, 0xFF6A4200), listOf(0xFF3D2300, 0xFF140B00), 0xFFFFC93D, 2,
        double = true, crest = true, sparkles = 5),
    DIAMOND("الماسی", "Diamond", "💎", listOf(0xFF2B6FB8, 0xFF8FD6FF, 0xFFFFFFFF, 0xFF5FB4FF, 0xFF1D4F8F), listOf(0xFF0D2A5C, 0xFF050C22), 0xFF8FE4FF, 3,
        double = true, crest = true, wings = true, sparkles = 7, rays = true),
    ADMIN("ادمین", "Admin", "👑", listOf(0xFF3B1680, 0xFFA067FF, 0xFFFFE08A, 0xFF7B3CFF, 0xFF2A0C5C), listOf(0xFF1A0838, 0xFF05010F), 0xFFB98CFF, 3,
        double = true, wings = true, crown = true, sparkles = 6, rays = true);

    companion object {
        fun of(purchased: Double, admin: Boolean): Tier? = when {
            admin -> ADMIN
            purchased > 1500 -> DIAMOND
            purchased >= 500 -> GOLD
            purchased >= 200 -> SILVER
            purchased > 0 -> BRONZE
            else -> null
        }
    }
}

// The frame is drawn in a 100×100 box (the medal's radius 43), with room around it for the glow:
// the canvas covers -12…112 in both directions.
private const val BOX = 124f
private const val PAD = 12f

/**
 * The tier's frame: a round medal, calm and weighty like the rest of the app. A thick band of the tier's metal with a
 * soft bevel, a second fine ring from silver up, small set stones on the band (one per star), and a slow light
 * gliding over the metal. No wings or crowns: the metal and the stones tell the tier.
 */
private fun DrawScope.frame(t: Tier, shine: Float, light: Boolean = false) {
    val u = size.minDimension / BOX
    val at = { x: Float, y: Float -> Offset((x + PAD) * u, (y + PAD) * u) }
    val c = t.metal.map { Color(it) }
    val (d1, m1, hl, m2, d2) = c
    val mid = at(50f, 50f)
    val outer = 43f * u
    val band = 7f * u
    // a soft shadow under the medal
    drawCircle(Brush.radialGradient(listOf(Color.Black.copy(alpha = if (light) .16f else .35f), Color.Transparent), mid + Offset(0f, 2.5f * u), outer + 6f * u),
        outer + 6f * u, mid + Offset(0f, 2.5f * u))
    // the band of metal, lit from the top
    val metal = Brush.linearGradient(listOf(hl, m1, m2, d2), start = at(30f, 6f), end = at(70f, 94f))
    drawCircle(metal, outer - band / 2, mid, style = Stroke(band))
    // bevel: a light edge outside on top, a dark one inside
    drawCircle(Brush.verticalGradient(listOf(Color.White.copy(alpha = .55f), Color.Transparent), startY = mid.y - outer, endY = mid.y),
        outer - .6f * u, mid, style = Stroke(1.2f * u))
    drawCircle(d1.copy(alpha = .55f), outer - band, mid, style = Stroke(.9f * u))
    if (t.double) drawCircle(Brush.linearGradient(listOf(hl, m2), start = at(50f, 6f), end = at(50f, 94f)), outer - band - 2.2f * u, mid, style = Stroke(1.1f * u))
    // the inside: soft and light (tinted by the metal) in the light theme, deep in the dark one
    val inner = outer - band - (if (t.double) 3.4f else 1.2f) * u
    val gem = if (light) listOf(Color.White, Color(t.metal[2]).copy(alpha = .5f), Color(t.metal[1]).copy(alpha = .28f)) else t.gem.map { Color(it) }
    drawCircle(Brush.radialGradient(gem, center = mid - Offset(0f, inner * .25f), radius = inner * 1.35f), inner, mid)
    // stones set in the band, at the bottom (and one at the top for the admin)
    val stones = when (t.stars) { 1 -> listOf(90f); 2 -> listOf(80f, 100f); 3 -> listOf(72f, 90f, 108f); else -> emptyList() } +
        if (t == Tier.ADMIN) listOf(-90f) else emptyList()
    val r = outer - band / 2
    stones.forEach { deg ->
        val a = Math.toRadians(deg.toDouble())
        val p = mid + Offset((cos(a) * r).toFloat(), (sin(a) * r).toFloat())
        val s = band * .42f
        drawCircle(d2, s + .7f * u, p)
        drawCircle(Brush.radialGradient(listOf(Color.White, Color(t.glow), d1), center = p - Offset(s * .3f, s * .35f), radius = s * 1.5f), s, p)
    }
    // the light gliding over the metal
    clipPath(Path().apply { addOval(androidx.compose.ui.geometry.Rect(mid, outer)) }) {
        rotate(shine * 360f, mid) {
            drawCircle(Brush.sweepGradient(listOf(Color.Transparent, Color.White.copy(alpha = .38f), Color.Transparent, Color.Transparent), center = mid),
                outer - band / 2, mid, style = Stroke(band))
        }
    }
}

/** A soft glow around the medal that breathes; brighter for the higher tiers. */
private fun DrawScope.effects(t: Tier, breathe: Float, turn: Float, twinkle: Float) {
    val glow = Color(t.glow)
    val r = size.minDimension * .40f
    val strength = when (t) { Tier.BRONZE -> .22f; Tier.SILVER -> .28f; Tier.GOLD -> .34f; else -> .40f }
    drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = strength * (.7f + .3f * breathe)), Color.Transparent), center, r * (1f + .06f * breathe)),
        r * (1f + .06f * breathe))
}

/**
 * Someone's picture in the frame their purchases earned, with its effects; [content] (Yadimo) sits in the middle.
 * No tier: a plain round frame.
 */
@Composable
fun TierFrame(tier: Tier?, size: Dp, content: @Composable () -> Unit) {
    if (tier == null) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.size(size * .62f)) {}
            Box(Modifier.size(size * .5f), contentAlignment = Alignment.Center) { content() }
        }
        return
    }
    val anim = rememberInfiniteTransition(label = "tier")
    val shine by anim.animateFloat(0f, 1f, infiniteRepeatable(tween(7000, easing = LinearEasing)), label = "shine")
    val turn by anim.animateFloat(0f, 360f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "turn")
    val breathe by anim.animateFloat(0f, 1f, infiniteRepeatable(tween(2600), RepeatMode.Reverse), label = "breathe")
    val twinkle by anim.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "twinkle")
    val light = !isDarkTheme()
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) { effects(tier, breathe, turn, twinkle) }
        Canvas(Modifier.fillMaxSize()) { frame(tier, shine, light) }
        // the picture fills the inside of the hexagon (a little lower than the middle, like the frame's gem)
        Box(Modifier.size(size * .5f), contentAlignment = Alignment.Center) { content() }
    }
}

/** The level number in a small round medal, in the metal of the tier (plain steel when there is none). */
@Composable
fun LevelMedal(tier: Tier?, level: Int, size: Dp = 28.dp) {
    val metal = (tier?.metal ?: listOf(0xFF2C3A6A, 0xFF55608F, 0xFF9AA6D6, 0xFF46507C, 0xFF1D2648)).map { Color(it) }
    val light = !isDarkTheme()
    val gem = if (light) listOf(Color.White, metal[2].copy(alpha = .5f)) else (tier?.gem ?: listOf(0xFF1B2446, 0xFF0C1124)).map { Color(it) }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val u = this.size.minDimension / 40f
            val at = { x: Float, y: Float -> Offset(x * u, y * u) }
            drawCircle(Brush.linearGradient(listOf(metal[2], metal[1], metal[4]), at(10f, 0f), at(30f, 40f)), 19f * u, at(20f, 20f))
            drawCircle(metal[4].copy(alpha = .6f), 19f * u, at(20f, 20f), style = Stroke(.8f * u))
            drawCircle(Brush.radialGradient(gem, center = at(20f, 15f), radius = 18f * u), 15f * u, at(20f, 20f))
        }
        Text(n(level), color = if (light) metal[4] else metal[2], fontWeight = FontWeight.Black,
            fontSize = (size.value * .36f).sp, style = MaterialTheme.typography.labelSmall)
    }
}

/** A small shining label with the tier's medal, e.g. "💎 الماسی". */
@Composable
fun TierChip(tier: Tier) {
    Surface(shape = CircleShape, color = Color(tier.metal[1]).copy(alpha = .28f), modifier = Modifier.clip(CircleShape).shimmer(true, .35f)) {
        Text("${tier.emoji} ${t(tier.fa, tier.en)}", Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}
