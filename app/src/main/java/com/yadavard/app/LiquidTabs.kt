package com.yadavard.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.offset
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

class LiquidTab(val icon: ImageVector, val label: String, val badge: Boolean = false)

/**
 * iOS 26's tab bar: a capsule of glass over the screen, and a drop of clear glass on the chosen tab. Press and the
 * drop swells; drag along the bar and it follows the finger, stretching with the speed, magnifying the icons under it;
 * let go and it settles on the nearest tab.
 */
@Composable
fun LiquidTabBar(tabs: List<LiquidTab>, selected: Int, onSelect: (Int) -> Unit, screen: GlassSource, modifier: Modifier = Modifier) {
    val bar = rememberGlassSource()
    val scope = rememberCoroutineScope()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    val pos = remember { Animatable(selected.toFloat()) }
    val press = remember { Animatable(0f) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(selected) { if (!dragging) pos.animateTo(selected.toFloat(), spring(.62f, 380f)) }
    val capsule = RoundedCornerShape(50)
    val scheme = MaterialTheme.colorScheme

    BoxWithConstraints(modifier.height(68.dp)) {
        val inner = 4.dp
        val tabW: Dp = (maxWidth - inner * 2) / tabs.size
        val tabPx = with(density) { tabW.toPx() }
        val innerPx = with(density) { inner.toPx() }
        fun indexAt(x: Float): Float {
            val raw = ((x - innerPx) / tabPx - .5f).coerceIn(0f, tabs.size - 1f)
            return if (rtl) tabs.size - 1f - raw else raw
        }
        // the bar itself (recorded, so the drop can bend its icons)
        Row(Modifier.fillMaxSize().glassSource(bar).liquidGlass(listOf(screen), capsule, GlassStyle.Bar).padding(horizontal = inner),
            verticalAlignment = Alignment.CenterVertically) {
            tabs.forEachIndexed { i, tab ->
                val on = i == selected
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    BadgedBox(badge = { if (tab.badge) Badge() }) {
                        Icon(tab.icon, null, tint = if (on) scheme.primary else scheme.onSurface.copy(alpha = .82f), modifier = Modifier.size(25.dp))
                    }
                    Text(tab.label, fontSize = 11.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1,
                        color = if (on) scheme.primary else scheme.onSurface.copy(alpha = .82f))
                }
            }
        }
        // the drop
        val v = pos.value
        val stretch = (abs(pos.velocity) * .05f).coerceAtMost(.35f)
        val swell = 1f + .22f * press.value
        Box(Modifier
            .offset { IntOffset((innerPx + (if (rtl) tabs.size - 1 - v else v) * tabPx).roundToInt(), 0) }
            .width(tabW).fillMaxHeight().padding(vertical = 5.dp)
            .liquidGlass(listOf(screen, bar), capsule, if (press.value > .3f) GlassStyle.Lens else GlassStyle.Lens.copy(bend = 12f, dispersion = .4f, shadow = 0.dp),
                scaleX = { swell * (1f + stretch) }, scaleY = { swell * (1f - stretch * .45f) },
                tint = if (press.value > .3f) null else scheme.primary.copy(alpha = .13f)))
        // touch: tap a tab, or press and slide
        Box(Modifier.matchParentSize().pointerInput(tabs.size, rtl, tabPx) {
            awaitEachGesture {
                val down = awaitFirstDown()
                dragging = true
                var x = down.position.x
                scope.launch { press.animateTo(1f, spring(.6f, 500f)) }
                scope.launch { pos.animateTo(indexAt(x), spring(.7f, 600f)) }
                while (true) {
                    val e = awaitPointerEvent()
                    val c = e.changes.firstOrNull() ?: break
                    if (!c.pressed) break
                    x += c.positionChange().x
                    c.consume()
                    scope.launch { pos.snapTo(indexAt(x)) }
                }
                val target = indexAt(x).roundToInt()
                dragging = false
                scope.launch { press.animateTo(0f, spring(.55f, 300f)) }
                scope.launch { pos.animateTo(target.toFloat(), spring(.58f, 360f)) }
                if (target != selected) onSelect(target)
            }
        })
    }
}

/** A round glass button (iOS 26's toolbar buttons); [prominent] tints it with the accent colour. */
@Composable
fun GlassOrb(icon: ImageVector, label: String, onClick: () -> Unit, source: GlassSource?, size: Dp = 56.dp, prominent: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val press = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(Modifier.size(size)
        .liquidGlass(listOf(source), CircleShape, GlassStyle.Orb, scaleX = { 1f + .12f * press.value },
            tint = if (prominent) scheme.primary.copy(alpha = .78f) else null)
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown()
                scope.launch { press.animateTo(1f, spring(.6f, 600f)) }
                do { val e = awaitPointerEvent() } while (e.changes.any { it.pressed })
                scope.launch { press.animateTo(0f, spring(.5f, 300f)) }
            }
        }
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = if (prominent) Color.White else scheme.onSurface, modifier = Modifier.size(size * .44f))
    }
}

/** A glass pill for filters. */
@Composable
fun GlassPill(selected: Boolean, label: String, onClick: () -> Unit, icon: ImageVector? = null, iconTint: Color? = null) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(50)
    Row(Modifier.height(36.dp)
        .liquidGlass(listOf(LocalGlassWallpaper.current), shape, GlassStyle.Orb.copy(shadow = 4.dp, bevel = 12f, bend = 14f),
            tint = if (selected) scheme.primary.copy(alpha = .85f) else null)
        .clickable(onClick = onClick).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, Modifier.size(16.dp), tint = if (selected) Color.White else iconTint ?: scheme.onSurface); Spacer(Modifier.width(6.dp)) }
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (selected) Color.White else scheme.onSurface)
    }
}

