package com.yadavard.app

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * The "glass" look (hidden menu → appearance): Apple's Liquid Glass feel, after Glisse's material
 * (github.com/0kzh/glisse, MIT): translucent frosted surfaces over a soft colourful backdrop, a thin lit rim
 * instead of shadows, iOS system colours (blue, green, orange, red), big continuous corners and a floating tab bar.
 * Everything reads from the colour scheme, so most screens follow without changes; the backdrop is drawn under
 * every full screen by [ScreenSurface].
 */

val glassOn: Boolean get() = AppDisplay.glass

/** iOS system colours on translucent "materials" (light: white frost; dark: smoked glass). */
fun glassColors(dark: Boolean): ColorScheme = if (!dark) lightColorScheme(
    primary = Color(0xFF007AFF), onPrimary = Color.White,
    primaryContainer = Color(0x26007AFF), onPrimaryContainer = Color(0xFF003F8A),
    secondary = Color(0xFF34C759), onSecondary = Color.White,
    secondaryContainer = Color(0x2634C759), onSecondaryContainer = Color(0xFF0B5A23),
    tertiary = Color(0xFFFF9500), onTertiary = Color.White,
    tertiaryContainer = Color(0x26FF9500), onTertiaryContainer = Color(0xFF7A4100),
    error = Color(0xFFFF3B30), onError = Color.White, errorContainer = Color(0x24FF3B30), onErrorContainer = Color(0xFF8A0F09),
    background = Color.Transparent, onBackground = Color(0xE0000000),
    surface = Color.Transparent, onSurface = Color(0xE0000000),
    surfaceVariant = Color(0x1F767680), onSurfaceVariant = Color(0x993C3C43),
    surfaceContainerLowest = Color(0xCCFFFFFF), surfaceContainerLow = Color(0xA6FFFFFF),
    surfaceContainer = Color(0xEBFAFAFC), surfaceContainerHigh = Color(0xF2FAFAFC), surfaceContainerHighest = Color(0xF5F2F2F7),
    surfaceTint = Color.Transparent,
    outline = Color(0x293C3C43), outlineVariant = Color(0x1A3C3C43),
    inverseSurface = Color(0xEB1C1C1E), inverseOnSurface = Color.White, inversePrimary = Color(0xFF0A84FF),
    scrim = Color(0x66000000),
) else darkColorScheme(
    primary = Color(0xFF0A84FF), onPrimary = Color.White,
    primaryContainer = Color(0x330A84FF), onPrimaryContainer = Color(0xFFB5D8FF),
    secondary = Color(0xFF30D158), onSecondary = Color.Black,
    secondaryContainer = Color(0x3330D158), onSecondaryContainer = Color(0xFFB8F5C8),
    tertiary = Color(0xFFFF9F0A), onTertiary = Color.Black,
    tertiaryContainer = Color(0x33FF9F0A), onTertiaryContainer = Color(0xFFFFDDB0),
    error = Color(0xFFFF453A), onError = Color.White, errorContainer = Color(0x33FF453A), onErrorContainer = Color(0xFFFFC9C5),
    background = Color.Transparent, onBackground = Color.White,
    surface = Color.Transparent, onSurface = Color.White,
    surfaceVariant = Color(0x3D767680), onSurfaceVariant = Color(0x99EBEBF5),
    surfaceContainerLowest = Color(0x14FFFFFF), surfaceContainerLow = Color(0x1FFFFFFF),
    surfaceContainer = Color(0xEB2C2C2E), surfaceContainerHigh = Color(0xF22C2C2E), surfaceContainerHighest = Color(0xF53A3A3C),
    surfaceTint = Color.Transparent,
    outline = Color(0x40EBEBF5), outlineVariant = Color(0x24EBEBF5),
    inverseSurface = Color(0xEBF2F2F7), inverseOnSurface = Color.Black, inversePrimary = Color(0xFF007AFF),
    scrim = Color(0x99000000),
)

