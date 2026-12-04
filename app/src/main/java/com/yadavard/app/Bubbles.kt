package com.yadavard.app

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.io.File
import java.time.LocalDate

/** Small recording pill: live level, timer, Cancel and Send. Starts recording as soon as it appears. */
@Composable
fun VoiceCapture(onCancel: () -> Unit, onSend: (File) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val recorder = remember { VoiceRecorder(context) }
    var seconds by remember { mutableIntStateOf(0) }
    var level by remember { mutableFloatStateOf(0f) }
    var error by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { recorder.discard() } }
    LaunchedEffect(Unit) {
        try { recorder.start() } catch (e: Exception) {
            error = t("میکروفون در دسترس نیست", "Microphone unavailable"); return@LaunchedEffect
        }
        val started = System.currentTimeMillis()
        while (!sending && seconds < VoiceLimits.MAX_SECONDS) {
            delay(80)
            level = recorder.level
            seconds = ((System.currentTimeMillis() - started) / 1000).toInt()
        }
        if (!sending) {
            sending = true
            android.widget.Toast.makeText(context, t("به سقف ۵ دقیقه رسید و فرستاده شد؛ بقیه را در یک پیام دیگر بگو.",
                "Reached the 5-minute limit and was sent; say the rest in another message."), android.widget.Toast.LENGTH_LONG).show()
            recorder.stop()?.let(onSend) ?: onCancel()
        }
    }
    // Yadimo flies up from behind the pill and sits on its edge; the pill is drawn after it, so it covers Yadimo's
    // feet. It floats above the pill without taking room, so neither Yadimo nor its bubble moves anything else.
    val yadimo = rememberYadimoEnabled()
    Box(modifier) {
        if (yadimo) Box(Modifier.align(Alignment.TopCenter).floatAboveCenter(overlap = 30.dp)) { YadimoGreeting() }
        RecordPill(seconds, level, error.ifBlank { VoiceLimits.warning(seconds) }, warningOnly = error.isBlank(),
            onCancel = { recorder.discard(); onCancel() },
            onSend = { if (!sending) { sending = true; val f = recorder.stop(); if (f != null) onSend(f) else onCancel() } })
    }
}

/** The pill itself (timer, level, Cancel, Send); used in the app and in the floating recorder. */
@Composable
fun RecordPill(seconds: Int, level: Float, error: String, onCancel: () -> Unit, onSend: () -> Unit, modifier: Modifier = Modifier, warningOnly: Boolean = false) {
    val scale by animateFloatAsState(1f + level * 0.7f, label = "level")
    val scheme = MaterialTheme.colorScheme
    Surface(modifier, shape = RoundedCornerShape(40.dp), color = scheme.surfaceContainerHigh, shadowElevation = 10.dp) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton(onClick = onCancel, modifier = Modifier.size(52.dp)) {
                Icon(Icons.Rounded.Close, t("لغو", "Cancel"))
            }
            Spacer(Modifier.width(12.dp))
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(34.dp).scale(scale).clip(CircleShape).background(scheme.error.copy(alpha = 0.25f)))
                Box(Modifier.size(14.dp).clip(CircleShape).background(scheme.error))
            }
            Spacer(Modifier.width(6.dp))
            Column {
                Text(if (error.isNotBlank() && !warningOnly) error else n("%d:%02d".format(seconds / 60, seconds % 60)),
                    style = MaterialTheme.typography.titleMedium, color = if (error.isNotBlank() && !warningOnly) scheme.error else scheme.onSurface)
                // the last minute of the five: how much is left
                if (warningOnly && error.isNotBlank()) Text(error, style = MaterialTheme.typography.labelSmall, color = scheme.error)
            }
            Spacer(Modifier.width(12.dp))
            FilledIconButton(onClick = onSend, enabled = error.isBlank() || warningOnly, modifier = Modifier.size(52.dp)) {
                Icon(Icons.AutoMirrored.Rounded.Send, t("ارسال", "Send"))
            }
        }
    }
}

/**
 * The assistant's floating bubbles: what was heard, progress, the reply, and one bubble per proposed
 * action with Edit / Confirm. Actions that are left alone are applied after a short countdown.
 */
