package com.yadavard.app

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.farsitel.bazaar.updater.AutoUpdateState
import com.farsitel.bazaar.updater.BazaarAutoUpdater
import com.farsitel.bazaar.updater.BazaarUpdater
import com.farsitel.bazaar.updater.InstallDownloadedUpdateResult
import com.farsitel.bazaar.updater.NewVersionState

/**
 * Updates through Cafe Bazaar (BazaarUpdater SDK): asks Bazaar whether a newer version is out or already downloaded,
 * shows a small card on Home, and opens Bazaar to update or to finish installing. Also Bazaar's auto update switch.
 * Without Bazaar installed every answer is simply "nothing to do".
 */
object AppUpdate {
    var state by mutableStateOf(NewVersionState.UNKNOWN)
        private set
    var auto by mutableStateOf<AutoUpdateState?>(null)
        private set
    private var checkedAt = 0L

    private fun prefs(context: Context) = context.getSharedPreferences("app_update", Context.MODE_PRIVATE)

    /** Asks Bazaar (at most every 6 hours, unless [force]). */
    fun check(context: Context, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - checkedAt < 6 * 3_600_000L) return
        checkedAt = now
        runCatching { BazaarUpdater.getNewVersionState(context) { result -> state = result.getState() } }
        runCatching { BazaarAutoUpdater.getLastAutoUpdateState(context) { result -> auto = result.getState() } }
    }

    /** The card was closed today for this state. */
    fun hidden(context: Context): Boolean =
        prefs(context).getString("hidden", "") == "${state.name}_${java.time.LocalDate.now()}"

    fun hide(context: Context) { prefs(context).edit().putString("hidden", "${state.name}_${java.time.LocalDate.now()}").apply() }

    fun update(context: Context) {
        if (state == NewVersionState.NEW_VERSION_DOWNLOADED) {
            runCatching {
                BazaarUpdater.installDownloadedUpdate(context) { r ->
                    if (r is InstallDownloadedUpdateResult.Error) runCatching { BazaarUpdater.updateApplication(context) }
                }
            }.onFailure { runCatching { BazaarUpdater.updateApplication(context) } }
        } else runCatching { BazaarUpdater.updateApplication(context) }
    }

    fun enableAuto(context: Context) { runCatching { BazaarAutoUpdater.enableAutoUpdate(context) } }
}

/** The card on Home when Bazaar has a newer version. */
@Composable
fun UpdateCard() {
    val context = LocalContext.current
    val state = AppUpdate.state
    var closed by remember(state) { mutableStateOf(AppUpdate.hidden(context)) }
    if (closed || (state != NewVersionState.NEW_VERSION_AVAILABLE && state != NewVersionState.NEW_VERSION_DOWNLOADED)) return
    val downloaded = state == NewVersionState.NEW_VERSION_DOWNLOADED
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.SystemUpdate, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(if (downloaded) t("نسخهٔ تازه دانلود شده", "The new version is downloaded") else t("نسخهٔ تازهٔ یادیمو آمده ✨", "A new Yadimo is out ✨"),
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(if (downloaded) t("فقط نصبش مانده؛ چند ثانیه طول می‌کشد.", "Only the install is left; it takes seconds.")
                    else t("با به‌روزرسانی از بازار، قابلیت‌ها و رفع اشکال‌های تازه را داری.", "Update from Bazaar for the newest features and fixes."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Button(onClick = { AppUpdate.update(context) }) { Text(if (downloaded) t("نصب", "Install") else t("به‌روزرسانی", "Update")) }
            IconButton(onClick = { AppUpdate.hide(context); closed = true }) { Icon(Icons.Rounded.Close, t("بستن", "Close")) }
        }
    }
}

/** Settings: Bazaar's auto update and a manual check. */
@Composable
fun UpdateSettingsRow() {
    val context = LocalContext.current
    LaunchedEffect(Unit) { AppUpdate.check(context, force = true) }
    val auto = AppUpdate.auto
    val state = AppUpdate.state
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when (state) {
            NewVersionState.NEW_VERSION_AVAILABLE, NewVersionState.NEW_VERSION_DOWNLOADED ->
                FilledTonalButton(onClick = { AppUpdate.update(context) }, Modifier.fillMaxWidth()) {
                    Text(if (state == NewVersionState.NEW_VERSION_DOWNLOADED) t("نصب نسخهٔ تازه", "Install the new version") else t("به‌روزرسانی از بازار", "Update from Bazaar"))
                }
            NewVersionState.NO_NEW_VERSION -> Text(t("آخرین نسخه را داری ✓", "You have the latest version ✓"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> Unit
        }
        when (auto) {
            AutoUpdateState.DISABLED -> OutlinedButton(onClick = { AppUpdate.enableAuto(context) }, Modifier.fillMaxWidth()) {
                Text(t("روشن کردن به‌روزرسانی خودکار در بازار", "Turn on auto update in Bazaar"))
            }
            AutoUpdateState.ENABLED -> Text(t("به‌روزرسانی خودکار بازار روشن است ✓", "Bazaar auto update is on ✓"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> Unit
        }
    }
}