/** The header gradient (quick-add, alarm screen) in the glass look. */
val glassHero = listOf(0xFF0040C0, 0xFF007AFF, 0xFF5AC8FA)

/** What everything floats over in the glass look (kept for older callers): the wallpaper. */
@Composable
fun GlassBackdrop(modifier: Modifier = Modifier) = GlassWallpaper(modifier.fillMaxSize())

/** A full screen: the glass wallpaper under the content in the glass look (cards on it refract it), the plain background otherwise. */
@Composable
fun ScreenSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (!glassOn) { Surface(modifier, color = MaterialTheme.colorScheme.background, content = content); return }
    val wall = rememberGlassSource()
    Box(modifier) {
        GlassWallpaper(Modifier.matchParentSize(), wall)
        androidx.compose.runtime.CompositionLocalProvider(LocalGlassWallpaper provides wall) {
            Surface(Modifier.fillMaxSize(), color = Color.Transparent, content = content)
        }
    }
}

/** Top bars of full screens: frosted in the glass look (content scrolls under them), the page colour otherwise. */
@Composable
fun glassBarColor(): Color = if (!glassOn) MaterialTheme.colorScheme.background
    else if (isDarkTheme()) Color(0xE60B0F1A) else Color(0xE6F3F6FC)

/** The thin lit rim of a glass card (light from the top corner); null when the glass look is off. */
@Composable
fun glassRim(): BorderStroke? {
    if (!glassOn) return null
    val dark = isDarkTheme()
    val c = if (dark) listOf(Color.White.copy(alpha = .30f), Color.White.copy(alpha = .06f), Color.White.copy(alpha = .03f), Color.White.copy(alpha = .14f))
        else listOf(Color.White.copy(alpha = .95f), Color.White.copy(alpha = .35f), Color.White.copy(alpha = .2f), Color.White.copy(alpha = .7f))
    return BorderStroke(if (dark) .8.dp else 1.dp, Brush.linearGradient(c))
}

/** Cards cast no shadow in the glass look (a shadow under frosted glass shows through it). */
fun cardShadow(d: Dp): Dp = if (glassOn) 0.dp else d

/** The glass rim for any shape, as a modifier. */
@Composable
fun Modifier.glassEdge(shape: androidx.compose.ui.graphics.Shape): Modifier = glassRim()?.let { this.border(it, shape) } ?: this

/** The profile picture in the glass look: a round lens with a ring in the tier's colours, no wings or crowns. */
@Composable
fun GlassAvatar(tier: Tier?, size: Dp, content: @Composable () -> Unit) {
    val dark = isDarkTheme()
    val spin by rememberInfiniteTransition(label = "ring").animateFloat(0f, 360f, infiniteRepeatable(tween(12_000, easing = LinearEasing)), label = "spin")
    val ring = (tier?.metal?.let { listOf(it[2], it[1], it[3], it[2]) } ?: listOf(0xFF5AC8FA, 0xFF007AFF, 0xFFAF52DE, 0xFF5AC8FA)).map { Color(it) }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        // a soft glow of the ring's colour
        Box(Modifier.size(size * .92f).background(Brush.radialGradient(listOf(ring[1].copy(alpha = if (dark) .35f else .28f), Color.Transparent)), CircleShape))
        Canvas(Modifier.size(size * .74f)) {
            rotate(spin) { drawCircle(Brush.sweepGradient(ring), style = Stroke(width = this.size.minDimension * .045f)) }
        }
        Box(Modifier.size(size * .66f).liquidGlass(listOf(LocalGlassWallpaper.current), CircleShape, GlassStyle.Lens.copy(blur = 6f,
            tintLight = Color.White.copy(alpha = .35f), tintDark = Color.White.copy(alpha = .08f))))
        Box(Modifier.size(size * .52f).clip(CircleShape), contentAlignment = Alignment.Center) { content() }
    }
}
