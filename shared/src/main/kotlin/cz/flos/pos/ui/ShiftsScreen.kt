package cz.flos.pos.ui

import androidx.compose.foundation.layout.Arrangement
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
 * "Uzávěrky směn": month tabs, one row per shift (opened bold, closed under it); tap a shift for its
 * closing report in cards: by document type, by payment method, the items sold and by category.
 */
@Composable
fun ShiftsScreen(vm: PosViewModel) {
    var spans by remember { mutableStateOf<List<PosViewModel.ShiftSpan>?>(null) }
    var chosen by remember { mutableStateOf<PosViewModel.ShiftSpan?>(null) }
    LaunchedEffect(Unit) { spans = vm.shiftSpans() }
    val zone = ZoneId.systemDefault()
    fun month(t: Long) = YearMonth.from(Instant.ofEpochMilli(t).atZone(zone))

    chosen?.let { s -> ShiftReportView(vm, s) { chosen = null }; return }

    val list = spans ?: emptyList()
    val months = (list.map { month(it.from) } + YearMonth.now()).distinct().sortedDescending()
    var selected by remember { mutableStateOf(YearMonth.now()) }
    val fmt = DateTimeFormatter.ofPattern("d. M. yyyy  H:mm")
    FlosBackground(Modifier.fillMaxSize(), watermark = false) {
        Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
                Text(tr("Uzávěrky podle směny"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 10.dp)) {
                    items(months) { m ->
                        FilterChip(selected = m == selected, onClick = { selected = m }, shape = RoundedCornerShape(50),
                            label = { Text(tr(MONTHS[m.monthValue - 1]) + if (m.year != YearMonth.now().year) " ${m.year}" else "", fontWeight = FontWeight.SemiBold) })
                    }
                }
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
}

@Composable
private fun ShiftReportView(vm: PosViewModel, span: PosViewModel.ShiftSpan, onBack: () -> Unit) {
    var report by remember { mutableStateOf<ShiftReport?>(null) }
    LaunchedEffect(span) { report = vm.shiftReport(span) }
    var filter by remember { mutableStateOf("") }
    var byName by remember { mutableStateOf(false) }
    val fmt = DateTimeFormatter.ofPattern("d. M. yyyy H:mm")
    val zone = ZoneId.systemDefault()
    FlosBackground(Modifier.fillMaxSize(), watermark = false) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Zpět")) }
                    Column(Modifier.weight(1f)) {
                        Text(tr("Uzávěrka směny"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(Instant.ofEpochMilli(span.from).atZone(zone).format(fmt) + " – " +
                            (span.to?.let { Instant.ofEpochMilli(it).atZone(zone).format(fmt) } ?: tr("teď")),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    report?.let { r -> IconButton(onClick = { vm.printShiftReport(r) }) { Icon(Icons.Rounded.Print, tr("Tisk")) } }
                }
                val r = report ?: run { Text(tr("Načítám…")); return@Column }
                ReportCard(tr("Podle typu dokladu a měny")) { r.byDocument.forEach { RowLine(tr(it.label), Qty.format(it.count), Money.format(it.total)) } }
                ReportCard(tr("Podle způsobu platby")) { r.byPayment.forEach { RowLine(tr(it.label), Qty.format(it.count), Money.format(it.total)) } }
                ReportCard(tr("Nejprodávanější položky")) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(filter, { filter = it }, singleLine = true, label = { Text(tr("Filtr")) }, modifier = Modifier.weight(1f))
                        FilterChip(selected = byName, onClick = { byName = !byName }, label = { Text("A–Z") }, shape = RoundedCornerShape(50))
                    }
                    Row(Modifier.padding(top = 6.dp)) {
                        Text(tr("Položka"), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                        Text(tr("Mn."), Modifier.width(52.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium)
                        Text(tr("Storno"), Modifier.width(56.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium)
                        Text(tr("DPH"), Modifier.width(48.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium)
                        Text(tr("Celkem"), Modifier.width(92.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium)
                    }
                    HorizontalDivider()
                    val items = r.items.filter { filter.isBlank() || Availability.key(it.name).contains(Availability.key(filter)) }
                        .let { if (byName) it.sortedBy { i -> Availability.key(i.name) } else it }
                    items.forEach { i ->
                        Row(Modifier.padding(vertical = 4.dp)) {
                            Text(i.name, Modifier.weight(1f))
                            Text(Qty.format(i.qty), Modifier.width(52.dp), textAlign = TextAlign.End, fontWeight = FontWeight.Bold)
                            Text(if (i.storno > 0) Qty.format(i.storno) else "", Modifier.width(56.dp), textAlign = TextAlign.End, color = MaterialTheme.colorScheme.error)
                            Text(i.vat.label, Modifier.width(48.dp), textAlign = TextAlign.End)
                            Text(Money.format(i.total), Modifier.width(92.dp), textAlign = TextAlign.End)
                        }
                    }
                }
                ReportCard(tr("Podle kategorie")) { r.byCategory.forEach { RowLine(tr(it.label), Qty.format(it.count), Money.format(it.total)) } }
                Surface(shape = RoundedCornerShape(18.dp), color = FlosColors.LapisDeep) {
                    Row(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(tr("Celkem"), color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(Money.format(r.total), color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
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
