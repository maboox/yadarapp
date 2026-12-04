package com.yadavard.app

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** What the floating recorder shows: how long it has been recording and how loud it is. */
object RecordSession {
    data class State(val seconds: Int = 0, val level: Float = 0f, val error: String = "")
    val state = MutableStateFlow(State())
    @Volatile var running = false
}

/**
 * Records the user's voice in a foreground service, so recording goes on while they move around the phone. A small
 * pill floats over every app (when "display over other apps" is allowed); otherwise a notification with Send and
 * Cancel keeps the recording. Sending hands the audio to the assistant, whose bubbles float the same way.
 */
class RecordService : Service(), LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry
    private var view: ComposeView? = null
    private var recorder: VoiceRecorder? = null
    private var finished = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        savedState.performAttach()
        savedState.performRestore(null)
        registry.currentState = Lifecycle.State.CREATED
        instance = this
        AppDisplay.load(this)
        Notifier.ensureChannels(this)
        val started = System.currentTimeMillis()
        val notification = NotificationCompat.Builder(this, Notifier.CHANNEL_QUIET)
            .setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle(t("دارم صدایت را ضبط می‌کنم…", "Recording your voice…"))
            .setContentText(t("برای ارسال یا لغو، یکی از دکمه‌ها را بزن.", "Tap Send or Cancel."))
            .setOngoing(true).setSilent(true).setPriority(NotificationCompat.PRIORITY_LOW)
            .setUsesChronometer(true).setWhen(started).setShowWhen(true)
            .addAction(0, t("ارسال", "Send"), PendingIntent.getActivity(this, 1,
                Intent(this, AssistantActivity::class.java).setAction(AssistantActivity.ACTION_SEND_RECORDING)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .addAction(0, t("لغو", "Cancel"), PendingIntent.getService(this, 2,
                Intent(this, RecordService::class.java).setAction(ACTION_CANCEL),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .build()
        val started1 = runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification,
                if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
        }.isSuccess
        val rec = VoiceRecorder(this)
        val ok = started1 && runCatching { rec.start() }.isSuccess
        if (!ok) {
            Toast.makeText(this, t("میکروفون در دسترس نیست", "Microphone unavailable"), Toast.LENGTH_LONG).show()
            rec.discard()
            stopSelf()
            return
        }
        recorder = rec
        RecordSession.running = true
        RecordSession.state.value = RecordSession.State()
        addOverlay()
        registry.currentState = Lifecycle.State.RESUMED
        lifecycleScope.launch {
            while (!finished) {
                delay(100)
                val seconds = ((System.currentTimeMillis() - started) / 1000).toInt()
                RecordSession.state.value = RecordSession.State(seconds, rec.level)
                if (seconds >= MAX_SECONDS) {
                    Toast.makeText(this@RecordService, t("به سقف ۵ دقیقه رسید و فرستاده شد؛ بقیه را در یک پیام دیگر بگو.",
                        "Reached the 5-minute limit and was sent; say the rest in another message."), Toast.LENGTH_LONG).show()
                    send(); break
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) cancel()
        return START_NOT_STICKY
    }

    /** Stops recording and gives the audio to the assistant. */
    fun send() {
        if (finished) return
        finished = true
        val file = recorder?.stop()
        recorder = null
        if (file == null) {
            Toast.makeText(this, t("صدا خیلی کوتاه بود", "That was too short"), Toast.LENGTH_SHORT).show()
        } else if (Settings.canDrawOverlays(this)) {
            AssistantSession.startAudio(this, file, BubbleHost.OVERLAY)
            AssistantBubbleService.start(this)
        } else {
            // No floating windows allowed: the assistant answers on its own small screen.
            AssistantSession.startAudio(this, file, BubbleHost.ACTIVITY)
            runCatching { startActivity(Intent(this, AssistantActivity::class.java).setAction(AssistantActivity.ACTION_SHOW_BUBBLES)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)) }
        }
        stopSelf()
    }

    fun cancel() {
        if (finished) return
        finished = true
        recorder?.discard()
        recorder = null
        stopSelf()
    }

    private fun addOverlay() {
        if (!Settings.canDrawOverlays(this)) return
        val wm = getSystemService(WindowManager::class.java)
        val compose = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@RecordService)
            setViewTreeSavedStateRegistryOwner(this@RecordService)
            setContent {
                YadarTheme {
                    CompositionLocalProvider(LocalLayoutDirection provides
                        if (AppDisplay.language == AppLanguage.FA) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                        val s by RecordSession.state.collectAsState()
                        RecordPill(s.seconds, s.level, s.error.ifBlank { VoiceLimits.warning(s.seconds) }, onCancel = { cancel() }, onSend = { send() },
                            warningOnly = s.error.isBlank())
                    }
                }
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // Not focusable and not modal: everything outside the pill keeps working underneath.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = (96 * resources.displayMetrics.density).toInt()
        }
        runCatching { wm.addView(compose, params); view = compose }
    }

    override fun onDestroy() {
        finished = true
        recorder?.discard()
        recorder = null
        RecordSession.running = false
        if (instance === this) instance = null
        registry.currentState = Lifecycle.State.DESTROYED
        view?.let { v -> runCatching { getSystemService(WindowManager::class.java).removeView(v) } }
        view = null
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 999_999_011
        private const val ACTION_CANCEL = "com.yadavard.app.RECORD_CANCEL"
        private const val MAX_SECONDS = VoiceLimits.MAX_SECONDS
        @Volatile private var instance: RecordService? = null

        /** Starts recording; call while the app is visible (the microphone needs that on new Android versions). */
        fun begin(context: Context): Boolean {
            if (RecordSession.running) return true
            return runCatching {
                ContextCompat.startForegroundService(context, Intent(context, RecordService::class.java)); true
            }.getOrDefault(false)
        }

        /** Sends the recording that is going on, if any (from the notification button). */
        fun sendNow(): Boolean = instance?.let { it.send(); true } ?: false
    }
}