@Composable
fun AssistantBubbles(state: AssistantSession.State, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    if (state.stage == AssistantSession.Stage.IDLE) return
    // Yadimo joins in the app and on the assistant screen; the floating overlay keeps the plain look.
    val yadimo = rememberYadimoEnabled() && state.host != BubbleHost.OVERLAY
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (state.stage) {
            AssistantSession.Stage.TRANSCRIBING -> StatusBubble(t("دارم صدایت را به متن تبدیل می‌کنم…", "Turning your voice into text…"), busy = true, yadimo = yadimo)
            AssistantSession.Stage.THINKING -> {
                if (state.heard.isNotBlank()) UserBubble(state.heard)
                StatusBubble(t("دارم فکر می‌کنم…", "Thinking…"), busy = true, yadimo = yadimo)
            }
            AssistantSession.Stage.RESULT -> {
                if (state.heard.isNotBlank()) UserBubble(state.heard)
                if (state.reply.isNotBlank()) ReplyBubble(state.reply, closable = state.actions.isEmpty(), yadimo = yadimo)
                if (state.shown.isNotEmpty()) ShownBubbles(state.shown)
                if (state.asking) AnswerBubble(state)
                if (state.actions.isNotEmpty()) ActionBubbles(state.actions)
            }
            AssistantSession.Stage.DONE -> {
                StatusBubble(state.message, busy = false, icon = Icons.Rounded.CheckCircle)
                if (state.undo.isNotEmpty()) BubbleSurface {
                    TextButton(onClick = { AssistantSession.undoMoney(context) }) { Text(t("برگرداندن", "Undo")) }
                }
            }
            AssistantSession.Stage.ERROR -> ErrorBubble(state)
            AssistantSession.Stage.IDLE -> Unit
        }
    }
}

@Composable
private fun BubbleSurface(color: Color = MaterialTheme.colorScheme.surfaceContainerHigh, content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp), color = color, shadowElevation = 8.dp, modifier = Modifier.fillMaxWidth(), content = content)
}

@Composable
private fun StatusBubble(text: String, busy: Boolean, icon: ImageVector = Icons.Rounded.AutoAwesome, yadimo: Boolean = false) {
    BubbleSurface {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (busy) { if (yadimo) YadimoView(YadimoMood.THINK, size = 46.dp, tappable = false) else CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.5.dp) }
            else Icon(icon, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = { AssistantSession.dismiss() }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Rounded.Close, t("بستن", "Close"), Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun UserBubble(text: String) {
    Row(Modifier.fillMaxWidth()) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primary, shadowElevation = 6.dp,
            modifier = Modifier.widthIn(max = 320.dp)) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Mic, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(6.dp))
                Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimary, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ReplyBubble(text: String, closable: Boolean, yadimo: Boolean = false) {
    BubbleSurface(MaterialTheme.colorScheme.primaryContainer) {
        Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.Top) {
            val mascotOn = yadimo
            if (mascotOn) YadimoView(YadimoMood.TALK, size = 44.dp, tappable = false)
            else Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp).padding(top = 2.dp))
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.weight(1f).padding(top = if (mascotOn) 4.dp else 0.dp))
            if (closable) IconButton(onClick = { AssistantSession.dismiss() }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Rounded.Close, t("بستن", "Close"), Modifier.size(16.dp))
            }
        }
    }
}

