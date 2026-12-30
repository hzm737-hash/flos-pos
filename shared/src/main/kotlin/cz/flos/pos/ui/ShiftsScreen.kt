package cz.flos.pos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import cz.flos.core.ShiftCashMove
import java.time.LocalDate
import java.time.LocalDateTime
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cz.flos.core.Availability
import cz.flos.core.Money
import cz.flos.core.Qty
import cz.flos.core.ShiftReport
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val MONTHS = listOf("Leden", "Únor", "Březen", "Duben", "Květen", "Červen", "Červenec", "Srpen", "Září", "Říjen", "Listopad", "Prosinec")

/**
 * "Přehledy": the shift closings by month (open and close time of each shift), a calendar for any
 * period and quick periods (today, this week…). A tap opens one long report: sales by hour, cash box
 * states, VAT, profitability, storno, cash movements, payments, items, categories and groups.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShiftsScreen(vm: PosViewModel) {
    var spans by remember { mutableStateOf<List<PosViewModel.ShiftSpan>?>(null) }
    var chosen by remember { mutableStateOf<PosViewModel.ShiftSpan?>(null) }
    LaunchedEffect(Unit) { spans = vm.shiftSpans() }
    val zone = ZoneId.systemDefault()
    fun month(t: Long) = YearMonth.from(Instant.ofEpochMilli(t).atZone(zone))
    fun startOf(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()

    InnerBack(enabled = chosen != null) { chosen = null }
    chosen?.let { s -> ShiftReportView(vm, s) { chosen = null }; return }

    var calendar by remember { mutableStateOf(false) }
    var quick by remember { mutableStateOf(false) }
    /** A period as a report: from the start of [from] to the end of [to] (or now, when it is today). */
    fun period(from: LocalDate, to: LocalDate) {
        val end = if (to >= LocalDate.now()) null else startOf(to.plusDays(1)) - 1
        chosen = PosViewModel.ShiftSpan(startOf(from), end)
    }

    val list = spans ?: emptyList()
    val months = (list.map { month(it.from) } + YearMonth.now()).distinct().sortedDescending()
    var selected by remember { mutableStateOf(YearMonth.now()) }
    val fmt = DateTimeFormatter.ofPattern("EEE d. M.  H:mm", if (I18n.language == Language.EN) java.util.Locale.ENGLISH else java.util.Locale.forLanguageTag("cs"))
    FlosBackground(Modifier.fillMaxSize(), watermark = false) {
        Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Přehled prodeje"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = { calendar = true }) { Icon(Icons.Rounded.CalendarMonth, tr("Vybrat období")) }
                    Box {
                        IconButton(onClick = { quick = true }) { Icon(Icons.Rounded.FilterList, tr("Rychlé období")) }
                        DropdownMenu(expanded = quick, onDismissRequest = { quick = false }) {
                            val today = LocalDate.now()
                            val monday = today.minusDays(today.dayOfWeek.value - 1L)
                            val first = today.withDayOfMonth(1)
                            listOf(
                                tr("Dnes") to (today to today),
                                tr("Včera") to (today.minusDays(1) to today.minusDays(1)),
                                tr("Tento týden") to (monday to today),
                                tr("Minulý týden") to (monday.minusWeeks(1) to monday.minusDays(1)),
                                tr("Tento měsíc") to (first to today),
                                tr("Minulý měsíc") to (first.minusMonths(1) to first.minusDays(1)),
                            ).forEach { (label, r) -> DropdownMenuItem(text = { Text(label) }, onClick = { quick = false; period(r.first, r.second) }) }
                        }
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    items(months) { m ->
                        FilterChip(selected = m == selected, onClick = { selected = m }, shape = RoundedCornerShape(50),
                            label = { Text(tr(MONTHS[m.monthValue - 1]) + if (m.year != YearMonth.now().year) " ${m.year}" else "", fontWeight = FontWeight.SemiBold) })
                    }
                }
                Text(tr("Uzávěrky podle směny"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = FlosColors.Lapis,
                    modifier = Modifier.padding(bottom = 6.dp))
                val shown = list.filter { month(it.from) == selected }
                if (spans == null) Text(tr("Načítám…"))
                else if (shown.isEmpty()) Text(tr("V tomto měsíci žádná směna."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(shown) { s ->
                        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp, onClick = { chosen = s }) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconBadge(Icons.Rounded.History, if (s.to == null) FlosColors.Success else FlosColors.Lapis, 40.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(Instant.ofEpochMilli(s.from).atZone(zone).format(fmt), fontWeight = FontWeight.Bold)
                                    Text(s.to?.let { Instant.ofEpochMilli(it).atZone(zone).format(fmt) } ?: tr("Směna běží"),
                                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (s.counted != null && s.expected != null && s.counted != s.expected)
                                    Text(tr("Rozdíl") + " " + Money.format(s.counted - s.expected), style = MaterialTheme.typography.labelMedium,
                                        color = if (s.counted < s.expected) MaterialTheme.colorScheme.error else FlosColors.Success)
                                Icon(Icons.Rounded.ChevronRight, null)
                            }
                        }
                    }
                }
            }
        }
    }

    if (calendar) {
        val state = rememberDateRangePickerState()
        DatePickerDialog(
            onDismissRequest = { calendar = false },
            confirmButton = {
                TextButton(enabled = state.selectedStartDateMillis != null, onClick = {
                    // The picker gives midnight UTC of the chosen days.
                    fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate()
                    val from = day(state.selectedStartDateMillis!!)
                    val to = state.selectedEndDateMillis?.let(::day) ?: from
                    calendar = false
                    period(from, to)
                }) { Text(tr("Zobrazit")) }
            },
            dismissButton = { TextButton(onClick = { calendar = false }) { Text(tr("Zrušit")) } },
        ) {
            DateRangePicker(state, modifier = Modifier.height(500.dp), title = { Text(tr("Vyberte období"), modifier = Modifier.padding(16.dp)) })
        }
    }
}

