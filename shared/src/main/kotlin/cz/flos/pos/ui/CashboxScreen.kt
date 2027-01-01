package cz.flos.pos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoveToInbox
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.RemoveCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.flos.core.Money
import cz.flos.pos.data.CashKind
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * "Pokladna": the cash in the drawer and whether the cash box is open, then big action cards:
 * open the cash box (start of the shift/day), open the drawer, and while open: cash in, cash out
 * and close the cash box (shift close with the printed report).
 */
@Composable
fun CashboxScreen(vm: PosViewModel, open: (Screen) -> Unit) {
    val cash by vm.cashState.collectAsState()
    var dialog by remember { mutableStateOf<CashKind?>(null) }
    val fmt = DateTimeFormatter.ofPattern("d. M. H:mm")
    FlosBackground(Modifier.fillMaxSize(), watermark = false) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("Pokladna"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

                // Status: cash in the drawer, open or closed.
                Surface(shape = RoundedCornerShape(22.dp), color = (if (cash.isOpen) FlosColors.Success else FlosColors.Gold).copy(alpha = 0.18f)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(Icons.Rounded.Payments, if (cash.isOpen) FlosColors.Success else FlosColors.GoldDeep, 48.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(tr("Stav hotovosti v pokladně"), fontWeight = FontWeight.Bold)
                                Text(if (cash.isOpen) tr("Pokladna je otevřená") else tr("Pokladna je uzavřená"),
                                    color = if (cash.isOpen) FlosColors.Success else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(Money.format(cash.inDrawer), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        }
                        if (cash.since > 0) Text(tr("Od poslední uzávěrky %s", Instant.ofEpochMilli(cash.since).atZone(ZoneId.systemDefault()).format(fmt)),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        // Several shifts a day: open, close, open again… Today's shifts, oldest first.
                        var today by remember { mutableStateOf<List<PosViewModel.ShiftSpan>>(emptyList()) }
                        androidx.compose.runtime.LaunchedEffect(cash) {
                            val start = java.time.LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                            today = vm.shiftSpans().filter { (it.to ?: Long.MAX_VALUE) >= start }.sortedBy { it.from }
                        }
                        if (today.isNotEmpty()) {
                            val hm = DateTimeFormatter.ofPattern("H:mm")
                            Text(tr("Směny dnes: %d", today.size), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            today.forEachIndexed { i, sp ->
                                val from = Instant.ofEpochMilli(sp.from).atZone(ZoneId.systemDefault()).format(hm)
                                val to = sp.to?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(hm) } ?: tr("běží")
                                Text("${i + 1}. $from – $to" + (sp.counted?.let { " · " + Money.format(it) } ?: ""),
                                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (!cash.isOpen) {
                            if (cash.left > 0) CashLine(tr("Ponecháno v zásuvce z minulé směny"), cash.left)
                            if (cash.sales != 0L || cash.refunds != 0L) {
                                CashLine(tr("Hotovost přijatá po uzavření"), cash.sales - cash.refunds)
                                Text(tr("Započítá se do příští směny. Pokladnu otevřete tlačítkem Otevřít pokladnu."),
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (cash.isOpen) {
                            CashLine(tr("Počáteční stav"), cash.float)
                            CashLine(tr("Hotovostní tržby"), cash.sales)
                            if (cash.refunds != 0L) CashLine(tr("Storna v hotovosti"), -cash.refunds)
                            if (cash.cashIn != 0L) CashLine(tr("Vklady"), cash.cashIn)
                            if (cash.cashOut != 0L) CashLine(tr("Výběry"), -cash.cashOut)
                        }
                    }
                }

                // The actions, two per row.
                val actions = buildList {
                    if (!cash.isOpen) add(Action(tr("Otevřít pokladnu"), tr("Začátek nové směny nebo prodejního dne"), Icons.Rounded.LockOpen, FlosColors.Success) { dialog = CashKind.FLOAT })
                    add(Action(tr("Otevřít pokladní zásuvku"), tr("Bez prodeje, jen otevře zásuvku"), Icons.Rounded.MoveToInbox, FlosColors.Sky) { vm.openDrawer() })
                    if (cash.isOpen) {
                        add(Action(tr("Vklad"), tr("Peníze vložené do pokladny"), Icons.Rounded.AddCircle, FlosColors.Basil) { dialog = CashKind.IN })
                        add(Action(tr("Výběr"), tr("Peníze vybrané z pokladny"), Icons.Rounded.RemoveCircle, FlosColors.Tomato) { dialog = CashKind.OUT })
                        add(Action(tr("Uzavřít pokladnu"), tr("Spočítat hotovost a vytisknout uzávěrku směny"), Icons.Rounded.Lock, FlosColors.LapisDeep) { dialog = CashKind.CLOSE })
                    }
                    add(Action(tr("Přehledy"), tr("Uzávěrky podle směny"), Icons.Rounded.History, FlosColors.Turquoise) { open(Screen.SHIFTS) })
                    add(Action(tr("Denní uzávěrka"), tr("Tržby dne a tisk"), Icons.Rounded.Insights, FlosColors.Lapis) { open(Screen.REPORT) })
                }
                actions.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { a -> ActionCard(a, Modifier.weight(1f)) }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }

    dialog?.let { kind ->
        CashboxDialog(kind, cash.expected, left = cash.left, parked = if (kind == CashKind.CLOSE) vm.parkedWaiting(0, null) else emptyList(), onDismiss = { dialog = null }) { amount, leave, note ->
            when (kind) {
                CashKind.FLOAT -> vm.openShift(amount)
                CashKind.CLOSE -> vm.closeShift(amount, leave)
                else -> vm.cashMovement(kind, amount, note)
            }
            dialog = null
        }
    }
}

private class Action(val title: String, val sub: String, val icon: ImageVector, val color: Color, val onClick: () -> Unit)

@Composable
private fun ActionCard(a: Action, modifier: Modifier) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f), shadowElevation = 1.dp,
        onClick = a.onClick, modifier = modifier.height(132.dp)) {
        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            IconBadge(a.icon, a.color, 44.dp)
            Text(a.title, fontWeight = FontWeight.Bold, maxLines = 2)
            Text(a.sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
    }
}

@Composable
private fun CashLine(label: String, amount: Long) {
    Row {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(Money.format(amount), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * FLOAT: the change money put in at the start. IN / OUT: an amount and a note.
 * CLOSE: the cash counted and what stays for the next shift (a shift report is printed).
 */
@Composable
private fun CashboxDialog(kind: CashKind, expected: Long, left: Long = 0, parked: List<cz.flos.core.ParkedLine> = emptyList(), onDismiss: () -> Unit, onConfirm: (Long, Long, String) -> Unit) {
    // Opening offers what the last close left in the drawer; it can be changed.
    var amount by remember { mutableStateOf(if (kind == CashKind.FLOAT && left > 0) Money.format(left, "").trim() else "") }
    var leave by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val parsed = Money.parse(amount)
    val closing = kind == CashKind.CLOSE
    val title = when (kind) {
        CashKind.FLOAT -> tr("Otevřít pokladnu")
        CashKind.CLOSE -> tr("Uzavřít pokladnu")
        else -> tr(kind.label)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (closing) Text(tr("Očekáváno v pokladně") + ": " + Money.format(expected), fontWeight = FontWeight.Bold)
                // Parked bills are not in the drawer yet: shown so they can be checked, not counted.
                if (closing) parked.filter { it.count > 0 }.forEach { p ->
                    Text(tr("Na parkovišti – není v zásuvce") + ": ${tr(p.title)} (${p.count}) " + Money.format(p.total),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedTextField(amount, { amount = it }, singleLine = true,
                    label = { Text(when (kind) {
                        CashKind.FLOAT -> tr("Počáteční stav – drobné v pokladně (Kč)")
                        CashKind.CLOSE -> tr("Spočítaná hotovost (Kč)")
                        else -> tr("Částka (Kč)")
                    }) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                when (kind) {
                    CashKind.CLOSE -> {
                        parsed?.let { Text(tr("Rozdíl") + ": " + Money.format(it - expected)) }
                        OutlinedTextField(leave, { leave = it }, singleLine = true, label = { Text(tr("Nechat v pokladně na další směnu (Kč)")) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                        Text(tr("Vytiskne se uzávěrka směny. Pokladna zůstane zavřená, dokud ji znovu neotevřete."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    CashKind.IN, CashKind.OUT -> OutlinedTextField(note, { note = it }, singleLine = true, label = { Text(tr("Poznámka")) })
                    else -> {}
                }
            }
        },
        confirmButton = {
            Button(enabled = parsed != null && (parsed > 0 || parsed == 0L && (closing || kind == CashKind.FLOAT)), onClick = { onConfirm(parsed ?: 0, Money.parse(leave) ?: 0, note) }) {
                Text(when (kind) {
                    CashKind.FLOAT -> tr("Otevřít")
                    CashKind.CLOSE -> tr("Uzavřít")
                    else -> tr("Uložit")
                })
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Zrušit")) } },
    )
}
