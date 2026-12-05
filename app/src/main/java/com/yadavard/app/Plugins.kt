@file:OptIn(ExperimentalMaterial3Api::class)

package com.yadavard.app

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.ColumnScope
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.StickyNote2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** The optional features of the app. Each one can be switched on or off in Tools (its settings are inside it); its data is never deleted by that. */
enum class Plugin { NOTES, STATS, FINANCE, GROUPS, RELATIONS, MEDS, SCREEN, PLACES, GAME }

/**
 * Which features are on. Only notes start on (a new install is small and quiet); a phone that already used the
 * game or Yadimo keeps it on. Switching a feature off hides it, stops its background work and takes it out of the
 * assistant's instructions (so the assistant is faster and cheaper), but keeps everything it saved.
 */
object Plugins {
    /** Changes whenever a feature is switched, so screens read their state again. */
    var tick by mutableIntStateOf(0)
        private set
    private var notes by mutableStateOf(true)
    private var game by mutableStateOf(false)
    private var loaded = false

    /** Notes and the game/Yadimo feature can be read without a context (screens, the engine). */
    val notesOn: Boolean get() = notes
    val gameOn: Boolean get() = game

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("plugins", Context.MODE_PRIVATE)

    fun ensure(context: Context) {
        if (loaded) return
        loaded = true
        val p = prefs(context)
        notes = p.getBoolean("notes", true)
        if (!p.contains("game")) {
            // an existing phone keeps what it uses; a new install starts without the game
            val used = context.applicationContext.getSharedPreferences("game", Context.MODE_PRIVATE).all.isNotEmpty() || Prefs.mascotEnabled(context)
            p.edit().putBoolean("game", used).apply()
        }
        game = p.getBoolean("game", false)
    }

    fun enabled(context: Context, plugin: Plugin): Boolean {
        ensure(context)
        return when (plugin) {
            Plugin.NOTES -> notes
            Plugin.STATS -> prefs(context).getBoolean("stats", true)
            Plugin.FINANCE -> Finance.enabled(context)
            Plugin.GROUPS -> Groups.enabled(context)
            Plugin.RELATIONS -> Relations.enabled(context)
            Plugin.MEDS -> Meds.enabled(context)
            Plugin.SCREEN -> ScreenTime.enabled(context)
            Plugin.PLACES -> Places.enabled(context)
            Plugin.GAME -> game
        }
    }

    fun setEnabled(context: Context, plugin: Plugin, on: Boolean) {
        ensure(context)
        when (plugin) {
            Plugin.NOTES -> { notes = on; prefs(context).edit().putBoolean("notes", on).apply() }
            Plugin.STATS -> prefs(context).edit().putBoolean("stats", on).apply()
            Plugin.FINANCE -> Finance.setEnabled(context, on)
            Plugin.GROUPS -> Groups.setEnabled(context, on)
            Plugin.RELATIONS -> Relations.setEnabled(context, on)
            Plugin.MEDS -> Meds.setEnabled(context, on)
            Plugin.SCREEN -> ScreenTime.setEnabled(context, on)
            Plugin.PLACES -> Places.setEnabled(context, on)
            Plugin.GAME -> {
                game = on; prefs(context).edit().putBoolean("game", on).apply()
                YadimoTalk.schedule(context)
                if (on) kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { runCatching { Game.refresh(context.applicationContext) } }
            }
        }
        tick++
    }

    /** Screens read the features again (e.g. the experimental ones were shown or hidden). */
    fun refresh() { tick++ }
}

@Composable
fun rememberPluginOn(plugin: Plugin): Boolean {
    val context = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val read = Plugins.tick
    return remember(Plugins.tick) { Plugins.enabled(context, plugin) }
}

@Composable
private fun SwitchRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(on, onChange)
    }
}

