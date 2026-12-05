package com.yadavard.app

/*
 * Liquid Glass for Yadimo's glass look: real refraction of what is behind (the rim bends it like a lens), a little
 * colour dispersion at the rim, frost, saturation, a lit edge and a soft shadow.
 *
 * The refraction shader is adapted from Kyant's "AndroidLiquidGlass / Backdrop" library
 * (https://github.com/Kyant0/AndroidLiquidGlass), Copyright 2025 Kyant, licensed under the Apache License 2.0
 * (http://www.apache.org/licenses/LICENSE-2.0). The library itself needs a newer Compose than this app, so the
 * idea is rebuilt here on Compose 1.7's GraphicsLayer.
 *
 * How it works: a "source" (the wallpaper, or the whole screen) records what it draws into a GraphicsLayer. A glass
 * piece draws that layer again, moved to where the piece is, through a RenderEffect chain (colour → blur → lens
 * shader), clipped to its shape. Android 13+ gets the full lens; 12 gets frost only; older phones a tinted fill.
 */

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** Something glass can show through: it records what it draws, and where it is on the window. */
@Stable
class GlassSource(val layer: GraphicsLayer) {
    var position by mutableStateOf(Offset.Zero)
    var ready by mutableStateOf(false)
}

@Composable
fun rememberGlassSource(): GlassSource {
    val layer = rememberGraphicsLayer()
    return remember(layer) { GlassSource(layer) }
}

/** The wallpaper under the current screen (cards refract it). */
val LocalGlassWallpaper = staticCompositionLocalOf<GlassSource?> { null }

/** Records what this draws, for glass on top of it to refract. */
fun Modifier.glassSource(source: GlassSource): Modifier = this
    .onGloballyPositioned { source.position = it.positionInWindow() }
    .drawWithContent {
        source.layer.record { this@drawWithContent.drawContent() }
        drawLayer(source.layer)
        source.ready = true
    }

/** How a piece of glass looks. Sizes are in dp. */
@Immutable
data class GlassStyle(
    val blur: Float,
    /** How far in from the edge the rim bends. */
    val bevel: Float,
    /** How far the rim moves what is behind it. */
    val bend: Float,
    /** Colour split at the rim (0 = none). */
    val dispersion: Float = 0f,
    /** Pulls the bend toward the middle, like a dome. */
    val depth: Float = 0f,
    val saturation: Float = 1.5f,
    /** The frost colour over it, light and dark. */
    val tintLight: Color = Color.White.copy(alpha = .40f),
    val tintDark: Color = Color.Black.copy(alpha = .28f),
    /** How bright the lit edge is (0–1). */
    val rim: Float = .9f,
    val shadow: Dp = 0.dp,
) {
    companion object {
        /** Cards with text: well frosted, so anything is readable on them. */
        val Card = GlassStyle(blur = 9f, bevel = 16f, bend = 20f, dispersion = .15f, saturation = 1.6f,
            tintLight = Color.White.copy(alpha = .52f), tintDark = Color(0xFF0B0F1A).copy(alpha = .46f), rim = .9f, shadow = 10.dp)
        /** Bars over the content: clearer, with dispersion at the rim. */
        val Bar = GlassStyle(blur = 4f, bevel = 22f, bend = 30f, dispersion = .55f, depth = .1f, saturation = 1.8f,
            tintLight = Color.White.copy(alpha = .30f), tintDark = Color(0xFF0B0F1A).copy(alpha = .32f), rim = 1f, shadow = 16.dp)
        /** A clear lens (the tab bar's moving drop, round buttons): strong bend, little frost. */
        val Lens = GlassStyle(blur = 0f, bevel = 26f, bend = 34f, dispersion = 1.1f, depth = .25f, saturation = 1.25f,
            tintLight = Color.White.copy(alpha = .10f), tintDark = Color.White.copy(alpha = .06f), rim = 1f, shadow = 8.dp)
        /** Round buttons over the wallpaper. */
        val Orb = GlassStyle(blur = 5f, bevel = 20f, bend = 26f, dispersion = .6f, depth = .2f, saturation = 1.7f,
            tintLight = Color.White.copy(alpha = .36f), tintDark = Color(0xFF0B0F1A).copy(alpha = .30f), rim = 1f, shadow = 12.dp)
    }
}

private const val SDF = """
float sdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    float outside = length(max(cornerCoord, 0.0)) - radius;
    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
    return outside + inside;
}
float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {
        return sign(coord) * normalize(max(cornerCoord, 0.0));
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}
float circleMap(float x) { return 1.0 - sqrt(1.0 - x * x); }
"""

