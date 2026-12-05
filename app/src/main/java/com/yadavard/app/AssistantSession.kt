package com.yadavard.app

import android.content.Context
import android.content.Intent
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** Where the assistant's bubbles are drawn: inside the app, as a floating overlay, or on the transparent screen. */
enum class BubbleHost { APP, OVERLAY, ACTIVITY }

/**
 * One assistant request at a time, independent of any screen, so the user can leave while it is transcribing
 * and thinking. Screens and the overlay service only render [state].
 */
object AssistantSession {
    enum class Stage { IDLE, TRANSCRIBING, THINKING, RESULT, DONE, ERROR }

    data class State(
        val stage: Stage = Stage.IDLE,
        val host: BubbleHost = BubbleHost.APP,
        val heard: String = "",
        val reply: String = "",
        val actions: List<AssistantAction> = emptyList(),
        val shown: List<ShownItem> = emptyList(),
        val message: String = "",
        /** The original error behind [message], shown under "Details". */
        val detail: String = "",
        /** Quick answers when the assistant asked something; tapping one (or answering by voice) continues. */
        val choices: List<String> = emptyList(),
        /** Money entries just saved, so "Undo" can take them back for a few seconds. */
        val undo: List<Txn> = emptyList(),
    ) {
        /** The assistant is waiting for the user's answer to a question. */
        val asking: Boolean get() = stage == Stage.RESULT && actions.isEmpty() &&
            (choices.isNotEmpty() || reply.trimEnd().let { it.endsWith("؟") || it.endsWith("?") })
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private val history = mutableListOf<Pair<String, String>>()
    private var lastAudio: File? = null
    /** Whether the current request was spoken; reminders it creates count for the voice missions. */
    private var spoken = false

    val active: Boolean get() = _state.value.stage != Stage.IDLE

    fun startAudio(context: Context, file: File, host: BubbleHost) = start(context.applicationContext, file, null, host)
    fun startText(context: Context, text: String, host: BubbleHost) = start(context.applicationContext, null, text, host)

    private fun start(app: Context, file: File?, text: String?, host: BubbleHost) {
        job?.cancel()
        if (text != null && text.length > AssistantLimits.MAX_TEXT) {
            _state.value = State(stage = Stage.ERROR, host = host, heard = text.take(80) + "…",
                message = t("متن خیلی طولانی است (${n(text.length)} حرف). حداکثر ${n(AssistantLimits.MAX_TEXT)} حرف بفرست یا در چند پیام بگو.",
                    "The text is too long (${text.length} characters). Send at most ${AssistantLimits.MAX_TEXT}, or split it."))
            return
        }
        if (_state.value.stage == Stage.IDLE) history.clear()
        spoken = file != null
        _state.value = State(stage = if (file != null) Stage.TRANSCRIBING else Stage.THINKING, host = host, heard = text.orEmpty())
        job = scope.launch {
          UsageLog.sessionActive = true
          try {
            val ai = OpenRouter(app)
            // For the usage list: tokens charged during this request and how long the recording was.
            val chargedBefore = Account.chargedTotal
            val voiceSeconds = file?.let { ((it.length() - 44).coerceAtLeast(0) / 32_000L).toInt() } ?: 0
            fun log(counts: Map<String, Int>, failed: Boolean = false) = runCatching {
                UsageLog.add(app, UsageLog.Entry(System.currentTimeMillis(), Account.chargedTotal - chargedBefore, voiceSeconds, counts, failed))
            }
            val heard = if (file != null) {
                // Keep a copy so "retry" can resend the same recording.
                val keep = runCatching { File(app.cacheDir, "assistant-last.wav").also { file.copyTo(it, overwrite = true) } }.getOrNull()
                lastAudio = keep
                try { ai.transcribe(file) } catch (e: Exception) {
                    log(emptyMap(), failed = true)
                    fail(Errors.explain(e, t("صدا به متن تبدیل نشد", "Could not transcribe"))); return@launch
                }
            } else text.orEmpty()
            _state.value = _state.value.copy(stage = Stage.THINKING, heard = heard)
            val result = try { ai.assist(heard, history.toList()) } catch (e: Exception) {
                log(emptyMap(), failed = true)
                fail(Errors.explain(e, t("دستیار پاسخ نداد", "The assistant did not answer"))); return@launch
            }
            log(UsageLog.countsOf(result.actions, question = result.actions.isEmpty()))
            history.add(heard to result.reply)
            _state.value = _state.value.copy(stage = Stage.RESULT, reply = result.reply, actions = result.actions, shown = result.shown,
                choices = result.choices)
            if (result.actions.isEmpty()) {
                // Answers stay for a while (longer with item cards or a question to answer), then the bubble goes away by itself.
                delay(if (_state.value.asking) 180_000 else if (result.shown.isEmpty()) 30_000 else 90_000)
                if (_state.value.stage == Stage.RESULT && _state.value.actions.isEmpty()) dismiss()
            }
          } finally { UsageLog.sessionActive = false }
        }
    }

    /** Out of tokens or signed out: say so plainly instead of as a technical failure. */
    private fun accountProblem(e: Exception): String? = when (e) {
        is NoBalanceException -> t("توکن‌هایت تمام شده. از «پروفایل ← ⚙️ تنظیمات ← حساب کاربری» موجودی را ببین و شارژ کن.",
            "You are out of tokens. See Profile → ⚙️ Settings → Account to top up.")
        is LoggedOutException -> e.message
        else -> null
    }

    private fun fail(message: String) { _state.value = _state.value.copy(stage = Stage.ERROR, message = message, detail = "") }
    private fun fail(info: Errors.Info) { _state.value = _state.value.copy(stage = Stage.ERROR, message = info.message, detail = info.detail) }

    fun retry(context: Context) {
        val s = _state.value
        val audio = lastAudio
        when {
            s.heard.isNotBlank() -> start(context.applicationContext, null, s.heard, s.host)
            audio != null && audio.exists() -> {
                val copy = File(context.cacheDir, "assistant-retry.wav").also { audio.copyTo(it, overwrite = true) }
                start(context.applicationContext, copy, null, s.host)
            }
            else -> dismiss()
        }
    }

    /** Applies [list] (some or all proposed actions) and keeps the rest on screen. */
    fun apply(context: Context, list: List<AssistantAction>) {
        if (list.isEmpty()) return
        val app = context.applicationContext
        val remaining = _state.value.actions.filter { a -> list.none { it === a } }
        _state.value = _state.value.copy(actions = remaining)
        scope.launch {
            val money = withContext(Dispatchers.IO) { Assistant.apply(app, list, spoken) }
            if (remaining.isEmpty()) finishWith(Assistant.summary(list), money)
        }
    }

    fun remove(action: AssistantAction) {
        val remaining = _state.value.actions.filter { it !== action }
        _state.value = _state.value.copy(actions = remaining)
        if (remaining.isEmpty()) dismiss()
    }

    /** Applies the other actions and opens the full form for [action]. */
    fun edit(context: Context, action: AssistantAction) {
        val app = context.applicationContext
        val others = _state.value.actions.filter { it !== action }
        if (action is AssistantAction.ExpenseCreate) {
            val draft = Finance.toJson(action.txn).toString()
            scope.launch {
                withContext(Dispatchers.IO) { Assistant.apply(app, others, spoken) }
                dismiss()
                app.startActivity(Intent(app, MainActivity::class.java).apply {
                    this.action = WidgetCommands.EXPENSE
                    putExtra(WidgetCommands.EXTRA_EXPENSE, draft)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                })
            }
            return
        }
        val (original, draft) = when (action) {
            is AssistantAction.Update -> action.before to action.after
            is AssistantAction.Create -> null to action.draft
            else -> return
        }
        scope.launch {
            withContext(Dispatchers.IO) { Assistant.apply(app, others, spoken) }
            dismiss()
            openEditor(app, original, draft)
        }
    }

    private suspend fun finishWith(message: String, money: List<Txn> = emptyList()) {
        _state.value = _state.value.copy(stage = Stage.DONE, message = message, actions = emptyList(), undo = money)
        // money entries stay a little longer so a wrong one can be taken back
        delay(if (money.isEmpty()) 1_800 else 6_000)
        if (_state.value.stage == Stage.DONE) dismiss()
    }

    /** Takes back the money entries that were just saved. */
    fun undoMoney(context: Context) {
        val app = context.applicationContext
        val list = _state.value.undo
        dismiss()
        scope.launch { withContext(Dispatchers.IO) { list.forEach { Finance.delete(app, it) } } }
    }

    fun dismiss() {
        job?.cancel()
        _state.value = State(host = _state.value.host)
    }

    /** Opens an item shown in an answer: the reminder's form or the note. */
    fun openShown(context: Context, item: ShownItem) {
        dismiss()
        context.startActivity(Intent(context, MainActivity::class.java).apply {
            if (item.note != null) { action = WidgetCommands.OPEN_NOTE; putExtra(WidgetCommands.EXTRA_ID, item.note.id) }
            else { action = WidgetCommands.EDIT; putExtra(WidgetCommands.EXTRA_ID, item.reminder?.id ?: 0L) }
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        })
    }

    fun openEditor(context: Context, original: Reminder?, draft: Reminder) {
        context.startActivity(Intent(context, MainActivity::class.java).apply {
            action = WidgetCommands.EDIT_DRAFT
            putExtra(WidgetCommands.EXTRA_DRAFT, Backup.toJson(draft).toString())
            putExtra(WidgetCommands.EXTRA_ID, original?.id ?: 0L)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        })
    }

    /**
     * Offline fallback for a sentence: saves it when the time is clear, otherwise opens the form.
     * Returns true when it was saved directly.
     */
    fun saveSimple(context: Context, text: String): Boolean {
        val app = context.applicationContext
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val cal = Prefs.calendar(app)
        val result = runCatching { QuickParser.parse(text, now, zone, cal, Categories.customPairs(app)) }
            .getOrElse { QuickResult(title = text.trim(), at = null) }
        val r = result.toReminder(zone, cal, now)?.let {
            it.copy(alertStyle = if (it.alertStyle == AlertStyle.ALARM) AlertStyle.ALARM else Prefs.defaultAlert(app),
                leadMinutes = Prefs.defaultLead(app))
        }
        if (r != null && result.understood && r.nextAt > now && result.title.isNotBlank()) {
            scope.launch {
                withContext(Dispatchers.IO) { Repo.save(app, r) }
                Toast.makeText(app, t("ثبت شد: ", "Saved: ") + r.title + " • " +
                    Dates.formatDateTime(r.nextAt, zone, cal, AppDisplay.language, withYear = false), Toast.LENGTH_LONG).show()
            }
            return true
        }
        openEditor(app, null, r ?: Reminder(title = result.title, firstAt = Dates.at(LocalDate.now(zone).plusDays(1), 9, 0, zone),
            zone = zone.id, calendar = cal, alertStyle = Prefs.defaultAlert(app), category = result.category))
        return false
    }
}
