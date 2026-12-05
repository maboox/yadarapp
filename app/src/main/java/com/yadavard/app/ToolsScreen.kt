package com.yadavard.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One feature on the tools tab: its name, icon, what is waiting in it and where it opens. */
private class Tool(val plugin: Plugin, val title: String, val icon: ImageVector, val note: String)

/**
 * The tools tab: a tile for every feature that is on (notes, money, medicine, people, screen time, groups), each with what
 * waits in it; the features that are off are listed under it to switch on.
 */
@Composable
fun ToolsScreen(padding: PaddingValues, now: Long, onOpen: (Plugin) -> Unit) {
    val context = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val read = Plugins.tick
    val tools = listOf(
        Tool(Plugin.NOTES, t("یادداشت", "Notes"), Icons.Rounded.StickyNote2, t("فهرست و چک‌لیست", "Lists and checklists")),
        Tool(Plugin.FINANCE, t("دخل و خرج", "Money"), Icons.Rounded.AccountBalanceWallet, t("گزارش ماهانه", "Monthly report")),
        Tool(Plugin.MEDS, t("دارو و سلامت", "Medicine"), Icons.Rounded.Medication, t("نوبت‌ها و موجودی", "Doses and stock")),
        Tool(Plugin.RELATIONS, t("ارتباطات", "People"), Icons.Rounded.People, t("خبر گرفتن از آدم‌ها", "Keeping in touch")),
        Tool(Plugin.SCREEN, t("زمان صفحه", "Screen time"), Icons.Rounded.HourglassBottom, t("سقف برنامه‌ها", "App limits")),
        Tool(Plugin.GROUPS, t("گروه‌ها", "Groups"), Icons.Rounded.Groups, t("یادآوری مشترک", "Shared reminders")),
        Tool(Plugin.PLACES, t("یادآور مکانی", "Places"), Icons.Rounded.Place, t("آزمایشی", "Experimental")),
        Tool(Plugin.GAME, t("یادیمو و بازی", "Yadimo & game"), Icons.Rounded.Face, t("سطح، مأموریت، کمد", "Levels, missions, wardrobe")),
    ).filter { it.plugin != Plugin.PLACES || Places.labs(context) }
    val on = tools.filter { Plugins.enabled(context, it.plugin) }
    val off = tools - on.toSet()
    // what waits in each: doses due and low stock, late people, group invites, today's spending
    val counts by produceState(emptyMap<Plugin, String>(), Meds.tick, Relations.tick, Finance.tick, now / 60_000L) {
        value = withContext(Dispatchers.IO) {
            buildMap {
                if (Meds.enabled(context)) Meds.attention(context).takeIf { it > 0 }?.let { put(Plugin.MEDS, n(it)) }
                if (Relations.enabled(context)) Relations.lateCount(context).takeIf { it > 0 }?.let { put(Plugin.RELATIONS, n(it)) }
                if (Finance.enabled(context)) {
                    val zone = ZoneId.systemDefault()
                    val from = Dates.startOfDay(LocalDate.now(zone), zone)
                    Finance.sum(Finance.all(context, from, from + 86_400_000L), false).takeIf { it > 0 }
                        ?.let { put(Plugin.FINANCE, Money.format(it, AppDisplay.language == AppLanguage.FA)) }
                }
            }
        }
    }
    val groups by Groups.state.collectAsState()
    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp, padding.calculateTopPadding() + 12.dp, 16.dp, padding.calculateBottomPadding() + 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(span = { GridItemSpan(2) }) {
            Column {
                Text(t("ابزارها", "Tools"), style = MaterialTheme.typography.headlineSmall)
                Text(t("هر چه روشن کرده‌ای اینجاست؛ پایین‌تر بقیه را روشن کن.", "Everything you turned on is here; switch on more below."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        on.forEach { tool ->
            item(key = tool.plugin.name) {
                val badge = if (tool.plugin == Plugin.GROUPS) groups.invites.size.takeIf { it > 0 }?.let { n(it) } else counts[tool.plugin]
                Surface(onClick = { onOpen(tool.plugin) }, shape = RoundedCornerShape(22.dp), color = glassFill(MaterialTheme.colorScheme.surfaceContainerLow),
                    shadowElevation = cardShadow(2.dp), border = if (glassOn) null else glassRim(), modifier = Modifier.glassCard(RoundedCornerShape(22.dp)).then(Modifier.height(124.dp))) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                                Icon(tool.icon, null, tint = MaterialTheme.colorScheme.primary)
                            }
                            Spacer(Modifier.weight(1f))
                            if (badge != null) Text(badge, style = MaterialTheme.typography.labelMedium, color = if (tool.plugin == Plugin.FINANCE) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.onError, modifier = Modifier.clip(CircleShape)
                                .background(if (tool.plugin == Plugin.FINANCE) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.error)
                                .padding(horizontal = 8.dp, vertical = 2.dp))
                        }
                        Column {
                            Text(tool.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(tool.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (off.isNotEmpty()) {
            item(span = { GridItemSpan(2) }) { SectionHeader(t("روشن کردن قابلیت‌ها", "Turn on features"), off.size, MaterialTheme.colorScheme.onSurfaceVariant) }
            off.forEach { tool ->
                item(key = "off" + tool.plugin.name, span = { GridItemSpan(2) }) {
                    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Row(Modifier.fillMaxWidth().clickable { Plugins.setEnabled(context, tool.plugin, true) }.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(tool.icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(tool.title, style = MaterialTheme.typography.bodyLarge)
                                Text(tool.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(false, { Plugins.setEnabled(context, tool.plugin, it) })
                        }
                    }
                }
            }
        }
        item(span = { GridItemSpan(2) }) {
            Text(t("تنظیمات هر قابلیت در «من ← تنظیمات ← قابلیت‌ها» است.", "Each feature's settings are in Me → Settings → Features."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * The rest of today, under the reminders' header on the Today tab: medicine doses (with "Taken") and people due a call,
 * so one list holds everything of the day.
 */
@Composable
fun TodayExtras(now: Long, onMeds: () -> Unit, onRelations: () -> Unit) {
    val context = LocalContext.current
    val medsOn = rememberPluginOn(Plugin.MEDS)
    val relOn = rememberPluginOn(Plugin.RELATIONS)
    if (!medsOn && !relOn) return
    val slots by produceState(emptyList<MedLogic.Slot>(), Meds.tick, now / 60_000L, medsOn) {
        value = if (medsOn) withContext(Dispatchers.IO) { Meds.slotsToday(context).filter { it.state == MedLogic.State.DUE || it.state == MedLogic.State.UPCOMING } } else emptyList()
    }
    val people by produceState(emptyList<RelationsLogic.Item>(), Relations.tick, now / 3_600_000L, relOn) {
        value = if (relOn) withContext(Dispatchers.IO) { LocalDate.now().let { d -> RelationsLogic.todayList(Relations.items(context, d), d) } } else emptyList()
    }
    if (slots.isEmpty() && people.isEmpty()) return
    val zone = ZoneId.systemDefault()
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (slots.isNotEmpty()) Surface(shape = MaterialTheme.shapes.large, color = glassFill(scheme.surfaceContainerLow), shadowElevation = cardShadow(1.dp), border = if (glassOn) null else glassRim(), modifier = Modifier.glassCard(MaterialTheme.shapes.large).then(Modifier.fillMaxWidth())) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth().clickable(onClick = onMeds), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Medication, null, tint = scheme.primary, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(t("داروهای امروز", "Today's medicine"), style = MaterialTheme.typography.titleSmall, color = scheme.primary, modifier = Modifier.weight(1f))
                    Icon(Icons.Rounded.ChevronLeft, null, tint = scheme.onSurfaceVariant)
                }
                slots.take(4).forEach { s ->
                    val med = s.dose.med
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(med.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(Dates.formatTime(s.dose.at, zone, AppDisplay.language) + " • " + MedLogic.doseText(s.dose.dose, med.unitText, AppDisplay.language == AppLanguage.FA),
                                style = MaterialTheme.typography.bodySmall, color = if (s.state == MedLogic.State.DUE) scheme.primary else scheme.onSurfaceVariant)
                        }
                        if (s.state == MedLogic.State.DUE) FilledTonalButton(onClick = { Meds.take(context, med, s.dose.at, s.dose.dose) }) { Text(t("خوردم", "Taken")) }
                    }
                }
            }
        }
        if (people.isNotEmpty()) Surface(shape = MaterialTheme.shapes.large, color = glassFill(scheme.surfaceContainerLow), shadowElevation = cardShadow(1.dp), border = if (glassOn) null else glassRim(), modifier = Modifier.glassCard(MaterialTheme.shapes.large).then(Modifier.fillMaxWidth())) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth().clickable(onClick = onRelations), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.People, null, tint = scheme.primary, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(t("امروز خبر بگیر از", "Get in touch today"), style = MaterialTheme.typography.titleSmall, color = scheme.primary, modifier = Modifier.weight(1f))
                    Icon(Icons.Rounded.ChevronLeft, null, tint = scheme.onSurfaceVariant)
                }
                people.take(4).forEach { item ->
                    val late = item.status == RelationsLogic.Status.LATE
                    Row(Modifier.fillMaxWidth().clickable(onClick = onRelations).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(item.person.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (late) t("عقب‌افتاده", "late") else t("امروز", "today"), style = MaterialTheme.typography.labelMedium,
                            color = if (late) scheme.error else scheme.primary)
                    }
                }
                if (people.size > 4) Text(t("و ${n(people.size - 4)} نفر دیگر", "and ${people.size - 4} more"), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
    }
}
