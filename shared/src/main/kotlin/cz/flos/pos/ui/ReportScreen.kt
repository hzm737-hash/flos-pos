package cz.flos.pos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.KeyboardType
import cz.flos.pos.data.CashKind
import cz.flos.pos.data.TipsOwner
import cz.flos.pos.data.CashState
import cz.flos.core.DailyReport
import cz.flos.core.Money
import cz.flos.core.PaymentMethod
import java.time.LocalDate

@Composable
fun ReportScreen(vm: PosViewModel) {
    var date by remember { mutableStateOf(LocalDate.now()) }
    var report by remember { mutableStateOf<DailyReport?>(null) }
    val sales by vm.recentSales.collectAsState()
    val settings by vm.settings.collectAsState()
    LaunchedEffect(date, sales) { report = vm.dailyReport(date) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { date = date.minusDays(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, tr("Předchozí den")) }
            Text("${date.dayOfMonth}. ${date.monthValue}. ${date.year}", style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = { date = date.plusDays(1) }, enabled = date < LocalDate.now()) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, tr("Další den"))
            }
        }
        val cash by vm.cashState.collectAsState()
        CashCard(vm, cash)
        TransfersCard(vm)
        val platform = cz.flos.pos.LocalPlatform.current
        val save = platform.rememberFileSaver("text/csv") { ok -> vm.notify(if (ok) tr("Soubor uložen") else tr("Soubor nebyl uložen")) }
        report?.let { r ->
            val overdue by vm.overdueParked.collectAsState()
            ReportBody(r, settings.vatPayer, overdue, settings.parkedAlertDays, onPrint = { vm.printReport(r) }, onExport = {
                // BOM first, so Excel opens the Czech letters right.
                save("uzaverka-" + r.date + ".csv", byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + r.csv(settings.vatPayer).toByteArray(Charsets.UTF_8))
            }, onEmail = { vm.emailReport(r) })
        }
    }
}

