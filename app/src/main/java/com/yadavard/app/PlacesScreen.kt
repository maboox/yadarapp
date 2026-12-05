@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.yadavard.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon

/** Location reminders: the list, the pace of checking and the permissions. */
@Composable
fun PlacesScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    BackHandler(onBack = onClose)
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { refresh++; Places.ensureService(context) }
    val tick = Places.tick
    val list = remember(tick, refresh) { Places.all(context) }
    val hasLoc = remember(refresh) { Places.hasLocation(context) }
    val hasBg = remember(refresh) { Places.hasBackground(context) }
    var editing by remember { mutableStateOf<PlaceAlert?>(null) }
    val fa = AppDisplay.language == AppLanguage.FA
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh++; Places.ensureService(context) }
    val askBackground = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++; Places.ensureService(context) }

    ScreenSurface(Modifier.fillMaxSize()) {
        Scaffold(containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(title = { Text(t("یادآور مکانی (آزمایشی)", "Places (experimental)")) },
                    navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, t("بستن", "Close")) } },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background))
            },
            floatingActionButton = {
                ExtendedFloatingActionButton(onClick = {
                    val last = Places.lastFix
                    editing = PlaceAlert(id = 0, title = "", lat = last?.latitude ?: 35.6997, lng = last?.longitude ?: 51.3380)
                }, icon = { Icon(Icons.Rounded.AddLocationAlt, null) }, text = { Text(t("یادآور تازه", "New")) },
                    containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
            }) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!hasLoc) item {
                    PermissionCard(t("اجازهٔ موقعیت مکانی لازم است", "Location permission is needed"),
                        t("بدون آن نمی‌دانم کجا هستی.", "Without it I can't tell where you are."), t("اجازه بده", "Allow")) {
                        askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    }
                } else if (!hasBg && Build.VERSION.SDK_INT >= 29) item {
                    PermissionCard(t("«همیشه اجازه بده» را انتخاب کن", "Choose “Allow all the time”"),
                        t("تا وقتی برنامه بسته است هم رسیدن و رفتن را بفهمم (مثلاً بعد از روشن شدن دوبارهٔ گوشی).", "So arrivals and departures are noticed with the app closed too (e.g. after a restart)."),
                        t("تنظیم", "Set")) { askBackground.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }
                }
                item { CheckPaceCard() }
                if (list.isEmpty()) item {
                    Text(t("هنوز یادآور مکانی نداری. «یادآور تازه» را بزن، روی نقشه جا را انتخاب کن و بگو وقتی رسیدی یا رفتی چه یادت بیندازم.",
                        "No location reminders yet. Tap New, pick the place on the map and say what to remind you of when you arrive or leave."),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
                }
                items(list, key = { it.id }) { a ->
                    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable { editing = a }) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (a.trigger == "ENTER") Icons.Rounded.Login else Icons.Rounded.Logout, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(a.title, fontWeight = FontWeight.Bold)
                                Text((if (a.trigger == "ENTER") t("وقتی رسیدم", "When I arrive") else t("وقتی رفتم", "When I leave")) + " • " +
                                    PlaceLogic.radiusText(a.radius, fa) + " • " + PlaceLogic.delayText(a.delayMin, fa) +
                                    (if (a.once) " • " + t("یک بار", "once") else if (a.perDay > 0) " • " + t("روزی ${n(a.perDay)} بار", "${a.perDay}×/day") else "") +
                                    (if (a.fromMin >= 0) " • " + Dates.formatTime(a.fromMin / 60, a.fromMin % 60, AppDisplay.language) + "–" + Dates.formatTime(a.toMin / 60, a.toMin % 60, AppDisplay.language) else ""),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (a.place.isNotBlank()) Text("📍 " + a.place, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Places.lastFix?.let { f ->
                                    val d = PlaceLogic.distance(a.lat, a.lng, f.latitude, f.longitude).toInt()
                                    Text((if (a.inside == true) t("الان اینجایی ✓", "You're here now ✓") else t("فاصله: ", "Distance: ") + PlaceLogic.radiusText(d, fa)) +
                                        if (a.pendingAt > 0) " • " + t("در انتظار ", "due ") + Dates.formatTime(a.pendingAt, java.time.ZoneId.systemDefault(), AppDisplay.language) else "",
                                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                            Switch(a.active, { Places.save(context, a.copy(active = it, pendingAt = 0, inside = null)) })
                        }
                    }
                }
            }
        }
    }
    editing?.let { a -> PlaceEditor(a, onDismiss = { editing = null }, onSave = { Places.save(context, it); editing = null },
        onDelete = { Places.delete(context, a); editing = null }) }
}