/** The assistant asked something: tap a suggested answer, or answer by voice. The conversation continues. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnswerBubble(state: AssistantSession.State) {
    val context = LocalContext.current
    var recording by remember { mutableStateOf(false) }
    if (recording) {
        VoiceCapture(onCancel = { recording = false },
            onSend = { file -> recording = false; AssistantSession.startAudio(context, file, state.host) },
            modifier = Modifier.fillMaxWidth())
        return
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.choices.forEach { choice ->
            Surface(onClick = { AssistantSession.startText(context, choice, state.host) }, shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.secondaryContainer, shadowElevation = 4.dp) {
                Text(choice, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp))
            }
        }
        Surface(onClick = {
            if (state.host == BubbleHost.OVERLAY) {
                // The floating bubbles cannot use the microphone; the small recording screen answers instead.
                context.startActivity(android.content.Intent(context, AssistantActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            } else recording = true
        }, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.primary, shadowElevation = 4.dp) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Mic, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(6.dp))
                Text(t("جواب با صدا", "Answer by voice"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimary)
            }
        }
    }
}

@Composable
private fun ErrorBubble(state: AssistantSession.State) {
    val context = LocalContext.current
    BubbleSurface(MaterialTheme.colorScheme.errorContainer) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.heard.isNotBlank()) Text("«${state.heard}»", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
            ErrorBlock(Errors.Info(state.message, state.detail), MaterialTheme.colorScheme.onErrorContainer)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { AssistantSession.dismiss() }) { Text(t("بستن", "Close")) }
                if (state.heard.isNotBlank()) TextButton(onClick = { AssistantSession.dismiss(); AssistantSession.saveSimple(context, state.heard) }) {
                    Text(t("ثبت ساده", "Save as is"))
                }
                Button(onClick = { AssistantSession.retry(context) }) { Text(t("دوباره", "Retry")) }
            }
        }
    }
}

/** Cards for the reminders and notes an answer refers to; tap one to open it. */
@Composable
private fun ShownBubbles(items: List<ShownItem>) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val modifier = if (items.size > 4) Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState())
        else Modifier.fillMaxWidth()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { item ->
            val r = item.reminder
            val note = item.note
            val color = if (r != null) r.category.catColor() else noteColor(note?.color ?: 0)
            val icon = if (r != null) r.category.catIcon() else Icons.Rounded.StickyNote2
            val title = r?.title ?: note?.title.orEmpty()
            val subtitle = if (r != null) {
                val zone = r.zoneId
                val at = item.at.takeIf { it > 0 } ?: r.nextAt
                if (at > 0) Dates.friendlyDay(Dates.localDate(at, zone), LocalDate.now(zone), AppDisplay.calendar, AppDisplay.language) +
                    " • " + Dates.formatTime(at, zone, AppDisplay.language) + (if (r.unit != RepeatUnit.NONE) " • " + repeatLabel(r) else "")
                else ""
            } else note?.body?.replace('\n', ' ')?.take(90).orEmpty()
            Surface(shape = RoundedCornerShape(18.dp), color = scheme.surfaceContainerHigh, shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth().clickable { AssistantSession.openShown(context, item) }) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(color.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                        Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Icons.Rounded.ChevronLeft, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun ActionBubbles(actions: List<AssistantAction>) {
    val context = LocalContext.current
    val now = System.currentTimeMillis()
    val canAuto = actions.none { it.needsFix(now) }
    val total = (6_000L + 3_000L * (actions.size - 1)).coerceAtMost(15_000L)
    var remaining by remember(actions.size) { mutableLongStateOf(total) }
    var paused by remember { mutableStateOf(false) }
    LaunchedEffect(actions.size, paused, canAuto) {
        if (paused || !canAuto) return@LaunchedEffect
        while (remaining > 0) { delay(50); remaining -= 50 }
        AssistantSession.apply(context, actions)
    }
    if (actions.size <= 3) actions.forEach { a -> ActionBubble(a, now, onTouched = { paused = true }) }
    else {
        // Many items (e.g. a list of birthdays): a scrollable stack plus one button for all of them.
        Column(Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            actions.forEach { a -> ActionBubble(a, now, onTouched = { paused = true }) }
        }
        val ready = actions.filter { !it.needsFix(now) }
        Button(onClick = { AssistantSession.apply(context, ready) }, enabled = ready.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.DoneAll, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
            Text(t("تأیید همه (${n(ready.size)})", "Confirm all (${ready.size})"))
        }
    }
    if (canAuto) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
        LinearProgressIndicator(progress = { 1f - remaining.toFloat() / total }, modifier = Modifier.weight(1f).clip(RoundedCornerShape(4.dp)))
        Spacer(Modifier.width(8.dp))
        Text(if (paused) t("متوقف", "Paused") else t("${n((remaining + 999) / 1000)} ثانیه", "${(remaining + 999) / 1000}s"),
            style = MaterialTheme.typography.labelMedium, color = Color.White,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

@Composable
private fun ActionBubble(a: AssistantAction, now: Long, onTouched: () -> Unit) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val (label, color, icon) = when (a) {
        is AssistantAction.Create -> Triple(t("یادآوری جدید", "New reminder"), scheme.primary, Icons.Rounded.AddCircle)
        is AssistantAction.Update -> Triple(t("ویرایش", "Edit"), scheme.tertiary, Icons.Rounded.Edit)
        is AssistantAction.Delete -> Triple(t("حذف", "Delete"), scheme.error, Icons.Rounded.DeleteOutline)
        is AssistantAction.Complete -> Triple(t("انجام شد", "Done"), scheme.secondary, Icons.Rounded.CheckCircle)
        is AssistantAction.Miss -> Triple(t("انجام نشد", "Not done"), scheme.error, Icons.Rounded.EventBusy)
        is AssistantAction.Postpone -> Triple(t("تعویق", "Postpone"), scheme.tertiary, Icons.Rounded.Snooze)
        is AssistantAction.NoteCreate -> Triple(t("یادداشت جدید", "New note"), scheme.primary, Icons.Rounded.NoteAdd)
        is AssistantAction.NoteUpdate -> Triple(t("ویرایش یادداشت", "Edit note"), scheme.tertiary, Icons.Rounded.EditNote)
        is AssistantAction.NoteDelete -> Triple(t("حذف یادداشت", "Delete note"), scheme.error, Icons.Rounded.DeleteOutline)
        is AssistantAction.ExpenseCreate -> if (a.txn.income) Triple(t("درآمد جدید", "New income"), scheme.secondary, Icons.Rounded.AddCircle)
            else Triple(t("هزینهٔ جدید", "New expense"), scheme.error, Icons.Rounded.AddCircle)
    }
    val r: Reminder? = when (a) {
        is AssistantAction.Create -> a.draft
        is AssistantAction.Update -> a.after
        is AssistantAction.Delete -> a.target
        is AssistantAction.Complete -> a.target
        is AssistantAction.Miss -> a.target
        is AssistantAction.Postpone -> a.target
        else -> null
    }
    val title = r?.title ?: when (a) {
        is AssistantAction.NoteCreate -> a.note.title
        is AssistantAction.NoteUpdate -> a.after.title
        is AssistantAction.NoteDelete -> a.note.title
        is AssistantAction.ExpenseCreate -> (if (a.txn.income) "+" else "−") + Money.format(a.txn.amount, AppDisplay.language == AppLanguage.FA) + t(" تومان", " toman")
        else -> ""
    }
    val zone = r?.zoneId ?: java.time.ZoneId.systemDefault()
    val lines = buildList {
        if (r == null) {
            val text = when (a) {
                is AssistantAction.NoteCreate -> a.note.body
                is AssistantAction.NoteUpdate -> a.after.body
                is AssistantAction.NoteDelete -> a.note.body
                is AssistantAction.ExpenseCreate -> Finance.describe(context, a.txn)
                else -> ""
            }
            if (text.isNotBlank()) add(text.replace('\n', ' ').take(140))
        } else when (a) {
            is AssistantAction.Update -> addAll(Assistant.describeChanges(a.before, a.after))
            is AssistantAction.Postpone -> add(t("${leadLabel(a.minutes)} عقب‌تر", "${leadLabel(a.minutes)} later"))
            else -> {
                val at = r.displayAt(now)
                if (at > 0) add(Dates.friendlyDay(Dates.localDate(at, zone), LocalDate.now(zone), AppDisplay.calendar, AppDisplay.language) +
                    " • " + Dates.formatTime(at, zone, AppDisplay.language) + if (a.needsFix(now)) t(" — گذشته!", " — passed!") else "")
                if (a is AssistantAction.Create && r != null) {
                    if (r.unit != RepeatUnit.NONE) add(repeatLabel(r))
                    if (r.alertStyle == AlertStyle.ALARM) add(t("زنگ تمام‌صفحه", "Full-screen alarm"))
                    if (r.important) add(t("مهم", "Important"))
                    if (r.nagMinutes > 0) add(t("تا انجام، هر ${leadLabel(r.nagMinutes)}", "Until done, every ${leadLabel(r.nagMinutes)}"))
                    if (r.leadMinutes > 0) add(t("${leadLabel(r.leadMinutes)} زودتر خبر می‌دهد", "${leadLabel(r.leadMinutes)} early"))
                }
            }
        }
    }
    BubbleSurface(if (a is AssistantAction.Delete || a is AssistantAction.NoteDelete) scheme.errorContainer else scheme.surfaceContainerHigh) {
        Column(Modifier.padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(18.dp), tint = color)
                Spacer(Modifier.width(6.dp))
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = color)
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { AssistantSession.remove(a) }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Close, t("نادیده بگیر", "Discard"), Modifier.size(16.dp))
                }
            }
            if (lines.isNotEmpty()) Text(lines.joinToString(" • "), style = MaterialTheme.typography.bodySmall,
                color = if (a.needsFix(now)) scheme.error else scheme.onSurfaceVariant, modifier = Modifier.padding(start = 24.dp, top = 2.dp))
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                if (a is AssistantAction.Create || a is AssistantAction.Update || a is AssistantAction.ExpenseCreate) OutlinedButton(onClick = { onTouched(); AssistantSession.edit(context, a) },
                    contentPadding = PaddingValues(horizontal = 14.dp), modifier = Modifier.height(36.dp)) {
                    Icon(Icons.Rounded.Edit, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(t("اصلاح", "Edit"))
                }
                Button(onClick = { AssistantSession.apply(context, listOf(a)) }, enabled = !a.needsFix(now),
                    contentPadding = PaddingValues(horizontal = 14.dp), modifier = Modifier.height(36.dp),
                    colors = if (a is AssistantAction.Delete || a is AssistantAction.NoteDelete) ButtonDefaults.buttonColors(containerColor = scheme.error) else ButtonDefaults.buttonColors()) {
                    Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(t("تأیید", "Confirm"))
                }
            }
        }
    }
}