/** Cash in the drawer for the current shift, with deposits, withdrawals and the shift close. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CashCard(vm: PosViewModel, cash: CashState) {
    var dialog by remember { mutableStateOf<CashKind?>(null) }
    Card(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Payments, null, tint = MaterialTheme.colorScheme.primary)
                Text(tr("  Hotovost v pokladně"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                Text(Money.format(cash.inDrawer), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            if (cash.float != 0L) ReportRow(tr("Počáteční stav"), Money.format(cash.float))
            if (!cash.isOpen && cash.left != 0L) ReportRow(tr("Ponecháno v zásuvce z minulé směny"), Money.format(cash.left))
            ReportRow(tr("Hotovostní tržby"), Money.format(cash.sales))
            if (cash.refunds != 0L) ReportRow(tr("Storna v hotovosti"), Money.format(-cash.refunds))
            if (cash.cashIn != 0L) ReportRow(tr("Vklady"), Money.format(cash.cashIn))
            if (cash.cashOut != 0L) ReportRow(tr("Výběry"), Money.format(-cash.cashOut))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { dialog = CashKind.IN }) { Icon(Icons.Rounded.Add, null); Text(tr(" Vklad")) }
                FilledTonalButton(onClick = { dialog = CashKind.OUT }) { Icon(Icons.Rounded.Remove, null); Text(tr(" Výběr")) }
                // Only an open cash box can be closed; what came after the last close is counted in the next shift.
                if (cash.isOpen) Button(onClick = { dialog = CashKind.CLOSE }) { Icon(Icons.Rounded.Lock, null); Text(tr(" Uzavřít směnu")) }
            }
        }
    }
    dialog?.let { kind -> CashDialog(kind, cash, parked = if (kind == CashKind.CLOSE) vm.parkedWaiting(0, null) else emptyList(), onDismiss = { dialog = null }) { amount, second, note ->
        if (kind == CashKind.CLOSE) vm.closeShift(amount, second) else vm.cashMovement(kind, amount, note)
        dialog = null
    } }
}

@Composable
private fun CashDialog(kind: CashKind, cash: CashState, parked: List<cz.flos.core.ParkedLine> = emptyList(), onDismiss: () -> Unit, onConfirm: (Long, Long, String) -> Unit) {
    var amount by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val parsed = Money.parse(amount)
    val close = kind == CashKind.CLOSE
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(kind.label)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (close) ReportRow(tr("Očekáváno v pokladně"), Money.format(cash.expected), bold = true)
                // Parked bills are not in the drawer yet: shown so they can be checked, not counted.
                if (close) parked.filter { it.count > 0 }.forEach { p -> ReportRow(tr("Na parkovišti – není v zásuvce") + ": ${tr(p.title)} (${p.count})", Money.format(p.total)) }
                OutlinedTextField(amount, { amount = it }, singleLine = true,
                    label = { Text(if (close) tr("Spočítaná hotovost (Kč)") else tr("Částka (Kč)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                if (close) {
                    parsed?.let { ReportRow(tr("Rozdíl"), Money.format(it - cash.expected)) }
                    OutlinedTextField(second, { second = it }, singleLine = true,
                        label = { Text(tr("Nechat v pokladně na další směnu (Kč)")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                } else {
                    OutlinedTextField(note, { note = it }, singleLine = true, label = { Text(tr("Poznámka")) })
                }
            }
        },
        confirmButton = {
            TextButton(enabled = parsed != null && (close || parsed > 0), onClick = {
                onConfirm(parsed ?: 0, Money.parse(second) ?: 0, note)
            }) { Text(if (close) tr("Uzavřít směnu") else tr("Uložit")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Zrušit")) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportBody(r: DailyReport, vatPayer: Boolean, overdue: List<cz.flos.pos.data.SaleWithItems>, alertDays: Int, onPrint: () -> Unit, onExport: () -> Unit, onEmail: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Card(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(top = 12.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ReportRow(tr("Tržba celkem"), Money.format(r.total), bold = true)
                // Unpaid Parkoviště QR bills of the day count in the day's total: their money comes to the bank.
                r.parked.filter { it.counted && it.count > 0 }.forEach { p -> ReportRow("+ " + tr(p.title) + " – " + tr("čeká (%d)", p.count), Money.format(p.total)) }
                if (r.dayTotal != r.total) ReportRow(tr("Celkem za den"), Money.format(r.dayTotal), bold = true)
                ReportRow(tr("Počet účtenek"), r.receiptCount.toString())
                if (r.cancelledCount > 0) ReportRow(tr("Stornováno"), r.cancelledCount.toString())
                r.pizzas?.let { PizzaRows(it, tr("Zaplacené účtenky")) }
                Text(tr("Každý účet patří ke dni, kdy byl otevřen, i když se zaplatil později."),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                HorizontalDivider()
                PaymentMethod.entries.forEach { ReportRow(tr(it.label), Money.format(r.byPayment[it] ?: 0)) }
                if (r.tips != 0L) {
                    HorizontalDivider()
                    ReportRow(tr("Spropitné (mimo DPH)"), Money.format(r.tips), bold = true)
                    ReportRow(tr("Přijato celkem"), Money.format(r.total + r.tips))
                }
                // Why the drawer has more or less cash than this day: bills opened on one day and paid on another, tips, stornos.
                r.cash?.takeIf { it.differs }?.let { c ->
                    HorizontalDivider()
                    Text(tr("Hotovost – kontrola zásuvky"), fontWeight = FontWeight.Bold)
                    c.rows().forEach { (label, amount) -> ReportRow(tr(label), Money.format(amount)) }
                    ReportRow(tr("Přišlo v hotovosti"), Money.format(c.received), bold = true)
                }
                r.transfers?.let { t ->
                    HorizontalDivider()
                    Text(tr("QR platby a převody dne"), fontWeight = FontWeight.Bold)
                    ReportRow(tr("Banka potvrdila (%d)", t.confirmedCount), Money.format(t.confirmed))
                    ReportRow(tr("Čeká na banku (%d)", t.waitingCount), Money.format(t.waiting))
                    if (t.openCount > 0) ReportRow(tr("Neuhrazeno celkem (%d)", t.openCount), Money.format(t.open))
                    if (t.overdueCount > 0) Text(tr("Po splatnosti: %d účtenek za %s. Ověřte je v internetovém bankovnictví; když peníze nepřijdou, kontaktujte zákazníka nebo účtenku stornujte.",
                        t.overdueCount, Money.format(t.overdue)), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                // Both parkings: QR counted above, cash only shown.
                if (r.parked.isNotEmpty()) {
                    HorizontalDivider()
                    Text(tr("Parkoviště – čeká na platbu"), fontWeight = FontWeight.Bold)
                    r.parked.forEach { p ->
                        ReportRow("${tr(p.title)} (${p.count})" + " · " + (if (p.counted) tr("započteno") else tr("nezapočteno")), Money.format(p.total))
                    }
                }
                r.openOrders?.takeIf { it.count > 0 }?.let { o ->
                    HorizontalDivider()
                    ReportRow("${tr(o.title)} (${o.count}) · " + tr("nezapočteno"), Money.format(o.total))
                }
                if (overdue.isNotEmpty()) Text(tr("%d zaparkovaných účtů čeká déle než %d dní (%s). Zavolejte zákazníkům.", overdue.size, alertDays,
                    Money.format(overdue.sumOf { it.sale.total })), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.bodySmall)
                // Money that came today for bills of earlier days: not counted, they belong to their own day.
                if (r.olderPaidCount > 0 || (r.transfers?.lateCount ?: 0) > 0) {
                    HorizontalDivider()
                    Text(tr("Doplaceno dnes za starší účty"), fontWeight = FontWeight.Bold)
                    ReportRow(tr("Zaplaceno dnes (%d)", r.olderPaidCount), Money.format(r.olderPaid))
                    r.transfers?.takeIf { it.lateCount > 0 }?.let { ReportRow(tr("Z toho přišlo na banku (%d)", it.lateCount), Money.format(it.late)) }
                    Text(tr("Nezapočteno: patří ke dni, kdy byl účet otevřen."), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (r.shifts.isNotEmpty()) {
                    HorizontalDivider()
                    Text(tr("Směny dne"), fontWeight = FontWeight.Bold)
                    r.shifts.forEachIndexed { i, sh ->
                        ReportRow("${i + 1}. ${sh.label()}", sh.counted?.let { c ->
                            Money.format(c) + (sh.expected?.takeIf { it != c }?.let { e -> " (" + tr("rozdíl") + " " + Money.format(c - e) + ")" } ?: "")
                        } ?: tr("běží"))
                    }
                }
                if (vatPayer && r.byVat.isNotEmpty()) {
                    HorizontalDivider()
                    r.byVat.forEach {
                        ReportRow(tr("Základ %s", it.rate.label), Money.format(it.base))
                        ReportRow(tr("DPH %s", it.rate.label), Money.format(it.vat))
                    }
                }
            }
        }
        // What was sold that day: each item with its pieces, then the categories, then what still waits on the parkings.
        if (r.items.isNotEmpty()) ItemsCard(tr("Prodané položky"), r.items)
        if (r.byCategory.isNotEmpty()) Card(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(top = 12.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Podle kategorií"), fontWeight = FontWeight.Bold)
                r.byCategory.forEach { ReportRow(tr(it.label) + " · " + cz.flos.core.Qty.format(it.count) + " " + tr("ks"), Money.format(it.total)) }
            }
        }
        if (r.parkedItems.isNotEmpty()) ItemsCard(tr("Položky na parkovišti (čeká)"), r.parkedItems)
        FlowRow(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onPrint) {
                Icon(Icons.Filled.Print, null); Text(tr("  Vytisknout uzávěrku"))
            }
            FilledTonalButton(onClick = onExport) {
                Icon(Icons.Rounded.FileDownload, null); Text("  " + tr("Export do Excelu"))
            }
            FilledTonalButton(onClick = onEmail) {
                Icon(Icons.Rounded.Email, null); Text("  " + tr("Poslat e-mailem"))
            }
        }
    }
}

/** Items with their pieces: name, pieces (cancelled pieces in red) and amount. */
@Composable
internal fun ItemsCard(title: String, items: List<cz.flos.core.ShiftReport.ItemRow>) {
    Card(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontWeight = FontWeight.Bold)
            Row {
                Text(tr("Položka"), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                Text(tr("Ks"), Modifier.widthIn(min = 48.dp), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.widthIn(min = 12.dp))
                Text(tr("Celkem"), style = MaterialTheme.typography.labelMedium)
            }
            HorizontalDivider()
            items.forEach { i ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(i.name, Modifier.weight(1f))
                    Text(cz.flos.core.Qty.format(i.qty) + if (i.storno > 0) " (−" + cz.flos.core.Qty.format(i.storno) + ")" else "",
                        Modifier.widthIn(min = 48.dp), fontWeight = FontWeight.Bold, color = if (i.storno > 0) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified)
                    Spacer(Modifier.widthIn(min = 12.dp))
                    Text(Money.format(i.total))
                }
            }
            HorizontalDivider()
            ReportRow(tr("Kusů celkem"), cz.flos.core.Qty.format(cz.flos.core.Qty.norm(items.sumOf { it.qty })), bold = true)
        }
    }
}