/** The lens: near the rim, what is behind is pulled from further out (bent), each colour a little differently. */
private const val LENS = """
uniform shader content;
uniform float2 size;
uniform float2 offset;
uniform float radius;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float depthEffect;
uniform float chromaticAberration;
$SDF
half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centered = (coord - offset) - halfSize;
    float r = min(radius, min(halfSize.x, halfSize.y));
    float sd = sdRoundedRect(centered, halfSize, r);
    if (-sd >= refractionHeight) { return content.eval(coord); }
    sd = min(sd, 0.0);
    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;
    float gradRadius = min(r * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = normalize(gradSdRoundedRect(centered, halfSize, gradRadius) + depthEffect * normalize(centered + float2(0.0001)));
    float2 refracted = coord + d * grad;
    if (chromaticAberration <= 0.0) { return content.eval(refracted); }
    float k = chromaticAberration * ((centered.x * centered.y) / (halfSize.x * halfSize.y));
    float2 disp = d * grad * k;
    half4 c = half4(0.0);
    half4 red = content.eval(refracted + disp);              c.r += red.r / 3.5;  c.a += red.a / 7.0;
    half4 orange = content.eval(refracted + disp * 0.6667); c.r += orange.r / 3.5; c.g += orange.g / 7.0; c.a += orange.a / 7.0;
    half4 yellow = content.eval(refracted + disp * 0.3333); c.r += yellow.r / 3.5; c.g += yellow.g / 3.5; c.a += yellow.a / 7.0;
    half4 green = content.eval(refracted);                   c.g += green.g / 3.5; c.a += green.a / 7.0;
    half4 cyan = content.eval(refracted - disp * 0.3333);   c.g += cyan.g / 3.5;  c.b += cyan.b / 3.0;  c.a += cyan.a / 7.0;
    half4 blue = content.eval(refracted - disp * 0.6667);   c.b += blue.b / 3.0;  c.a += blue.a / 7.0;
    half4 purple = content.eval(refracted - disp);           c.r += purple.r / 7.0; c.b += purple.b / 3.0; c.a += purple.a / 7.0;
    return c;
}
"""

private fun saturation(s: Float): ColorMatrixColorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(s) })

/** What can be drawn: 2 = lens, 1 = frost only, 0 = tinted fill. */
val glassLevel: Int = when {
    Build.VERSION.SDK_INT >= 33 -> 2
    Build.VERSION.SDK_INT >= 31 -> 1
    else -> 0
}

private class GlassHolder {
    var position by mutableStateOf(Offset.Zero)
    var effectKey: Any? = null
    var effect: androidx.compose.ui.graphics.RenderEffect? = null
    /** A RuntimeShader (Android 13+), kept untyped so older phones never load the class. */
    var shader: Any? = null
}

/**
 * Draws Liquid Glass of [shape] behind this element, showing [sources] (drawn in order) bent and frosted.
 * [corner] is the corner radius in px used by the lens (a circle: half the shorter side). [scale] grows the glass
 * from its middle (a pressed drop).
 */
