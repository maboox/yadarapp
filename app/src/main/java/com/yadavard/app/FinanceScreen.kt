@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)

package com.yadavard.app

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private val Green = Color(0xFF2E9E5B)
private val Red = Color(0xFFE5484D)

/**
 * Money: the month at a glance (income, expense, what is left, where it went, how it went day by day) and the list
 * of entries, with a quick box, a form to add or change an entry, and a CSV export. Opened from the 💰 button on Home.
 * [initialDraft]: an entry from the assistant's card to correct (it is not saved until you save it here).
 */
@Composable
fun FinanceScreen(initialDraft: Txn?, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }
    val cal = AppDisplay.calendar
    val fa = AppDisplay.language == AppLanguage.FA
    val changes by Finance.changes.collectAsState()
    var anchor by remember { mutableStateOf(Dates.monthStart(LocalDate.now(zone), cal)) }
    var breakdownIncome by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(initialDraft) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var quick by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    val from = Dates.startOfDay(anchor, zone)
    val to = Dates.startOfDay(Dates.shiftMonth(anchor, 1, cal), zone)
    val prevFrom = Dates.startOfDay(Dates.shiftMonth(anchor, -1, cal), zone)
    val month by produceState(emptyList<Txn>(), from, changes) { value = withContext(Dispatchers.IO) { Finance.all(context, from, to) } }
    val prevExpense by produceState(0L, from, changes) { value = withContext(Dispatchers.IO) { Finance.sum(Finance.all(context, prevFrom, from), false) } }
    BackHandler(onBack = onClose)

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(Finance.csv(context, Finance.everything(context)).toByteArray()) } }.isSuccess
            }
            Toast.makeText(context, if (ok) t("فایل ذخیره شد ✓", "File saved ✓") else t("ذخیره نشد", "Could not save"), Toast.LENGTH_SHORT).show()
        }
    }

    val income = Finance.sum(month, true)
    val expense = Finance.sum(month, false)
    val p = Dates.parts(anchor, cal)
    val days = Dates.monthLength(p.year, p.month, cal)
    val shown = remember(month, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) month else month.filter { it.note.lowercase().contains(q) || Finance.cat(context, it.category).let { c -> c.fa.contains(q) || c.en.lowercase().contains(q) } }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("بازگشت", "Back")) }
                    Text(t("دخل و خرج", "Money"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                        Icon(if (searching) Icons.Rounded.Close else Icons.Rounded.Search, t("جست‌وجو", "Search"))
                    }
                    IconButton(onClick = { showSettings = true }) { Icon(Icons.Rounded.Settings, t("تنظیمات", "Settings")) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, t("بیشتر", "More")) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text(t("خروجی CSV (همهٔ ماه‌ها)", "Export CSV (all months)")) }, {
                                menu = false; export.launch("yadimo-money.csv")
                            }, leadingIcon = { Icon(Icons.Rounded.Upload, null) })
                        }
                    }
                }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 110.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        // typed without the assistant: "۲۵۷ هزار اسنپ" opens the form filled in, to confirm
                        OutlinedTextField(quick, { quick = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(18.dp),
                            placeholder = { Text(t("بنویس: ۲۵۷ هزار اسنپ", "Type: 257 thousand taxi")) },
                            leadingIcon = { Icon(Icons.Rounded.Payments, null) },
                            trailingIcon = { IconButton(onClick = { quickAdd(context, quick) { editing = it; quick = "" } }) { Icon(Icons.Rounded.Add, t("افزودن", "Add")) } },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { quickAdd(context, quick) { editing = it; quick = "" } }))
                    }
                    if (searching) item {
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(18.dp),
                            placeholder = { Text(t("جست‌وجو در توضیحات و دسته‌ها", "Search notes and categories")) },
                            leadingIcon = { Icon(Icons.Rounded.Search, null) })
                    }
                    item { MonthSwitcher(Dates.monthName(p.month, cal, AppDisplay.language) + " " + n(p.year), onPrev = { anchor = Dates.shiftMonth(anchor, -1, cal) },
                        onNext = { anchor = Dates.shiftMonth(anchor, 1, cal) }) }
                    item { SummaryCard(income, expense, prevExpense, fa) }
                    if (month.isEmpty()) item { EmptyHint() }
                    else {
                        item { BreakdownCard(month, breakdownIncome, { breakdownIncome = it }, fa) { editing = it } }
                        if (expense > 0) item { DaysCard(month, days, p, cal, zone, fa) }
                        item { Text(t("ثبت‌ها", "Entries"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp)) }
                        val today = LocalDate.now(zone)
                        val byDay = shown.groupBy { Dates.localDate(it.at, zone) }.toSortedMap(compareByDescending<LocalDate> { it })
                        if (shown.isEmpty()) item { Text(t("چیزی پیدا نشد.", "Nothing found."), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        byDay.forEach { (day, list) ->
                            item(key = "d$day") {
                                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(Dates.friendlyDay(day, today, cal, AppDisplay.language), style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                                    val spent = Finance.sum(list, false)
                                    if (spent > 0) Text("−" + Money.format(spent, fa), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            items(list, key = { it.id }) { tx -> TxnRow(tx, fa) { editing = tx } }
                        }
                    }
                }
            }
            ExtendedFloatingActionButton(onClick = { editing = Txn(amount = 0) }, icon = { Icon(Icons.Rounded.Add, null) },
                text = { Text(t("ثبت دستی", "Add entry")) }, modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp))
        }
    }

    if (showSettings) PluginSettingsDialog(t("دخل و خرج", "money"), Plugin.FINANCE, { showSettings = false }, onClose) { FinanceCategoriesEditor() }
    editing?.let { tx ->
        TxnDialog(tx, onDismiss = { editing = null }, onSave = { saved ->
            editing = null
            scope.launch { withContext(Dispatchers.IO) { Finance.save(context, saved) } }
        }, onDelete = if (tx.id != 0L) ({
            editing = null
            scope.launch { withContext(Dispatchers.IO) { Finance.delete(context, tx) } }
            Toast.makeText(context, t("حذف شد", "Deleted"), Toast.LENGTH_SHORT).show()
        }) else null)
    }
}

