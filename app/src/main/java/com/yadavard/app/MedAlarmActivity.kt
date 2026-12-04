package com.yadavard.app

import android.app.NotificationManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

/**
 * The medicine page that comes up when it is time for medicines: every dose that waits, together, in calm mint colours
 * (unlike the reminder alarm), with "Took them all", one-by-one "Taken"/"Skip", "Later" and "Close" (stops the ringing).
 */
class MedAlarmActivity : ComponentActivity() {
    companion object { @Volatile var visible = false }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()
        AppDisplay.load(this)
        setContent {
            YadarTheme(darkOverride = false) {
                CompositionLocalProvider(LocalLayoutDirection provides if (AppDisplay.language == AppLanguage.FA) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    MedAlarmScreen(onClose = { quiet() ; finish() })
                }
            }
        }
    }

    override fun onResume() { super.onResume(); visible = true }
    override fun onPause() { super.onPause(); visible = false }

    /** Stops the ringing but keeps the doses waiting in a quiet notification. */
    private fun quiet() { Thread { Meds.refreshAlert(applicationContext) }.start() }
}

private val Mint = Color(0xFF12A594)
private val MintDeep = Color(0xFF0B6E63)
private val MintSoft = Color(0xFFE3F7F3)

@Composable
private fun MedAlarmScreen(onClose: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val tick = Meds.tick
    var slots by remember { mutableStateOf<List<MedLogic.Slot>?>(null) }
    LaunchedEffect(tick) { slots = withContext(Dispatchers.IO) { Meds.waiting(context) } }
    val list = slots
    // everything answered (here or from the notification): the page closes by itself
    LaunchedEffect(list) { if (list != null && list.isEmpty()) onClose() }
    fun run(block: () -> Unit) { scope.launch { withContext(Dispatchers.IO) { block() } } }
    val fa = AppDisplay.language == AppLanguage.FA
    val pulse = rememberInfiniteTransition(label = "pill").animateFloat(1f, 1.08f,
        infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "s")

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(MintSoft, Color.White, Color(0xFFF2FBF9))))) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(16.dp))
            Surface(shape = CircleShape, color = Mint.copy(alpha = .14f), modifier = Modifier.size(104.dp).scale(pulse.value)) {
                Box(contentAlignment = Alignment.Center) {
                    Surface(shape = CircleShape, color = Mint, modifier = Modifier.size(76.dp)) {
                        Box(contentAlignment = Alignment.Center) { Text("💊", fontSize = 38.sp) }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(t("وقت داروهاته", "Time for your medicines"), color = MintDeep, fontSize = 26.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
            list?.firstOrNull()?.let {
                Text(Dates.formatTime(it.dose.at, ZoneId.systemDefault(), AppDisplay.language), color = MintDeep.copy(alpha = .7f),
                    fontSize = 18.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(16.dp))
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                list.orEmpty().forEach { s ->
                    val med = s.dose.med
                    Surface(shape = RoundedCornerShape(20.dp), color = Color.White, shadowElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = RoundedCornerShape(14.dp), color = MintSoft, modifier = Modifier.size(48.dp)) {
                                Box(contentAlignment = Alignment.Center) { Text(formEmoji(med.form), fontSize = 24.sp) }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(med.name + if (med.strength.isNotBlank()) " ${med.strength}" else "", color = Color(0xFF16302C),
                                    fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                Text(listOf(MedLogic.doseText(s.dose.dose, med.unitText, fa), Meds.foodLabel(med.food)).filter { it.isNotBlank() }.joinToString(" • "),
                                    color = Color(0xFF4D6662), fontSize = 14.sp)
                                if (med.note.isNotBlank()) Text(med.note, color = Color(0xFF6F8581), fontSize = 12.sp, maxLines = 2)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                FilledIconButton(onClick = { run { Meds.act(context, Meds.ACTION_TAKE, med.id, s.dose.at) } },
                                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Mint, contentColor = Color.White)) {
                                    Text("✓", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                }
                                TextButton(onClick = { run { Meds.act(context, Meds.ACTION_SKIP, med.id, s.dose.at) } }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                    Text(t("رد", "Skip"), color = Color(0xFF6F8581), fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            val all = list.orEmpty()
            Button(onClick = { run { all.forEach { Meds.act(context, Meds.ACTION_TAKE, it.dose.med.id, it.dose.at) } } },
                enabled = all.isNotEmpty(), shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color.White),
                modifier = Modifier.fillMaxWidth().height(58.dp)) {
                Text(if (all.size > 1) t("همه رو خوردم ✓", "Took them all ✓") else t("خوردم ✓", "Taken ✓"), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { run { all.forEach { Meds.act(context, Meds.ACTION_SNOOZE, it.dose.med.id, it.dose.at) } } },
                    shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f).height(50.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MintDeep)) {
                    Text(t("${n(Meds.snoozeMin(context))} دقیقه بعد", "In ${Meds.snoozeMin(context)} min"))
                }
                OutlinedButton(onClick = onClose, shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f).height(50.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MintDeep)) {
                    Text(t("بستن", "Close"))
                }
            }
            Text(t("«بستن» فقط زنگ را قطع می‌کند؛ داروها در اعلان می‌مانند.", "“Close” only stops the ringing; the doses stay in the notification."),
                color = Color(0xFF6F8581), fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        }
    }
}
