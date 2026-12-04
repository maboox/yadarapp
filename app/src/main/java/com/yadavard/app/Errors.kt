package com.yadavard.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Turns technical failures into a plain sentence in the user's language ("the internet is not connected", "the voice was
 * too long") and keeps the original error (class, code, server text) as details that can be opened and copied.
 */
object Errors {
    /** [message]: what happened, in plain words; [detail]: the original error, for support. */
    data class Info(val message: String, val detail: String)

    /** A failure waiting to be shown in a dialog (for places that used a short toast). */
    val shown = MutableStateFlow<Info?>(null)

    private fun isPersian(text: String) = text.any { it in '؀'..'ۿ' }

    /** The whole chain of an exception as text: class, message and causes. */
    private fun raw(e: Throwable): String = buildString {
        var c: Throwable? = e
        var depth = 0
        while (c != null && depth < 4) {
            if (depth > 0) append("\n← ")
            append(c.javaClass.simpleName)
            c.message?.takeIf { it.isNotBlank() }?.let { append(": ").append(it.take(400)) }
            c = c.cause; depth++
        }
    }

    /** A plain explanation of [e]. [action] says what was being done ("Could not transcribe"), put first. */
    fun explain(e: Throwable, action: String? = null): Info {
        val detail = raw(e)
        val reason = when {
            e is NoBalanceException -> t("توکن‌هایت تمام شده؛ از «پروفایل ← ⚙️ تنظیمات ← حساب کاربری» شارژ کن.", "You are out of tokens; top up in Settings → Account.")
            e is LoggedOutException -> e.message ?: t("دوباره وارد حسابت شو.", "Please sign in again.")
            else -> reasonOf(detail) ?: e.message?.lineSequence()?.firstOrNull()?.takeIf { isPersian(it) }
                ?: t("یک خطای پیش‌بینی‌نشده پیش آمد. اگر تکرار شد، «جزئیات» را برای پشتیبانی بفرست.", "Something unexpected went wrong. If it happens again, send the details to support.")
        }
        return Info(listOfNotNull(action?.trim()?.trimEnd('.', '،'), reason).joinToString(t("؛ ", ": ")), detail)
    }

    /** The same for an error that was kept only as text (e.g. the last cloud sync error). */
    fun explainText(text: String, action: String? = null): Info {
        val reason = reasonOf(text) ?: text.lineSequence().firstOrNull()?.takeIf { isPersian(it) }
            ?: t("یک خطای پیش‌بینی‌نشده پیش آمد.", "Something unexpected went wrong.")
        return Info(listOfNotNull(action?.trim()?.trimEnd('.', '،'), reason).joinToString(t("؛ ", ": ")), text)
    }