fun Modifier.liquidGlass(
    sources: List<GlassSource?>,
    shape: Shape,
    style: GlassStyle,
    corner: Dp? = null,
    scaleX: () -> Float = { 1f },
    scaleY: () -> Float = scaleX,
    tint: Color? = null,
): Modifier = composed {
    val holder = remember { GlassHolder() }
    val layer = rememberGraphicsLayer()
    val dark = isDarkTheme()
    val density = LocalDensity.current
    val shadowMod = if (style.shadow > 0.dp) Modifier.shadow(style.shadow, shape, clip = false,
        ambientColor = Color.Black.copy(alpha = if (dark) .5f else .18f), spotColor = Color.Black.copy(alpha = if (dark) .5f else .22f)) else Modifier
    this.then(shadowMod)
        .onGloballyPositioned { holder.position = it.positionInWindow() }
        .drawBehind {
            val pos = holder.position
            val glassSize = Size(size.width * scaleX(), size.height * scaleY())
            val inset = Offset((size.width - glassSize.width) / 2f, (size.height - glassSize.height) / 2f)
            val outline = shape.createOutline(glassSize, layoutDirection, this)
            val path = Path().apply { addOutline(outline) }
            val radiusPx = corner?.toPx() ?: (outline as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: (minOf(glassSize.width, glassSize.height) / 2f)
            translate(inset.x, inset.y) {
                clipPath(path) {
                    val live = sources.filterNotNull().filter { it.ready }
                    if (glassLevel >= 1 && live.isNotEmpty()) {
                        val pad = with(density) { (style.bend + style.blur * 3 + 4).dp.toPx() }.coerceAtLeast(1f)
                        val w = (glassSize.width + pad * 2).toInt().coerceAtLeast(1)
                        val h = (glassSize.height + pad * 2).toInt().coerceAtLeast(1)
                        layer.renderEffect = effectFor(holder, style, glassSize, pad, radiusPx, density.density)
                        val origin = pos + inset
                        layer.record(size = IntSize(w, h)) {
                            live.forEach { src ->
                                translate(src.position.x - origin.x + pad, src.position.y - origin.y + pad) { drawLayer(src.layer) }
                            }
                        }
                        translate(-pad, -pad) { drawLayer(layer) }
                    }
                    // the frost colour (stronger without blur, so text stays readable)
                    val base = tint ?: if (dark) style.tintDark else style.tintLight
                    val frost = if (glassLevel == 0) base.copy(alpha = (base.alpha + .4f).coerceAtMost(.92f)) else base
                    drawRect(frost, size = glassSize)
                    drawRim(path, glassSize, radiusPx, style.rim, dark)
                }
            }
        }
}

/** The lit edge: bright where the light from the top-left (and its reflection bottom-right) meets the rim. */
private fun DrawScope.drawRim(path: Path, size: Size, radius: Float, strength: Float, dark: Boolean) {
    if (strength <= 0f) return
    val a = strength * (if (dark) .55f else .95f)
    val edge = Brush.linearGradient(
        0f to Color.White.copy(alpha = a), .35f to Color.White.copy(alpha = a * .18f),
        .65f to Color.White.copy(alpha = a * .08f), 1f to Color.White.copy(alpha = a * .7f),
        start = Offset.Zero, end = Offset(size.width, size.height))
    drawPath(path, edge, style = Stroke(width = 2.2f * density))
    // a soft inner glow along the rim
    drawPath(path, Brush.radialGradient(listOf(Color.Transparent, Color.White.copy(alpha = if (dark) .05f else .16f)),
        center = Offset(size.width / 2, size.height / 2), radius = maxOf(size.width, size.height) * .75f), style = Stroke(width = 10f * density))
}

private fun effectFor(holder: GlassHolder, style: GlassStyle, size: Size, pad: Float, radius: Float, density: Float): androidx.compose.ui.graphics.RenderEffect? {
    if (Build.VERSION.SDK_INT < 31) return null
    val key = listOf(style, size.width.toInt(), size.height.toInt(), pad.toInt(), radius.toInt())
    if (holder.effectKey == key) return holder.effect
    var e: RenderEffect = RenderEffect.createColorFilterEffect(saturation(style.saturation))
    if (style.blur > 0f) {
        val b = style.blur * density
        e = RenderEffect.createChainEffect(RenderEffect.createBlurEffect(b, b, Shader.TileMode.CLAMP), e)
    }
    if (Build.VERSION.SDK_INT >= 33 && style.bend > 0f) {
        val shader = (holder.shader as? RuntimeShader) ?: RuntimeShader(LENS).also { holder.shader = it }
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("offset", pad, pad)
        shader.setFloatUniform("radius", radius)
        shader.setFloatUniform("refractionHeight", minOf(style.bevel * density, minOf(size.width, size.height) / 2f))
        shader.setFloatUniform("refractionAmount", -style.bend * density)
        shader.setFloatUniform("depthEffect", style.depth)
        shader.setFloatUniform("chromaticAberration", style.dispersion)
        e = RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"), e)
    }
    holder.effectKey = key
    holder.effect = e.asComposeRenderEffect()
    return holder.effect
}

/** The glass look's wallpaper: soft ribbons of light (light and dark), with a little light at the top for titles. */
@androidx.compose.runtime.Composable
fun GlassWallpaper(modifier: Modifier = Modifier, source: GlassSource? = null) {
    val dark = isDarkTheme()
    val image = ImageBitmap.imageResource(if (dark) R.drawable.glass_wall_dark else R.drawable.glass_wall_light)
    androidx.compose.foundation.Canvas(modifier.then(if (source != null) Modifier.glassSource(source) else Modifier)) {
        // centre-crop the picture onto the screen
        val iw = image.width.toFloat(); val ih = image.height.toFloat()
        val k = maxOf(size.width / iw, size.height / ih)
        val dw = iw * k; val dh = ih * k
        drawImage(image, srcOffset = androidx.compose.ui.unit.IntOffset.Zero, srcSize = IntSize(image.width, image.height),
            dstOffset = androidx.compose.ui.unit.IntOffset(((size.width - dw) / 2).toInt(), ((size.height - dh) / 2).toInt()),
            dstSize = IntSize(dw.toInt(), dh.toInt()), filterQuality = FilterQuality.Medium)
        // titles at the top read on a calmer area
        drawRect(Brush.verticalGradient(0f to (if (dark) Color.Black.copy(alpha = .55f) else Color.White.copy(alpha = .62f)),
            .28f to Color.Transparent), size = size)
    }
}

/** A card of glass over the wallpaper (glass look only; otherwise nothing). */
fun Modifier.glassCard(shape: Shape, style: GlassStyle = GlassStyle.Card): Modifier = composed {
    if (!glassOn) this else this.liquidGlass(listOf(LocalGlassWallpaper.current), shape, style)
}

/** The colour of a card's own fill: none in the glass look (the glass is the fill). */
@androidx.compose.runtime.Composable
fun glassFill(c: Color): Color = if (glassOn) Color.Transparent else c
