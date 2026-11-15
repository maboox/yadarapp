package com.yadavard.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat

/**
 * Transparent screen opened by the voice widget, the quick widget's mic and the app shortcut. It shows only a
 * small recording pill; after Send the request continues in floating bubbles over whatever app is open
 * (or here, when "display over other apps" is not allowed).
 */
class AssistantActivity : ComponentActivity() {
    /** Set when the notification's Send button or the recorder brings us here to show the assistant's answer. */
    private var showBubblesNow by mutableStateOf(false)

    companion object {
        const val ACTION_SEND_RECORDING = "com.yadavard.app.SEND_RECORDING"
        const val ACTION_SHOW_BUBBLES = "com.yadavard.app.SHOW_BUBBLES"
    }

    private fun handle(intent: Intent?) {
        when (intent?.action) {
            ACTION_SEND_RECORDING -> { RecordService.sendNow(); showBubblesNow = true }
            ACTION_SHOW_BUBBLES -> showBubblesNow = true
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AppDisplay.load(this)
        handle(intent)
        setContent {
            YadarTheme {
                CompositionLocalProvider(LocalLayoutDirection provides
                    if (AppDisplay.language == AppLanguage.FA) LayoutDirection.Rtl else LayoutDirection.Ltr) { Host() }
            }
        }
    }

    /** The recorder runs in a service with its own floating pill, so this screen is not needed any more. */
    private fun startRecording() {
        if (!RecordService.begin(this)) Toast.makeText(this, t("میکروفون در دسترس نیست", "Microphone unavailable"), Toast.LENGTH_LONG).show()
        finish()
    }

    @Composable
    private fun Host() {
        val hasKey = remember { Ai.ready(this) }
        var showingBubbles by remember { mutableStateOf(showBubblesNow) }
        if (showBubblesNow && !showingBubbles) showingBubbles = true
        val session by AssistantSession.state.collectAsState()

        val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val text = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!text.isNullOrBlank()) AssistantSession.saveSimple(this, text)
            finish()
        }
        val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startRecording()
            else { Toast.makeText(this, t("اجازهٔ میکروفون لازم است.", "Microphone permission is needed."), Toast.LENGTH_LONG).show(); finish() }
        }
        LaunchedEffect(Unit) {
            when {
                showBubblesNow -> Unit
                !hasKey -> runCatching { speech.launch(speechIntent(this@AssistantActivity)) }.onFailure {
                    Toast.makeText(this@AssistantActivity, t("تشخیص گفتار در دسترس نیست. برای دستیار هوشمند در تنظیمات یادیمو وارد حسابت شو.",
                        "Speech recognition is unavailable. Sign in in Yadimo settings to use the smart assistant."), Toast.LENGTH_LONG).show()
                    finish()
                }
                ContextCompat.checkSelfPermission(this@AssistantActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> startRecording()
                else -> mic.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
        // When the bubbles are shown here (no overlay permission), close once the session ends.
        LaunchedEffect(showingBubbles, session.stage) {
            if (showingBubbles && session.stage == AssistantSession.Stage.IDLE) finish()
        }

        Box(Modifier.fillMaxSize()) {
            if (showingBubbles) AssistantBubbles(session, Modifier.align(Alignment.TopCenter).statusBarsPadding())
        }
    }
}