    /** What a technical message means, in plain words; null when it is not one of the known kinds. */
    private fun reasonOf(text: String): String? {
        val s = text.lowercase()
        val code = Regex("\\((\\d{3})\\)|\\b(\\d{3})\\b(?=\\)|:)").find(text)?.let { m -> (m.groupValues[1].ifEmpty { m.groupValues[2] }).toIntOrNull() }
        return when {
            "unknownhost" in s || "unable to resolve host" in s -> t("اینترنت وصل نیست یا نشانی سرور پیدا نشد. اینترنت را بررسی کن.", "No internet, or the server address was not found.")
            "sockettimeout" in s || "timeout" in s || "timed out" in s -> t("سرور خیلی دیر جواب داد. اینترنت ضعیف است یا سرور شلوغ است؛ کمی بعد دوباره امتحان کن.", "The server answered too slowly; try again in a moment.")
            "connectexception" in s || "failed to connect" in s || "connection refused" in s || "econnrefused" in s ->
                t("به سرور وصل نشد. اینترنت یا VPN را بررسی کن.", "Could not connect to the server. Check the internet or VPN.")
            "ssl" in s || "certificate" in s || "handshake" in s -> t("ارتباط امن برقرار نشد (معمولاً به‌خاطر VPN، پروکسی یا ساعت نادرست گوشی).", "A secure connection failed (often a VPN, proxy or a wrong phone clock).")
            "connection reset" in s || "unexpected end of stream" in s || "broken pipe" in s -> t("ارتباط وسط کار قطع شد. دوباره امتحان کن.", "The connection dropped. Try again.")
            "microphone" in s || "audiorecord" in s -> t("میکروفون در دسترس نیست؛ شاید برنامهٔ دیگری از آن استفاده می‌کند.", "The microphone is not available; another app may be using it.")
            "jsonexception" in s || "not a json" in s || "value <" in s -> t("پاسخ سرور قابل خواندن نبود.", "The server's answer could not be read.")
            "no space" in s || "enospc" in s -> t("حافظهٔ گوشی پر است.", "The phone's storage is full.")
            "permission" in s || "securityexception" in s -> t("اجازهٔ لازم داده نشده است.", "A needed permission is missing.")
            code == 400 -> t("درخواست قابل پردازش نبود (۴۰۰).", "The request could not be processed (400).")
            code == 401 -> t("نشست حسابت تمام شده؛ دوباره وارد شو.", "Your session ended; sign in again.")
            code == 402 -> t("توکن کافی نداری.", "Not enough tokens.")
            code == 403 -> t("اجازهٔ این کار را نداری.", "You are not allowed to do this.")
            code == 404 -> t("سرور این قابلیت را نمی‌شناسد؛ شاید سرور هنوز به‌روز نشده.", "The server does not know this feature; it may not be updated yet.")
            code == 408 || code == 504 -> t("زمان پاسخ سرور تمام شد؛ دوباره امتحان کن.", "The server timed out; try again.")
            code == 413 -> t("فایل یا صدا خیلی بزرگ است؛ کوتاه‌ترش کن.", "The file or recording is too large; make it shorter.")
            code == 429 -> t("درخواست‌ها زیاد شد؛ یک دقیقه صبر کن و دوباره امتحان کن.", "Too many requests; wait a minute and try again.")
            code != null && code in 500..599 -> t("سرور به مشکل خورده ($code)؛ کمی بعد دوباره امتحان کن.", "The server had a problem ($code); try again later.")
            else -> null
        }
    }

    /** Shows [e] in a dialog (instead of a toast) with its details. */
    fun show(e: Throwable, action: String? = null) { shown.value = explain(e, action) }
    fun show(info: Info) { shown.value = info }

    fun copy(context: Context, text: String) {
        runCatching {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("error", text))
            Toast.makeText(context, t("کپی شد", "Copied"), Toast.LENGTH_SHORT).show()
        }
    }
}

/** The message, and under it "Details" which opens the original error (selectable, with Copy). */
@Composable
fun ErrorBlock(info: Errors.Info, color: Color = MaterialTheme.colorScheme.error) {
    val context = LocalContext.current
    var open by remember(info) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(info.message, style = MaterialTheme.typography.bodySmall, color = color)
        if (info.detail.isNotBlank() && info.detail != info.message) Row {
            TextButton(onClick = { open = !open }) { Text(if (open) t("بستن جزئیات", "Hide details") else t("جزئیات", "Details")) }
            if (open) TextButton(onClick = { Errors.copy(context, info.detail) }) { Text(t("کپی", "Copy")) }
        }
        if (open) SelectionContainer {
            Text(info.detail, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()))
        }
    }
}

/** Shows the failures sent with [Errors.show]. Put once at the top of a screen tree. */
@Composable
fun ErrorDialogHost() {
    val info by Errors.shown.collectAsState()
    val i = info ?: return
    AlertDialog(onDismissRequest = { Errors.shown.value = null }, title = { Text(t("مشکلی پیش آمد", "Something went wrong")) },
        text = { ErrorBlock(i, MaterialTheme.colorScheme.onSurface) },
        confirmButton = { TextButton(onClick = { Errors.shown.value = null }) { Text(t("باشه", "OK")) } })
}