@Composable
private fun ReportRow(label: String, value: String, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, fontWeight = if (bold) FontWeight.Bold else null)
        Spacer(Modifier.weight(1f))
        Text(value, fontWeight = if (bold) FontWeight.Bold else null)
    }
}

/** Transfers still waiting for their money and the monthly tax-free tips limit (7 % of revenue). */
@Composable
private fun TransfersCard(vm: PosViewModel) {
    val waiting by vm.waitingTransfers.collectAsState()
    val settings by vm.settings.collectAsState()
    val sales by vm.recentSales.collectAsState()
    var month by remember { mutableStateOf(0L to 0L) }
    LaunchedEffect(sales) { month = vm.monthTips() }
    val (tips, revenue) = month
    if (waiting.isEmpty() && tips == 0L) return
    Card(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (waiting.isNotEmpty()) {
                ReportRow(tr("Čeká na převod (%d účtenek)", waiting.size), Money.format(waiting.sumOf { it.transferMissing }), bold = true)
            }
            if (tips != 0L) {
                ReportRow(tr("Spropitné tento měsíc"), Money.format(tips), bold = true)
                if (settings.tipsOwner == TipsOwner.STAFF) {
                    val limit = revenue * 7 / 100
                    ReportRow(tr("Limit osvobození (7 %% tržby %s)", Money.format(revenue)), Money.format(limit))
                    if (tips > limit) {
                        Text(tr("Nad limit: %s – tato část se u zaměstnanců daní jako mzda.", Money.format(tips - limit)),
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    } else {
                        ReportRow(tr("Zbývá do limitu"), Money.format(limit - tips))
                    }
                }
            }
        }
    }
}

/** "Pizzy celkem" with the paid part and each parking. */
@Composable
internal fun PizzaRows(p: cz.flos.core.PizzaCount, soldLabel: String) {
    HorizontalDivider()
    ReportRow(tr("Pizzy celkem"), cz.flos.core.Qty.format(p.total) + " " + tr("ks"), bold = true)
    ReportRow("  " + soldLabel, cz.flos.core.Qty.format(p.sold) + " " + tr("ks"))
    ReportRow("  " + tr("Parkoviště QR") + " – " + tr("čeká"), cz.flos.core.Qty.format(p.parkedQr) + " " + tr("ks"))
    ReportRow("  " + tr("Parkoviště Hotově") + " – " + tr("čeká"), cz.flos.core.Qty.format(p.parkedCash) + " " + tr("ks"))
    if (p.countedBefore != 0.0) ReportRow("  " + tr("Z dřívější směny – nezapočteno"), cz.flos.core.Qty.format(p.countedBefore) + " " + tr("ks"))
}