@Composable
private fun ShiftReportView(vm: PosViewModel, span: PosViewModel.ShiftSpan, onBack: () -> Unit) {
    var report by remember { mutableStateOf<ShiftReport?>(null) }
    LaunchedEffect(span) { report = vm.shiftReport(span) }
    val settings by vm.settings.collectAsState()
    var filter by remember { mutableStateOf("") }
    var byName by remember { mutableStateOf(false) }
    val fmt = DateTimeFormatter.ofPattern("d. M. yyyy H:mm")
    val zone = ZoneId.systemDefault()
    val platform = cz.flos.pos.LocalPlatform.current
    val save = platform.rememberFileSaver("text/csv") { ok -> vm.notify(if (ok) tr("Soubor uložen") else tr("Soubor nebyl uložen")) }
    FlosBackground(Modifier.fillMaxSize(), watermark = false) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Zpět")) }
                    Column(Modifier.weight(1f)) {
                        Text(tr("Přehled prodeje"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(Instant.ofEpochMilli(span.from).atZone(zone).format(fmt) + " – " +
                            (span.to?.let { Instant.ofEpochMilli(it).atZone(zone).format(fmt) } ?: tr("teď")),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    report?.let { r ->
                        IconButton(onClick = {
                            val name = "prehled-" + r.from.toLocalDate() + ".csv"
                            save(name, byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + r.csv().toByteArray(Charsets.UTF_8))
                        }) { Icon(Icons.Rounded.FileDownload, tr("Export do Excelu")) }
                        IconButton(onClick = { vm.printShiftReport(r) }) { Icon(Icons.Rounded.Print, tr("Tisk")) }
                        IconButton(onClick = { vm.emailShiftReport(r) }) { Icon(Icons.Rounded.Email, tr("Poslat e-mailem")) }
                    }
                }
                val r = report ?: run { Text(tr("Načítám…")); return@Column }

                // 1. Sales by hour.
                ReportCard(tr("Prodej podle hodin")) { HourChart(r.byHour) }

                // 2. Cash box: opened with how much, closed with how much counted.
                r.cash?.let { c ->
                    ReportCard(tr("Stavy pokladny")) {
                        val f = DateTimeFormatter.ofPattern("d. M. H:mm")
                        c.openedAt?.let { Pair4(tr("Otevřeno"), it.format(f), tr("Počáteční stav"), c.float?.let { Money.format(it) } ?: "–") }
                        c.closedAt?.let { Pair4(tr("Uzavřeno"), it.format(f), tr("Spočítáno"), c.counted?.let { Money.format(it) } ?: "–") }
                            ?: Text(tr("Pokladna zatím není uzavřená."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val counted = c.counted
                        val expected = c.expected
                        if (counted != null && expected != null) TwoCol(tr("Rozdíl"), Money.format(counted - expected), bold = true,
                            color = if (counted < expected) MaterialTheme.colorScheme.error else FlosColors.Success)
                    }
                }

                // 3. VAT.
                ReportCard(tr("Prodej podle DPH")) {
                    TableHead(tr("Sazba"), tr("Základ"), tr("DPH"), tr("Celkem"))
                    r.vat.forEach { v -> TableRow(v.rate.label, Money.format(v.base, ""), Money.format(v.vat, ""), Money.format(v.gross, "")) }
                    HorizontalDivider()
                    TableRow(tr("Celkem"), Money.format(r.base, ""), Money.format(r.vatTotal, ""), Money.format(r.vat.sumOf { it.gross }, ""), bold = true)
                    if (!settings.vatPayer) Text(tr("Nejste plátce DPH – částky jsou bez rozpisu daně."), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                // 4. Profitability: what the receipts brought.
                ReportCard(tr("Ziskovost")) {
                    TwoCol(tr("Tržba celkem"), Money.format(r.total), bold = true)
                    TwoCol(tr("Tržba bez DPH"), Money.format(r.base))
                    TwoCol(tr("Počet účtenek"), r.receipts.toString())
                    TwoCol(tr("Průměrná účtenka"), Money.format(r.average))
                    Text(tr("Marže se ukáže, až budou u produktů nákupní ceny."), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                // 5. Storno and refunds.
                ReportCard(tr("Storno a refundace")) {
                    RowLine(tr("Stornované účtenky"), Qty.format(r.cancelled.count), Money.format(r.cancelled.total))
                    RowLine(tr("Refundace"), Qty.format(r.refunds.count), Money.format(r.refunds.total))
                }

                // 6. Cash movements.
                ReportCard(tr("Pokladní pohyby")) {
                    if (r.cashMoves.isEmpty()) Text(tr("Žádné vklady ani výběry."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    r.cashMoves.forEach { m -> CashMoveRow(m) }
                    if (r.cashMoves.isNotEmpty()) { HorizontalDivider(); TwoCol(tr("Celkem"), Money.format(r.cashMoves.sumOf { it.amount }), bold = true) }
                }

                // 7. Payment methods.
                ReportCard(tr("Podle způsobu platby")) { r.byPayment.forEach { RowLine(tr(it.label), Qty.format(it.count), Money.format(it.total)) } }
                // Right under the payment methods: both parkings, always shown. Unpaid bills, for checking only, not in the takings.
                ReportCard(tr("Parkoviště – čeká na platbu")) {
                    r.parked.forEach { p -> RowLine(tr(p.title) + " · " + (if (p.counted) tr("započteno") else tr("nezapočteno")), p.count.toString(), Money.format(p.total)) }
                    Text(tr("Parkoviště QR se počítá do celkem (peníze přijdou na banku), Parkoviště Hotově jen pro kontrolu. Účtenka vznikne až po zaplacení."),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    r.openOrders?.takeIf { it.count > 0 }?.let { o -> RowLine(tr(o.title) + " · " + tr("nezapočteno"), o.count.toString(), Money.format(o.total)) }
                }
                r.pizzas?.let { p -> ReportCard(tr("Pizzy")) { PizzaRows(p, tr("Zaplacené účtenky")) } }

                // 8. Best-selling items.
                ReportCard(tr("Nejprodávanější položky")) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(filter, { filter = it }, singleLine = true, label = { Text(tr("Filtr")) }, modifier = Modifier.weight(1f))
                        FilterChip(selected = byName, onClick = { byName = !byName }, label = { Text("A–Z") }, shape = RoundedCornerShape(50))
                    }
                    Row(Modifier.padding(top = 6.dp)) {
                        Text(tr("Položka"), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                        Text(tr("Mn."), Modifier.width(48.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium)
                        Text(tr("Storno"), Modifier.width(52.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium)
                        Text(tr("DPH"), Modifier.width(44.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium)
                        Text(tr("Celkem"), Modifier.width(88.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium)
                    }
                    HorizontalDivider()
                    val items = r.items.filter { filter.isBlank() || Availability.key(it.name).contains(Availability.key(filter)) }
                        .let { if (byName) it.sortedBy { i -> Availability.key(i.name) } else it }
                    items.forEach { i ->
                        Row(Modifier.padding(vertical = 4.dp)) {
                            Text(i.name, Modifier.weight(1f))
                            Text(Qty.format(i.qty), Modifier.width(48.dp), textAlign = TextAlign.End, fontWeight = FontWeight.Bold)
                            Text(if (i.storno > 0) Qty.format(i.storno) else "", Modifier.width(52.dp), textAlign = TextAlign.End, color = MaterialTheme.colorScheme.error)
                            Text(i.vat.label, Modifier.width(44.dp), textAlign = TextAlign.End)
                            Text(Money.format(i.total, ""), Modifier.width(88.dp), textAlign = TextAlign.End)
                        }
                    }
                }

                // 8b. What still waits on the parkings: each item with its pieces.
                if (r.parkedItems.isNotEmpty()) ReportCard(tr("Položky na parkovišti (čeká)")) {
                    r.parkedItems.forEach { i -> RowLine(i.name, Qty.format(i.qty), Money.format(i.total)) }
                }

                // 9. Categories.
                ReportCard(tr("Podle kategorií")) { r.byCategory.forEach { RowLine(tr(it.label), Qty.format(it.count), Money.format(it.total)) } }

                // 10. Groups: document type, service type and who served.
                ReportCard(tr("Podle skupin")) {
                    Text(tr("Typ dokladu"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    r.byDocument.forEach { RowLine(tr(it.label), Qty.format(it.count), Money.format(it.total)) }
                    if (r.byService.any { it.label != "Bez typu služby" }) {
                        Text(tr("Typ služby"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        r.byService.forEach { RowLine(tr(it.label), Qty.format(it.count), Money.format(it.total)) }
                    }
                    if (r.byCashier.any { it.label != "Bez obsluhy" }) {
                        Text(tr("Obsluha"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        r.byCashier.forEach { RowLine(tr(it.label), Qty.format(it.count), Money.format(it.total)) }
                    }
                }

                Surface(shape = RoundedCornerShape(18.dp), color = FlosColors.LapisDeep) {
                    Row(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(tr("Celkem"), color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(Money.format(r.total), color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
                // Parkoviště QR bills an earlier shift already counted while they waited: taken off, so no money is counted twice.
                if (r.countedBefore.count > 0) RowLine("− " + tr(r.countedBefore.label), Qty.format(r.countedBefore.count), Money.format(-r.countedBefore.total))
                if (r.grandTotal != r.total) Surface(shape = RoundedCornerShape(18.dp), color = FlosColors.GoldDeep) {
                    Row(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(tr("Celkem vč. Parkoviště QR"), color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(Money.format(r.grandTotal), color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

/**
 * Bars for the hours of the day. Only the hours with sales (and one around them) are drawn; the scale
 * on the left uses round numbers (e.g. 0 / 500 / 1 000 Kč), never something like 886,6667.
 */
@Composable
private fun HourChart(byHour: List<Long>) {
    val firstHour = byHour.indexOfFirst { it != 0L }
    if (firstHour < 0) { Text(tr("Žádný prodej."), color = MaterialTheme.colorScheme.onSurfaceVariant); return }
    val lastHour = byHour.indexOfLast { it != 0L }
    val hours = (firstHour - 1).coerceAtLeast(0)..(lastHour + 1).coerceAtMost(23)
    val top = niceCeiling(byHour.maxOrNull() ?: 0L)
    val steps = listOf(top, top / 2, 0L)
    Row(Modifier.fillMaxWidth().height(170.dp)) {
        Column(Modifier.fillMaxHeight().padding(end = 6.dp, bottom = 18.dp), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.End) {
            steps.forEach { Text(axisLabel(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Row(Modifier.weight(1f).fillMaxHeight().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            hours.forEach { h ->
                val v = byHour[h].coerceAtLeast(0L)
                Column(Modifier.width(26.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                        val f = if (top > 0) (v.toFloat() / top).coerceIn(0f, 1f) else 0f
                        if (f > 0f) Box(Modifier.fillMaxWidth().fillMaxHeight(f.coerceAtLeast(0.02f))
                            .background(FlosColors.Turquoise, RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)))
                    }
                    Text("$h", style = MaterialTheme.typography.labelSmall, maxLines = 1, modifier = Modifier.height(18.dp))
                }
            }
        }
    }
}

/** The next round number at or above [haler] for a chart scale, in haléře of whole Kč. */
internal fun niceCeiling(haler: Long): Long {
    val kc = (haler + 99) / 100
    if (kc <= 0) return 100
    var p = 1L
    while (p * 10 <= kc) p *= 10
    // 1, 2, 5 or 10 × 10ⁿ: half of each is still a round number for the middle line.
    return listOf(1L, 2L, 5L, 10L).map { it * p }.first { it >= kc } * 100
}

private fun axisLabel(haler: Long): String {
    val kc = haler / 100
    return when {
        kc >= 10_000 -> tr("%d tis.", kc / 1000)
        else -> Money.format(kc * 100, "").substringBefore(',')
    }
}

@Composable
private fun Pair4(label: String, time: String, what: String, amount: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontWeight = FontWeight.SemiBold)
            Text(time, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(what, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(amount, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CashMoveRow(m: ShiftCashMove) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(tr(m.kind) + if (m.note.isNotBlank()) " – " + m.note else "", maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(m.at.format(DateTimeFormatter.ofPattern("d. M. H:mm")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(Money.format(m.amount), fontWeight = FontWeight.Bold, color = if (m.amount < 0) MaterialTheme.colorScheme.error else Color.Unspecified)
    }
}

@Composable
private fun TwoCol(label: String, value: String, bold: Boolean = false, color: Color = Color.Unspecified) {
    Row {
        Text(label, Modifier.weight(1f), fontWeight = if (bold) FontWeight.Bold else null)
        Text(value, fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold, color = color)
    }
}

@Composable
private fun TableHead(a: String, b: String, c: String, d: String) {
    Row {
        Text(a, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
        listOf(b, c, d).forEach { Text(it, Modifier.width(84.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium) }
    }
}

@Composable
private fun TableRow(a: String, b: String, c: String, d: String, bold: Boolean = false) {
    Row(Modifier.padding(vertical = 2.dp)) {
        Text(a, Modifier.weight(1f), fontWeight = if (bold) FontWeight.Bold else null)
        listOf(b, c, d).forEach { Text(it, Modifier.width(84.dp), textAlign = TextAlign.End, fontWeight = if (bold) FontWeight.Bold else null) }
    }
}

@Composable
private fun ReportCard(title: String, content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = FlosColors.LapisDeep)
            content()
        }
    }
}

@Composable
private fun RowLine(label: String, count: String, total: String) {
    Row {
        Text(label, Modifier.weight(1f))
        Text(count + "×", Modifier.width(56.dp), textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(total, Modifier.width(110.dp), textAlign = TextAlign.End, fontWeight = FontWeight.Bold)
    }
}