/** Money categories: the ones the user made, with a way to add and remove them (the built-in ones stay). */
@Composable
fun FinanceCategoriesEditor() {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf<Boolean?>(null) }
    var editing by remember { mutableStateOf<FCat?>(null) }
    @Suppress("UNUSED_VARIABLE") val read = tick
    val mine = remember(tick) { Finance.customCategories(context) }
    val builtIn = remember(tick) { Finance.defaults(context) }
    @Composable
    fun row(c: FCat, own: Boolean) {
        val hidden = !own && Finance.isHidden(context, c.key)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(c.emoji + "  " + Finance.name(c) + if (c.income) t("  (درآمد)", "  (income)") else "", Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = if (hidden) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .5f) else MaterialTheme.colorScheme.onSurface)
            IconButton(onClick = { editing = c }) { Icon(Icons.Rounded.Edit, t("ویرایش", "Edit"), Modifier.size(18.dp)) }
            if (own) IconButton(onClick = { Finance.removeCategory(context, c.key); tick++ }) { Icon(Icons.Rounded.Close, t("حذف", "Remove"), Modifier.size(18.dp)) }
            else if (Finance.canHide(c.key)) IconButton(onClick = { Finance.setHidden(context, c.key, !hidden); tick++ }) {
                Icon(if (hidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (hidden) t("نشان دادن", "Show") else t("پنهان کردن", "Hide"), Modifier.size(18.dp))
            }
        }
    }
    Text(t("دسته‌های پیش‌فرض", "Built-in categories"), style = MaterialTheme.typography.labelLarge)
    Text(t("اسم و شکلک هر دسته را عوض کن یا پنهانش کن؛ ثبت‌های قبلی سر جایشان می‌مانند.", "Rename, change the emoji or hide any of them; earlier entries stay."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    builtIn.forEach { row(it, own = false) }
    HorizontalDivider()
    Text(t("دسته‌های خودت", "Your categories"), style = MaterialTheme.typography.labelLarge)
    if (mine.isEmpty()) Text(t("هنوز دسته‌ای نساخته‌ای؛ دستیار وقتی لازم باشد خودش می‌سازد (مثلاً «کافه»).", "None yet; the assistant makes one when needed (e.g. “Cafe”)."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    mine.forEach { row(it, own = true) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { adding = false }) { Text(t("+ دستهٔ خرج", "+ Expense category")) }
        OutlinedButton(onClick = { adding = true }) { Text(t("+ دستهٔ درآمد", "+ Income category")) }
    }
    Text(t("حذف یک دسته، ثبت‌های قبلی آن را پاک نمی‌کند؛ با همان اسم دیده می‌شوند.", "Removing a category keeps its earlier entries; they show under the same name."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    adding?.let { income ->
        var name by remember { mutableStateOf("") }
        var emoji by remember { mutableStateOf("📌") }
        AlertDialog(onDismissRequest = { adding = null }, title = { Text(if (income) t("دستهٔ درآمد", "Income category") else t("دستهٔ خرج", "Expense category")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(name, { name = it.take(30) }, singleLine = true, label = { Text(t("اسم دسته", "Name")) }, shape = RoundedCornerShape(14.dp))
                    OutlinedTextField(emoji, { emoji = it.take(4) }, singleLine = true, label = { Text(t("شکلک", "Emoji")) }, shape = RoundedCornerShape(14.dp))
                }
            },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { Finance.addCategory(context, name, emoji, income); adding = null; tick++ }) { Text(t("ساختن", "Create")) } },
            dismissButton = { TextButton(onClick = { adding = null }) { Text(t("انصراف", "Cancel")) } })
    }
    editing?.let { c ->
        val builtInKey = builtIn.any { it.key == c.key }
        var name by remember(c.key) { mutableStateOf(Finance.name(c)) }
        var emoji by remember(c.key) { mutableStateOf(c.emoji) }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text(t("ویرایش دسته", "Edit category")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(name, { name = it.take(30) }, singleLine = true, label = { Text(t("اسم دسته", "Name")) }, shape = RoundedCornerShape(14.dp))
                    OutlinedTextField(emoji, { emoji = it.take(4) }, singleLine = true, label = { Text(t("شکلک", "Emoji")) }, shape = RoundedCornerShape(14.dp))
                    if (builtInKey && Finance.isEdited(context, c.key)) TextButton(onClick = { Finance.resetCategory(context, c.key); editing = null; tick++ }) {
                        Text(t("برگرداندن به حالت اول", "Back to the original"))
                    }
                }
            },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { Finance.editCategory(context, c.key, name, emoji); editing = null; tick++ }) { Text(t("ذخیره", "Save")) } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(t("انصراف", "Cancel")) } })
    }
}

/** A feature's own settings, opened from the gear inside the feature (not from the main settings). */
@Composable
fun PluginSettingsDialog(title: String, plugin: Plugin, onDismiss: () -> Unit, onTurnedOff: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(t("تنظیمات $title", "$title settings")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                content()
                HorizontalDivider()
                // switching the feature off from inside it (its data stays; it can be switched on again in Tools)
                if (!confirm) TextButton(onClick = { confirm = true }) {
                    Text(t("خاموش کردن این قابلیت", "Turn this feature off"), color = MaterialTheme.colorScheme.error)
                } else {
                    Text(t("خاموش شود؟ اطلاعاتش پاک نمی‌شود و هر وقت بخواهی از «ابزارها» دوباره روشنش می‌کنی.",
                        "Turn it off? Its data stays, and you can switch it on again in Tools."), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { Plugins.setEnabled(context, plugin, false); onDismiss(); onTurnedOff() }) {
                            Text(t("خاموش کن", "Turn off"), color = MaterialTheme.colorScheme.error)
                        }
                        TextButton(onClick = { confirm = false }) { Text(t("نه", "No")) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("بستن", "Close")) } })
}
