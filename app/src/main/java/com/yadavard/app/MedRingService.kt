package com.yadavard.app

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Rings for the medicine alert, like the reminders' alarm: the medicine's own sound or the reminders' alarm sound,
 * with vibration, for as long as the reminders ring (then the alert stays, quietly). The alert notification is the
 * service notification. Everything that touches it runs on the main thread, in order.
 */
class MedRingService : Service() {
    private var player: MediaPlayer? = null
    private val timeout = Runnable { end(); Thread { Meds.showQuiet(applicationContext) }.start() }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() { super.onCreate(); instance = this }

    override fun onDestroy() {
        main.removeCallbacks(timeout)
        release()
        AlertSound.stopVibration(this)
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AppDisplay.load(this)
        val n = Meds.buildAlert(this, Meds.waiting(this), ring = true)
        if (n == null) {
            runCatching { ServiceCompat.startForeground(this, Notifier.SERVICE_ID, Notifier.serviceNotification(this), type()) }
            end()
            return START_NOT_STICKY
        }
        try { ServiceCompat.startForeground(this, Meds.ALERT_ID, n, type()) } catch (_: Exception) { Notifier.post(this, Meds.ALERT_ID, n) }
        ringing = true
        // the medicine page directly too: some phones ignore full-screen intents but allow this
        runCatching {
            startActivity(Intent(this, MedAlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION))
        }
        release()
        player = AlertSound.player(this, alarm = true, loop = true, Meds.soundUri(this))?.also { runCatching { it.start() } }
        AlertSound.vibrate(this, repeat = true)
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, Prefs.ringMinutes(this) * 60_000L)
        return START_NOT_STICKY
    }

    private fun type() = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0

    private fun release() { player?.let { runCatching { it.stop() }; it.release() }; player = null }

    /** Stops ringing and drops the service notification (the caller posts the quiet one after). */
    fun end() {
        main.removeCallbacks(timeout)
        release()
        AlertSound.stopVibration(this)
        ringing = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        private val main = Handler(Looper.getMainLooper())
        @Volatile private var instance: MedRingService? = null
        @Volatile private var ringing = false

        fun ringing(): Boolean = ringing

        fun start(context: Context): Boolean = try {
            ContextCompat.startForegroundService(context, Intent(context, MedRingService::class.java)); true
        } catch (_: Exception) { false }

        /** Ends any ringing, then runs [after] (on the main thread), so the quiet notification comes after it. */
        fun quiet(after: () -> Unit) {
            main.post { instance?.takeIf { ringing }?.end(); runCatching(after) }
        }
    }
}
