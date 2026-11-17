package com.yadavard.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.SettingsVoice
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner

/**
 * Lets Yadimo be the phone's digital assistant: the thing that opens when you long-press the power button, swipe from a
 * corner or say the assistant's name, depending on the phone. Android only lets the person choose it in the system
 * settings, so the app declares the service and opens that screen; the phone's maker can still keep its own assistant
 * (some do), in which case nothing can be done from here.
 */
object DefaultAssistant {
    /** True or false when the phone tells us which assistant is chosen; null when it does not say. */
    fun isDefault(context: Context): Boolean? = runCatching {
        val chosen = Settings.Secure.getString(context.contentResolver, "assistant")
            ?: Settings.Secure.getString(context.contentResolver, "voice_interaction_service")
        chosen?.let { it.startsWith(context.packageName + "/") }
    }.getOrNull()

    /** Opens the system screen where the digital assistant is chosen. */
    fun openSettings(context: Context): Boolean {
        val tries = listOf(Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, Settings.ACTION_SETTINGS)
        for (action in tries) {
            if (runCatching { context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return true
        }
        return false
    }
}

/** The service the system binds to while Yadimo is the chosen assistant. It has nothing to do itself. */
class YadimoVoiceService : VoiceInteractionService()

class YadimoVoiceSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = YadimoVoiceSession(this)
}

/** The assistant gesture was used: open the small recorder, the same one the voice widget opens. */
class YadimoVoiceSession(private val app: Context) : VoiceInteractionSession(app) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        val intent = Intent(app, AssistantActivity::class.java)
        val ok = runCatching { startAssistantActivity(intent) }.isSuccess
        if (!ok) runCatching { app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

/** Settings card: make Yadimo the phone's assistant. */
@Composable
fun DefaultAssistantCard() {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    // Coming back from the system screen: look again at what was chosen.
    val owner = context as? LifecycleOwner
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) tick++ }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }
    val chosen = remember(tick) { DefaultAssistant.isDefault(context) }
    SettingsCard(t("دستیار صوتی گوشی", "Phone's voice assistant"), Icons.Rounded.SettingsVoice,
        summary = when (chosen) {
            true -> t("یادیمو دستیار گوشی است", "Yadimo is the phone's assistant")
            else -> t("با دکمهٔ پاور یا حرکت دستیار، یادیمو باز شود", "Open Yadimo with the power button or assistant gesture")
        }, collapsible = true) {
        Text(t("اگر یادیمو را دستیار گوشی کنی، همان کاری که الان دستیار گوشی (مثلاً شیائومی) را صدا می‌زند (نگه داشتن دکمهٔ پاور، کشیدن از گوشهٔ صفحه…) نوار ضبط یادیمو را باز می‌کند و بدون باز کردن برنامه یادآوری می‌سازی.",
            "Make Yadimo the phone's assistant and whatever calls it now (holding the power button, swiping from a corner…) opens the Yadimo recorder, so you can make a reminder without opening the app."),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(when (chosen) {
            true -> t("✅ الان یادیمو انتخاب شده است.", "✅ Yadimo is chosen now.")
            false -> t("الان دستیار دیگری انتخاب شده است.", "Another assistant is chosen now.")
            null -> t("این گوشی نمی‌گوید کدام دستیار انتخاب شده؛ بعد از انتخاب امتحانش کن.", "This phone does not say which assistant is chosen; try it after choosing.")
        }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        Button(onClick = {
            if (!DefaultAssistant.openSettings(context)) android.widget.Toast.makeText(context,
                t("صفحهٔ تنظیمات باز نشد؛ در تنظیمات گوشی «برنامه‌های پیش‌فرض ← دستیار دیجیتال» را پیدا کن.", "Couldn't open it; find Default apps → Digital assistant in the phone's settings."),
                android.widget.Toast.LENGTH_LONG).show()
        }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.Mic, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
            Text(t("انتخاب یادیمو به‌عنوان دستیار", "Choose Yadimo as the assistant"))
        }
        Text(t("در صفحه‌ای که باز می‌شود «دستیار دیجیتال» (Digital assistant app) را بزن و یادیمو را انتخاب کن. بعضی گوشی‌ها (به‌خصوص شیائومی و هوآوی) اجازه نمی‌دهند دستیار خودشان عوض شود؛ آن‌وقت این گزینه کاری نمی‌کند و با ویجت صدا یا میان‌بر برنامه کار می‌کنی.",
            "On the screen that opens, tap “Digital assistant app” and pick Yadimo. Some phones (notably Xiaomi and Huawei) do not let their own assistant be replaced; then this does nothing and you use the voice widget or the app shortcut."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