private fun quickAdd(context: android.content.Context, text: String, open: (Txn) -> Unit) {
    val q = Money.parseQuick(text)
    if (q == null) { Toast.makeText(context, t("مبلغ را هم بنویس؛ مثلاً ۲۵۷ هزار اسنپ", "Include the amount, e.g. 257 thousand taxi"), Toast.LENGTH_LONG).show(); return }
    open(Txn(amount = q.amount, income = q.income, note = q.note, category = Finance.resolveCategory(context, q.note, null, null, q.income)))
}

@Composable
private fun MonthSwitcher(label: String, onPrev: () -> Unit, onNext: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // "back" and "forward" arrows turn with the layout direction, so the past is on the side where reading starts
        IconButton(onClick = onPrev) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("ماه قبل", "Previous month")) }
        Text(label, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        IconButton(onClick = onNext) { Icon(Icons.AutoMirrored.Rounded.ArrowForward, t("ماه بعد", "Next month")) }
    }
}

@Composable
private fun SummaryCard(income: Long, expense: Long, prevExpense: Long, fa: Boolean) {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val balance = income - expense
            Text(t("مانده این ماه", "Left this month"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text((if (balance < 0) "−" else "") + Money.format(Math.abs(balance), fa) + t(" تومان", " toman"), style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Black, color = if (balance < 0) Red else MaterialTheme.colorScheme.onSurface)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Mini(t("درآمد", "Income"), "＋" + Money.format(income, fa), Green, Modifier.weight(1f))
                Mini(t("هزینه", "Spent"), "−" + Money.format(expense, fa), Red, Modifier.weight(1f))
            }
            if (prevExpense > 0 && expense > 0) {
                val pct = ((expense - prevExpense) * 100.0 / prevExpense).toInt()
                Text(when {
                    pct > 0 -> t("هزینه نسبت به ماه قبل ${n(pct)}٪ بیشتر است", "Spending is $pct% more than last month")
                    pct < 0 -> t("هزینه نسبت به ماه قبل ${n(-pct)}٪ کمتر است 👏", "Spending is ${-pct}% less than last month 👏")
                    else -> t("هزینه مثل ماه قبل است", "Spending is the same as last month")
                }, style = MaterialTheme.typography.bodySmall, color = if (pct > 0) Red else Green)
            }
        }
    }
}