@Composable
private fun PermissionCard(title: String, text: String, button: String, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
            }
            Button(onClick = onClick) { Text(button) }
        }
    }
}

/** How often to look at the location: always (GPS, more battery) or every few minutes. */
@Composable
private fun CheckPaceCard() {
    val context = LocalContext.current
    var every by remember { mutableIntStateOf(Places.everyMin(context)) }
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(t("هر چند وقت جایت را نگاه کنم", "How often to check where you are"), style = MaterialTheme.typography.titleSmall)
            ChoiceChips(listOf(0, 2, 5, 10, 15, 30), every, {
                if (it == 0) t("همیشه", "Always") else t("${n(it)} دقیقه", "$it min")
            }, { every = it; Places.setEveryMin(context, it) })
            Text(when (every) {
                0 -> t("دقیق‌ترین؛ GPS روشن می‌ماند و باتری بیشتری مصرف می‌شود.", "Most precise; GPS stays on and uses more battery.")
                2, 5 -> t("دقیق و متعادل؛ با GPS و شبکه.", "Precise and balanced; GPS and network.")
                else -> t("کم‌مصرف؛ بیشتر با شبکه (وای‌فای و دکل). برای جاهای خیلی کوچک شعاع را بزرگ‌تر بگیر.", "Light on battery; mostly network (Wi-Fi, cells). Use a bigger radius for small places.")
            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(if (Places.usesService(context)) t("در این حالت یک اعلان کوچک ثابت می‌ماند و نشانگر موقعیت گوشی روشن است.", "In this mode a small notification stays and the location indicator is on.")
                else t("بدون اعلان ثابت: هر بار چند ثانیه جایت را می‌پرسد و دوباره خاموش می‌شود.", "No lasting notification: it asks where you are for a few seconds, then stops."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            val lm = context.getSystemService(LocationManager::class.java)
            if (!runCatching { lm.isLocationEnabled }.getOrDefault(true)) TextButton(onClick = {
                runCatching { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Text(t("موقعیت مکانی گوشی خاموش است؛ روشنش کن", "The phone's location is off; turn it on"), color = MaterialTheme.colorScheme.error) }
        }
    }
}

private val radii = listOf(100, 200, 300, 500, 1000, 2000, 5000)
private val delays = listOf(0, 5, 10, 30, 60, 120)

/** A place on the map, its radius, arriving or leaving, and when to say it. */
@Composable
private fun PlaceEditor(start: PlaceAlert, onDismiss: () -> Unit, onSave: (PlaceAlert) -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fa = AppDisplay.language == AppLanguage.FA
    var a by remember { mutableStateOf(start) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Triple<String, String, GeoPoint>>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var moveTo by remember { mutableStateOf<GeoPoint?>(null) }
    var customDelay by remember { mutableStateOf(start.delayMin !in delays) }

    fun pick(p: GeoPoint, name: String? = null) {
        a = a.copy(lat = p.latitude, lng = p.longitude, place = name ?: a.place)
        if (name == null) scope.launch {
            runCatching { Account.geoReverse(context, p.latitude, p.longitude) }.onSuccess { addr -> if (addr.isNotBlank()) a = a.copy(place = addr.take(300)) }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        ScreenSurface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, t("بستن", "Close")) }
                    Text(if (start.id == 0L) t("یادآور مکانی تازه", "New location reminder") else t("ویرایش", "Edit"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    if (start.id != 0L) IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, t("حذف", "Delete"), tint = MaterialTheme.colorScheme.error) }
                    Button(onClick = { onSave(a.copy(title = a.title.trim(), inside = null, pendingAt = 0)) }, enabled = a.title.isNotBlank()) { Text(t("ذخیره", "Save")) }
                    Spacer(Modifier.width(8.dp))
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(a.title, { a = a.copy(title = it.take(200)) }, Modifier.fillMaxWidth(), label = { Text(t("چه چیزی یادت بیندازم؟", "What should I remind you?")) },
                        placeholder = { Text(t("مثلاً نان بخر", "e.g. Buy bread")) }, shape = RoundedCornerShape(14.dp))
                    OutlinedTextField(query, { query = it.take(100) }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(14.dp),
                        placeholder = { Text(t("جست‌وجوی مکان (مثلاً میدان ونک)", "Search a place")) },
                        leadingIcon = { Icon(Icons.Rounded.Search, null) },
                        trailingIcon = { if (searching) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            if (query.isBlank()) return@KeyboardActions
                            searching = true; error = null
                            scope.launch {
                                runCatching { Account.geoSearch(context, query.trim(), Places.lastFix?.latitude ?: a.lat, Places.lastFix?.longitude ?: a.lng) }
                                    .onSuccess { r ->
                                        val items = r.optJSONArray("items")
                                        results = (0 until (items?.length() ?: 0)).mapNotNull { i -> items!!.optJSONObject(i)?.let {
                                            Triple(it.optString("title"), it.optString("address"), GeoPoint(it.optDouble("lat"), it.optDouble("lng")))
                                        } }
                                        if (results.isEmpty()) error = t("چیزی پیدا نشد.", "Nothing found.")
                                    }.onFailure { error = Errors.explain(it).message }
                                searching = false
                            }
                        }))
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    results.forEach { (title, address, p) ->
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { pick(p, listOf(title, address).filter { it.isNotBlank() }.distinct().joinToString("، ")); moveTo = p; results = emptyList() }) {
                            Column(Modifier.padding(10.dp)) {
                                Text(title, fontWeight = FontWeight.Bold)
                                if (address.isNotBlank() && address != title) Text(address, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(20.dp))) {
                        PlaceMap(a.lat, a.lng, a.radius, moveTo, onPick = { pick(it) })
                        SmallFloatingActionButton(onClick = {
                            currentLocation(context)?.let { p -> moveTo = p; pick(p) }
                                ?: run { error = t("موقعیت فعلی هنوز معلوم نیست؛ اجازهٔ موقعیت و GPS را بررسی کن.", "Your location isn't known yet; check the permission and GPS.") }
                        }, Modifier.align(Alignment.BottomStart).padding(10.dp)) { Icon(Icons.Rounded.MyLocation, t("جای من", "My location")) }
                    }
                    Text(t("روی نقشه بزن تا جا انتخاب شود.", "Tap the map to pick the place."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (a.place.isNotBlank()) Text("📍 " + a.place, style = MaterialTheme.typography.bodyMedium)

                    Text(t("شعاع: ", "Radius: ") + PlaceLogic.radiusText(a.radius, fa), style = MaterialTheme.typography.titleSmall)
                    ChoiceChips(radii, radii.minByOrNull { kotlin.math.abs(it - a.radius) } ?: 300, { PlaceLogic.radiusText(it, fa) }, { a = a.copy(radius = it) })
                    Slider(a.radius.toFloat(), { a = a.copy(radius = ((it / 50).toInt() * 50).coerceIn(PlaceLogic.MIN_RADIUS, 5000)) }, valueRange = 50f..5000f)

                    Text(t("کِی بگویم", "When"), style = MaterialTheme.typography.titleSmall)
                    ChoiceChips(listOf("ENTER", "EXIT"), a.trigger, { if (it == "ENTER") t("وقتی رسیدم", "When I arrive") else t("وقتی رفتم بیرون", "When I leave") }, { a = a.copy(trigger = it) })
                    ChoiceChips(delays + -1, if (customDelay) -1 else a.delayMin, {
                        if (it == -1) t("دلخواه", "Custom") else PlaceLogic.delayText(it, fa)
                    }, { if (it == -1) customDelay = true else { customDelay = false; a = a.copy(delayMin = it) } })
                    if (customDelay) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(if (a.delayMin / 60 > 0) (a.delayMin / 60).toString() else "", { v ->
                            val h = v.filter { it.isDigit() }.take(2).toIntOrNull() ?: 0; a = a.copy(delayMin = (h * 60 + a.delayMin % 60).coerceIn(0, PlaceLogic.MAX_DELAY_MIN)) },
                            Modifier.weight(1f), label = { Text(t("ساعت", "Hours")) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                        OutlinedTextField(if (a.delayMin % 60 > 0) (a.delayMin % 60).toString() else "", { v ->
                            val m = (v.filter { it.isDigit() }.take(2).toIntOrNull() ?: 0).coerceAtMost(59); a = a.copy(delayMin = (a.delayMin / 60 * 60 + m).coerceIn(0, PlaceLogic.MAX_DELAY_MIN)) },
                            Modifier.weight(1f), label = { Text(t("دقیقه", "Minutes")) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                    }
                    if (a.delayMin > 0) Text(if (a.trigger == "ENTER") t("اگر قبل از آن رفتی، دیگر نمی‌گویم.", "If you leave before then, I won't say it.")
                        else t("اگر قبل از آن برگشتی، دیگر نمی‌گویم.", "If you come back before then, I won't say it."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    Text(t("تکرار", "Repeat"), style = MaterialTheme.typography.titleSmall)
                    val repeat = when { a.once -> -1; else -> a.perDay }
                    ChoiceChips(listOf(0, 1, 2, -1), repeat, {
                        when (it) { 0 -> t("هر بار", "Every time"); 1 -> t("روزی یک بار", "Once a day"); 2 -> t("روزی دو بار", "Twice a day"); else -> t("فقط یک بار", "Only once") }
                    }, { a = if (it == -1) a.copy(once = true, perDay = 0) else a.copy(once = false, perDay = it) })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("فقط در ساعت‌های مشخص", "Only between certain hours"), Modifier.weight(1f))
                        Switch(a.fromMin >= 0, { on -> a = if (on) a.copy(fromMin = 7 * 60, toMin = 20 * 60) else a.copy(fromMin = -1, toMin = -1) })
                    }
                    var pickFrom by remember { mutableStateOf(false) }
                    var pickTo by remember { mutableStateOf(false) }
                    if (a.fromMin >= 0) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(t("از", "From"))
                        OutlinedButton(onClick = { pickFrom = true }) { Text(Dates.formatTime(a.fromMin / 60, a.fromMin % 60, AppDisplay.language)) }
                        Text(t("تا", "to"))
                        OutlinedButton(onClick = { pickTo = true }) { Text(Dates.formatTime(a.toMin / 60, a.toMin % 60, AppDisplay.language)) }
                    }
                    if (pickFrom) TimePickerSheet(a.fromMin / 60, a.fromMin % 60, { pickFrom = false }) { h, m -> a = a.copy(fromMin = h * 60 + m); pickFrom = false }
                    if (pickTo) TimePickerSheet(a.toMin / 60, a.toMin % 60, { pickTo = false }) { h, m -> a = a.copy(toMin = h * 60 + m); pickTo = false }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("فقط بعضی روزهای هفته", "Only on some days"), Modifier.weight(1f))
                        Switch(a.days != 0, { on -> a = a.copy(days = if (on) 0x7F and (1 shl (java.time.DayOfWeek.FRIDAY.value - 1)).inv() else 0) })
                    }
                    if (a.days != 0) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        generateSequence(Dates.firstDayOfWeek(AppDisplay.calendar)) { it.plus(1) }.take(7).forEach { d ->
                            DayToggle(d, a.days and (1 shl (d.value - 1)) != 0, Modifier.weight(1f)) {
                                val next = a.days xor (1 shl (d.value - 1)); if (next != 0) a = a.copy(days = next)
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("زنگ تمام‌صفحه", "Full-screen alarm"), Modifier.weight(1f))
                        Switch(a.ring, { a = a.copy(ring = it) })
                    }
                    OutlinedTextField(a.note, { a = a.copy(note = it.take(1000)) }, Modifier.fillMaxWidth(), label = { Text(t("یادداشت (اختیاری)", "Note (optional)")) }, shape = RoundedCornerShape(14.dp))
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@SuppressLint("MissingPermission")
private fun currentLocation(context: Context): GeoPoint? {
    Places.lastFix?.let { return GeoPoint(it.latitude, it.longitude) }
    if (!Places.hasLocation(context)) return null
    val lm = context.getSystemService(LocationManager::class.java)
    return listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }?.let { GeoPoint(it.latitude, it.longitude) }
}

/** OpenStreetMap with the chosen point and its circle; a tap picks a new point. */
@Composable
private fun PlaceMap(lat: Double, lng: Double, radius: Int, moveTo: GeoPoint?, onPick: (GeoPoint) -> Unit) {
    val context = LocalContext.current
    val primary = MaterialTheme.colorScheme.primary.toArgb()
    val pick by rememberUpdatedState(onPick)
    val map = remember {
        Configuration.getInstance().apply {
            userAgentValue = context.packageName
            osmdroidBasePath = java.io.File(context.cacheDir, "osmdroid")
            osmdroidTileCache = java.io.File(context.cacheDir, "osmdroid/tiles")
        }
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(15.0)
            controller.setCenter(GeoPoint(lat, lng))
            overlays.add(MapEventsOverlay(object : MapEventsReceiver {
                override fun singleTapConfirmedHelper(p: GeoPoint): Boolean { pick(p); return true }
                override fun longPressHelper(p: GeoPoint): Boolean { pick(p); return true }
            }))
        }
    }
    DisposableEffect(Unit) { map.onResume(); onDispose { map.onPause(); map.onDetach() } }
    LaunchedEffect(moveTo) { moveTo?.let { map.controller.animateTo(it) } }
    AndroidView({ map }, Modifier.fillMaxSize()) { m ->
        m.overlays.removeAll { it is Marker || it is Polygon }
        val center = GeoPoint(lat, lng)
        m.overlays.add(Polygon(m).apply {
            points = Polygon.pointsAsCircle(center, radius.toDouble())
            fillPaint.color = (primary and 0x00FFFFFF) or 0x33000000
            outlinePaint.color = primary
            outlinePaint.strokeWidth = 4f
            setOnClickListener { _, _, p -> pick(p); true }
        })
        m.overlays.add(Marker(m).apply { position = center; setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM); setOnMarkerClickListener { _, _ -> true } })
        m.invalidate()
    }
}

/** Settings → Features: the experimental location reminders (shown only after the hidden switch). */
@Composable
fun PlacesPluginCard() {
    val context = LocalContext.current
    val on = rememberPluginOn(Plugin.PLACES)
    SettingsCard(t("یادآور مکانی (آزمایشی)", "Location reminders (experimental)"), Icons.Rounded.Place,
        summary = t("وقتی به جایی رسیدی یا از آن رفتی", "When you get to a place or leave it"), collapsible = true, startExpanded = on) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t("یادآور مکانی روشن باشد", "Turn on location reminders"), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(on, { Plugins.setEnabled(context, Plugin.PLACES, it) })
        }
        Text(t("جا را روی نقشه انتخاب کن، شعاعش را بگو و اینکه وقتی رسیدی یا رفتی، همان لحظه یا چند دقیقه بعد یادت بیندازم. از «ابزارها» باز می‌شود. موقعیتت فقط روی گوشی می‌ماند؛ فقط برای جست‌وجوی نام مکان و نشانی، همان نقطه یا متن به سرور یادیمو می‌رود.",
            "Pick the place on the map, its radius, and whether to remind you when you arrive or leave, right away or later. Open it from Tools. Your location stays on the phone; only a searched name or a picked point goes to Yadimo's server for the address."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The admin's hidden menu: experimental features. */
@Composable
fun LabsCard() {
    val context = LocalContext.current
    var labs by remember { mutableStateOf(Places.labs(context)) }
    SettingsCard(t("قابلیت‌های آزمایشی", "Experimental features"), Icons.Rounded.Science) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t("یادآور مکانی", "Location reminders"), style = MaterialTheme.typography.bodyLarge)
                Text(t("در «ابزارها» و «قابلیت‌ها» نشان داده شود.", "Show it in Tools and Features."), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(labs, { labs = it; Places.setLabs(context, it) })
        }
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t("ظاهر شیشه‌ای (حس iOS)", "Glass look (iOS feel)"), style = MaterialTheme.typography.bodyLarge)
                Text(t("سطح‌های مات و شفاف روی پس‌زمینهٔ رنگی، رنگ‌های iOS، نوار پایین شناور، قاب گرد پروفایل. روشن و تیره هر دو.",
                    "Frosted translucent surfaces over a soft colourful backdrop, iOS colours, a floating tab bar, a round profile frame. Light and dark."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(AppDisplay.glass, { Prefs.setGlass(context, it); AppDisplay.glass = it })
        }
    }
}
