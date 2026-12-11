package cz.flos.pos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.flos.core.Money
import cz.flos.core.ParkedBills
import cz.flos.core.PaymentMethod
import cz.flos.pos.data.SaleWithItems
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * [kind] null = T-Park: both parkings together, with each parking's total and the sum, and the bills
 * cancelled today below them, struck out (cancelling is done bill by bill).
 *
 * One parking (Parkoviště QR / Parkoviště Hotově): bills with a printed pre-bill Q-0001 / C-0001 that are not paid yet. Each can be
 * confirmed as paid (only then it gets the normal receipt number and goes to EET), changed, printed again
 * or cancelled (nothing is recorded). A QR payment with the pre-bill's symbol closes the bill by itself.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ParkedScreen(vm: PosViewModel, kind: ParkedBills.Kind?, onEdit: () -> Unit) {
    val all by vm.parkedBills.collectAsState()
    val bills = remember(all, kind) { if (kind == null) all else all.filter { it.sale.parkingKind == kind } }
    val dayStart = remember { java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }
    val cancelledFlow = remember(kind, dayStart) {
        if (kind == null) vm.cancelledParkedSince(dayStart) else kotlinx.coroutines.flow.flowOf(emptyList<SaleWithItems>())
    }
    val cancelled by cancelledFlow.collectAsState(emptyList())
    val settings by vm.settings.collectAsState()
    var search by rememberSaveable { mutableStateOf("") }
    var paying by remember { mutableStateOf<SaleWithItems?>(null) }
    var cancelling by remember { mutableStateOf<SaleWithItems?>(null) }
    val fmt = remember { SimpleDateFormat("d.M. HH:mm", Locale.forLanguageTag("cs-CZ")) }
    val wanted = ParkedBills.parse(search)
    val shown = if (wanted == null) bills else bills.filter { it.sale.parkedNumber == wanted }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text((kind?.let { tr(it.title) } ?: "T-Park") + " – " + tr("čeká na platbu"), style = MaterialTheme.typography.titleLarge)
                Text(tr("Bez účtenky a bez EET, dokud se nepotvrdí platba. QR platba z předúčtu se zavře sama, jakmile ji potvrdí banka."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(Money.format(bills.sumOf { it.sale.total }), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        // Two per line on a phone, four on a tablet.
        if (kind == null) FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 4) {
            ParkedBills.Kind.entries.forEach { k ->
                val list = bills.filter { it.sale.parkingKind == k }
                ParkTotal(tr(k.title), list.size, list.sumOf { it.sale.total }, if (k == ParkedBills.Kind.QR) FlosColors.GoldDeep else FlosColors.Basil, Modifier.weight(1f).widthIn(min = 150.dp))
            }
            ParkTotal(tr("T-Park celkem"), bills.size, bills.sumOf { it.sale.total }, FlosColors.Plum, Modifier.weight(1f).widthIn(min = 150.dp))
            ParkTotal(tr("Zrušeno dnes"), cancelled.size, cancelled.sumOf { it.sale.total }, FlosColors.Tomato, Modifier.weight(1f).widthIn(min = 150.dp))
        }
        if (bills.isNotEmpty()) OutlinedTextField(
            value = search, onValueChange = { search = it }, singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            label = { Text(tr("Číslo účtu z předúčtu (např. 7)")) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        if (shown.isEmpty() && cancelled.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.LocalParking, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.outline)
                    Text(if (bills.isEmpty()) tr("Žádné zaparkované účty") else tr("Účet s tímto číslem tu není"), style = MaterialTheme.typography.titleMedium)
                    if (bills.isEmpty()) Text(
                        tr("Při placení zvolte „Zaparkovat“ a toto parkoviště: vytiskne se předúčet s číslem a QR platbou, účet počká tady."),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else LazyVerticalGrid(
            columns = GridCells.Adaptive(300.dp),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(shown, key = { it.sale.id }) { sw ->
                val s = sw.sale
                Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(s.parkedLabel.orEmpty(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold,
                                color = FlosColors.LapisDeep, modifier = Modifier.weight(1f))
                            Text(fmt.format(Date(s.openedAt ?: s.createdAt)), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (kind == null) Text(tr(s.parkingKind.title), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                            color = if (s.parkingKind == ParkedBills.Kind.QR) FlosColors.GoldDeep else FlosColors.Basil)
                        val details = listOfNotNull(s.tableName?.let { tr("Stůl %s", it) }, s.cashier.takeIf { it.isNotBlank() }?.let { tr("Obsluha: %s", it) },
                            s.variableSymbol?.let { "VS: $it" })
                        if (details.isNotEmpty()) Text(details.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                        if (s.note.isNotBlank()) Text(s.note, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        Text(
                            sw.items.joinToString(", ") { "${cz.flos.core.Qty.format(it.quantity)}× ${it.name}" },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3, overflow = TextOverflow.Ellipsis,
                        )
                        Text(Money.format(s.total), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.size(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            // Confirming the payment makes the receipt with the next receipt number and sends it to EET.
                            Button(
                                onClick = { vm.payOrder(sw, PaymentMethod.CASH, null) }, shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = FlosMint, contentColor = Color.White),
                            ) { Text(tr("Zaplaceno hotově")) }
                            if (settings.iban != null) OutlinedButton(
                                onClick = { vm.setPaidByHand(true); vm.payOrder(sw, PaymentMethod.QR_TRANSFER, null) },
                                shape = RoundedCornerShape(14.dp),
                            ) { Text(tr("Zaplaceno QR")) }
                            TextButton(onClick = { paying = sw }) { Text(tr("Jiná platba…")) }
                            TextButton(onClick = { vm.editOrder(sw); onEdit() }) { Icon(Icons.Rounded.Edit, null); Text(tr(" Upravit")) }
                            PrintTextButton(vm, orderPrintKey(s.id), tr(" Předúčet znovu")) { vm.reprintOrder(sw) }
                            TextButton(onClick = { cancelling = sw }) { Icon(Icons.Rounded.Block, null); Text(tr(" Zrušit účet")) }
                        }
                    }
                }
            }
            // T-Park: today's cancelled bills stay visible, struck out.
            if (cancelled.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(tr("Zrušeno dnes (%d) · %s", cancelled.size, Money.format(cancelled.sumOf { it.sale.total })),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = FlosColors.Tomato,
                        modifier = Modifier.padding(top = 8.dp))
                }
                items(cancelled, key = { "x" + it.sale.id }) { sw ->
                    val s = sw.sale
                    Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(s.parkedLabel.orEmpty(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold,
                                    textDecoration = TextDecoration.LineThrough, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                Text(tr("zrušeno %s", fmt.format(Date(s.createdAt))), color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.labelMedium)
                            }
                            Text(tr(s.parkingKind.title), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (s.note.isNotBlank()) Text(s.note, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                            Text(Money.format(s.total), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                                textDecoration = TextDecoration.LineThrough, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    paying?.let { sw ->
        PaymentDialog(vm, sw.sale.total, title = tr("Účet %s", sw.sale.parkedLabel.orEmpty()), onDismiss = { paying = null },
            listOrder = sw) { method, given ->
            vm.payOrder(sw, method, given); paying = null
        }
    }
    cancelling?.let { sw ->
        var reason by remember(sw) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { cancelling = null },
            title = { Text(tr("Zrušit účet %s?", sw.sale.parkedLabel.orEmpty())) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Účet nebyl zaplacen, proto se nic neodesílá do EET a nevzniká účtenka. Zůstane v historii jako zrušený."))
                    OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text(tr("Důvod (nezaplaceno, vráceno, …)")) }, singleLine = true)
                }
            },
            confirmButton = {
                val needReason = settings.on(cz.flos.pos.data.AdvFeature.STORNO_REASON)
                Button(onClick = { vm.cancelOrder(sw, reason); cancelling = null }, enabled = !needReason || reason.isNotBlank()) { Text(tr("Zrušit účet")) }
            },
            dismissButton = { TextButton(onClick = { cancelling = null }) { Text(tr("Zpět")) } },
        )
    }
}

/** One total at the top of T-Park: name, number of bills and amount. */
@Composable
private fun ParkTotal(label: String, count: Int, amount: Long, color: Color, modifier: Modifier = Modifier) {
    Card(modifier, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.12f))) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(Money.format(amount), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, maxLines = 1)
            Text(tr("%d účtů", count), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