@Composable
private fun Mini(label: String, value: String, color: Color, modifier: Modifier) {
    Surface(modifier, shape = RoundedCornerShape(16.dp), color = color.copy(alpha = .12f)) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = color)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun EmptyHint() {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("💸", fontSize = 44.sp)
            Text(t("این ماه هنوز چیزی ثبت نشده", "Nothing this month yet"), style = MaterialTheme.typography.titleMedium)
            Text(t("به دستیار بگو «۲۵۷ هزار اسنپ دادم»، یا در کادر بالا بنویس، یا با «ثبت دستی» وارد کن.\nثبت با صدا نیاز به ورود به حساب دارد؛ ثبت دستی رایگان است.",
                "Tell the assistant “I paid 257 thousand for a taxi”, type in the box above, or use Add entry.\nVoice needs a signed-in account; manual entry is free."),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

/** Where the money went (or came from): a ring and the list of categories with their share. */
@Composable
private fun BreakdownCard(month: List<Txn>, incomeView: Boolean, onSwitch: (Boolean) -> Unit, fa: Boolean, onOpen: (Txn) -> Unit) {
    val context = LocalContext.current
    // tapping a category opens the entries filed under it, right there
    var open by remember(incomeView) { mutableStateOf<String?>(null) }
    val zone = remember { ZoneId.systemDefault() }
    val rows = remember(month, incomeView) {
        month.filter { it.income == incomeView }.groupBy { it.category }.map { (k, v) -> k to v.sumOf { it.amount } }.sortedByDescending { it.second }
    }
    val total = rows.sumOf { it.second }
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(!incomeView, { onSwitch(false) }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(t("خرج به تفکیک دسته", "Spending by category")) }
                SegmentedButton(incomeView, { onSwitch(true) }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(t("درآمد", "Income")) }
            }
            if (total == 0L) { Text(t("چیزی نیست.", "Nothing here."), color = MaterialTheme.colorScheme.onSurfaceVariant); return@Column }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val w = 26.dp.toPx(); var start = -90f
                        rows.forEach { (k, amount) ->
                            val sweep = 360f * amount / total
                            drawArc(Color(Finance.cat(context, k).color), start, (sweep - 1.5f).coerceAtLeast(0.5f), false,
                                Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w))
                            start += sweep
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(t("جمع", "Total"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(Money.format(total, fa), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                }
            }
            rows.forEach { (k, amount) ->
                val c = Finance.cat(context, k)
                val isOpen = open == k
                Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable { open = if (isOpen) null else k }.padding(vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (isOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(4.dp))
                        Text(c.emoji, fontSize = 18.sp); Spacer(Modifier.width(8.dp))
                        Text(Finance.name(c), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Money.format(amount, fa) + "  " + n(amount * 100 / total) + "٪".let { if (fa) it else "%" }, style = MaterialTheme.typography.labelLarge)
                    }
                    LinearProgressIndicator({ amount.toFloat() / total }, Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), color = Color(c.color),
                        trackColor = Color(c.color).copy(alpha = .15f))
                    if (isOpen) {
                        val entries = month.filter { it.category == k && it.income == incomeView }.sortedByDescending { it.at }
                        Text(t("${n(entries.size)} ثبت در این ماه", "${entries.size} entries this month"), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        entries.forEach { tx ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onOpen(tx) }
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(tx.note.ifBlank { Finance.name(c) }, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(Dates.formatDate(Dates.localDate(tx.at, zone), AppDisplay.calendar, AppDisplay.language, withYear = false, withWeekday = true),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(Money.format(tx.amount, fa), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Spending day by day: a bar for every day of the month, today's highlighted. */
@Composable
private fun DaysCard(month: List<Txn>, days: Int, p: Dates.Parts, cal: CalendarSystem, zone: ZoneId, fa: Boolean) {
    val perDay = remember(month, days) {
        LongArray(days).also { a -> month.filter { !it.income }.forEach { tx -> val d = Dates.parts(tx.at, zone, cal).day; if (d in 1..days) a[d - 1] += tx.amount } }
    }
    val max = (perDay.maxOrNull() ?: 0L).coerceAtLeast(1)
    val today = Dates.parts(LocalDate.now(zone), cal)
    val todayIndex = if (today.year == p.year && today.month == p.month) today.day - 1 else -1
    val bar = MaterialTheme.colorScheme.primary
    val dim = bar.copy(alpha = .35f)
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("هزینهٔ روزانه", "Spending by day"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Text(t("میانگین: ", "Average: ") + Money.format(perDay.sum() / (if (todayIndex >= 0) todayIndex + 1 else days), fa), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Canvas(Modifier.fillMaxWidth().height(96.dp)) {
                val w = size.width / days
                for (i in 0 until days) {
                    val h = (size.height * perDay[i] / max).coerceAtLeast(if (perDay[i] > 0) 4f else 1.5f)
                    drawRoundRect(if (i == todayIndex) bar else dim, Offset(i * w + w * .15f, size.height - h), Size(w * .7f, h), CornerRadius(3.dp.toPx()))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(1, (days + 1) / 2, days).forEach { Text(n(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
private fun TxnRow(tx: Txn, fa: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val c = Finance.cat(context, tx.category)
    Surface(onClick = onClick, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Color(c.color).copy(alpha = .18f)), contentAlignment = Alignment.Center) { Text(c.emoji, fontSize = 20.sp) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(tx.note.ifBlank { Finance.name(c) }, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (tx.note.isNotBlank()) Text(Finance.name(c), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text((if (tx.income) "＋" else "−") + Money.format(tx.amount, fa), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                color = if (tx.income) Green else Red)
        }
    }
}

/** Add or change an entry: amount, expense or income, category, a note and the day. */
@Composable
private fun TxnDialog(initial: Txn, onDismiss: () -> Unit, onSave: (Txn) -> Unit, onDelete: (() -> Unit)?) {
    val context = LocalContext.current
    val zone = remember { ZoneId.systemDefault() }
    val fa = AppDisplay.language == AppLanguage.FA
    var amountText by remember { mutableStateOf(if (initial.amount > 0) initial.amount.toString() else "") }
    var income by remember { mutableStateOf(initial.income) }
    var category by remember { mutableStateOf(initial.category) }
    var note by remember { mutableStateOf(initial.note) }
    var date by remember { mutableStateOf(Dates.localDate(initial.at, zone)) }
    var pickDate by remember { mutableStateOf(false) }
    var newCategory by remember { mutableStateOf(false) }
    var touched by remember { mutableStateOf(initial.id != 0L || initial.category != FinanceCats.default(initial.income)) }
    var categoriesTick by remember { mutableIntStateOf(0) }
    val amount = amountText.toLongOrNull() ?: 0L
    @Suppress("UNUSED_VARIABLE") val read = categoriesTick
    val cats = Finance.categories(context, income)
    // while typing the note of a new entry, the category follows what the note sounds like (or what you filed it under before)
    LaunchedEffect(note, income) { if (!touched) category = Finance.resolveCategory(context, note, null, null, income) }

    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) t("ثبت دخل یا خرج", "New entry") else t("ویرایش", "Edit entry")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(!income, { income = false; if (cats.none { it.key == category && !it.income }) category = FinanceCats.default(false) }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(t("هزینه", "Expense")) }
                    SegmentedButton(income, { income = true; if (cats.none { it.key == category && it.income }) category = FinanceCats.default(true) }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(t("درآمد", "Income")) }
                }
                OutlinedTextField(amountText, { amountText = Money.asciiDigits(it).filter { c -> c.isDigit() }.take(12) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(t("مبلغ (تومان)", "Amount (toman)")) }, shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = { if (amount > 0) Text(Money.format(amount, fa) + t(" تومان", " toman"), fontWeight = FontWeight.Bold) })
                Text(t("دسته", "Category"), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    cats.forEach { c ->
                        FilterChip(category == c.key, { category = c.key; touched = true }, { Text(c.emoji + " " + Finance.name(c)) })
                    }
                    AssistChip(onClick = { newCategory = true }, label = { Text(t("+ دستهٔ تازه", "+ New")) })
                }
                OutlinedTextField(note, { note = it.take(200) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), minLines = 1, maxLines = 3,
                    label = { Text(t("توضیحات", "Note")) }, placeholder = { Text(t("مثلاً اسنپ از میدان آزادی تا ونک", "e.g. taxi from A to B")) })
                OutlinedButton(onClick = { pickDate = true }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(Dates.friendlyDay(date, LocalDate.now(zone), AppDisplay.calendar, AppDisplay.language))
                }
                if (onDelete != null) TextButton(onClick = onDelete, modifier = Modifier.align(Alignment.End)) {
                    Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error); Spacer(Modifier.width(4.dp))
                    Text(t("حذف این ثبت", "Delete"), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = amount > 0, onClick = {
                val time = Instant.ofEpochMilli(initial.at).atZone(zone).toLocalTime()
                val at = Dates.at(date, time.hour, time.minute, zone)
                if (note.isNotBlank() && category != initial.category) Finance.learn(context, note, category)
                onSave(initial.copy(amount = amount, income = income, category = category, note = note.trim(), at = at))
            }) { Text(t("ذخیره", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("انصراف", "Cancel")) } })

    if (pickDate) DatePickerSheet(date, t("روز", "Day"), null, { pickDate = false }) { date = it; pickDate = false }
    if (newCategory) NewCategoryDialog(income, onDismiss = { newCategory = false }) { c -> category = c.key; touched = true; categoriesTick++; newCategory = false }
}

private val emojiChoices = listOf("📌", "☕", "🐱", "🎁", "👕", "🧴", "🔧", "✈️", "🎓", "💄", "🚗", "📱", "🏋️", "🍰", "👶", "💼")

@Composable
private fun NewCategoryDialog(income: Boolean, onDismiss: () -> Unit, onDone: (FCat) -> Unit) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var emoji by remember { mutableStateOf("📌") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(t("دستهٔ تازه", "New category")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it.take(30) }, singleLine = true, shape = RoundedCornerShape(14.dp), label = { Text(t("اسم دسته", "Name")) })
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(emojiChoices) { e ->
                        Box(Modifier.size(40.dp).clip(CircleShape).background(if (e == emoji) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { emoji = e }, contentAlignment = Alignment.Center) { Text(e, fontSize = 20.sp) }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onDone(Finance.addCategory(context, name, emoji, income)) }) { Text(t("ساختن", "Create")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("انصراف", "Cancel")) } })
}
