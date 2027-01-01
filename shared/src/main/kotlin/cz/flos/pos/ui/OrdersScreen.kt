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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.DeliveryDining
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.flos.core.Money
import cz.flos.pos.data.SaleWithItems
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Orders that are not paid yet (deliveries, takeaway, tables). Each can be paid by any method,
 * changed in the cart, printed again or cancelled. Only a paid order becomes a receipt and goes to EET.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrdersScreen(vm: PosViewModel, onEdit: () -> Unit) {
    // Parked bills have their own screen (Zaparkované účty).
    val all by vm.openOrders.collectAsState()
    val orders = remember(all) { all.filterNot { it.sale.isParked } }
    var paying by remember { mutableStateOf<SaleWithItems?>(null) }
    var cancelling by remember { mutableStateOf<SaleWithItems?>(null) }
    var handing by remember { mutableStateOf<SaleWithItems?>(null) }
    var moving by remember { mutableStateOf<SaleWithItems?>(null) }
    var toDriver by remember { mutableStateOf<SaleWithItems?>(null) }
    val drivers by vm.driverBoard.collectAsState()
    toDriver?.let { sw -> AssignDriverDialog(vm, sw, onDismiss = { toDriver = null }) }
    moving?.let { sw -> MoveToTableDialog(vm, exclude = sw.sale.tableName, onDismiss = { moving = null }) { t -> vm.moveOrderToTable(sw, t); moving = null } }
    val fmt = remember { SimpleDateFormat("d.M. HH:mm", Locale.forLanguageTag("cs-CZ")) }

    if (orders.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.DeliveryDining, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.outline)
                Text(tr("Žádné nezaplacené objednávky"), style = MaterialTheme.typography.titleMedium)
                Text(
                    tr("Na prodeji zvolte „Odložit“: objednávka se uloží bez platby, např. pro rozvoz."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(300.dp),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // The heading scrolls away with the orders, so they get the whole screen.
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }, key = "head") { Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Rozvoz a objednávky – čeká na platbu"), style = MaterialTheme.typography.titleLarge)
                    Text(tr("Bez účtenky a bez EET, dokud se nezaplatí. QR platba z lístku se zavře sama, jakmile ji potvrdí banka."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(Money.format(orders.sumOf { it.sale.total }), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            } }
            run {
                items(orders, key = { it.sale.id }) { sw ->
                    val s = sw.sale
                    Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(tr("Objednávka č. %d", s.orderNumber ?: 0), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                Text(fmt.format(Date(s.openedAt ?: s.createdAt)), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (s.note.isNotBlank()) Text(s.note, maxLines = 6, overflow = TextOverflow.Ellipsis)
                            Text(
                                sw.items.joinToString(", ") { "${cz.flos.core.Qty.format(it.quantity)}× ${it.name}" },
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3, overflow = TextOverflow.Ellipsis,
                            )
                            Text(Money.format(s.total), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            OrderStatus(sw)
                            Spacer(Modifier.size(4.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                // The driver is back with the cash: one tap makes the receipt and sends it to EET.
                                Button(
                                    onClick = { vm.payOrder(sw, cz.flos.core.PaymentMethod.CASH, null) }, shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = FlosMint, contentColor = Color.White),
                                ) { Text(tr("Zaplaceno hotově")) }
                                if (vm.settings.collectAsState().value.iban != null) androidx.compose.material3.OutlinedButton(
                                    onClick = { vm.setPaidByHand(true); vm.payOrder(sw, cz.flos.core.PaymentMethod.QR_TRANSFER, null) },
                                    shape = RoundedCornerShape(14.dp),
                                ) { Text(tr("Zaplaceno QR")) }
                                TextButton(onClick = { paying = sw }) { Text(tr("Jiná platba…")) }
                                TextButton(onClick = { vm.editOrder(sw); onEdit() }) { Icon(Icons.Rounded.Edit, null); Text(tr(" Upravit")) }
                                PrintTextButton(vm, orderPrintKey(sw.sale.id), tr(" Tisk")) { vm.reprintOrder(sw) }
                                // Drivers on (back office → Řidiči): hand the delivery to one; their phone shows it.
                                if (drivers.enabled) TextButton(onClick = { toDriver = sw }) { Icon(Icons.Rounded.DeliveryDining, null); Text(tr(" Řidič…")) }
                                if (vm.settings.collectAsState().value.tableList.isNotEmpty())
                                    TextButton(onClick = { moving = sw }) { Text(tr("Na stůl…")) }
                                TextButton(onClick = { cancelling = sw }) { Icon(Icons.Rounded.Block, null); Text(tr(" Nezaplaceno – zrušit")) }
                                TextButton(onClick = { handing = sw }) { Text(tr("Předat") + if (s.cashier.isNotBlank()) " (${s.cashier})" else "") }
                            }
                        }
                    }
                }
            }
        }
    }

    paying?.let { sw ->
        PaymentDialog(vm, sw.sale.total, title = tr("Objednávka č. %d", sw.sale.orderNumber ?: 0), onDismiss = { paying = null }, listOrder = sw) { p ->
            vm.payOrder(sw, p.method, p.given, p.tip, p.print); paying = null
        }
    }
    handing?.let { sw -> HandOverOne(vm, sw, onDismiss = { handing = null }) }
    cancelling?.let { sw ->
        var reason by remember(sw) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { cancelling = null },
            title = { Text(tr("Zrušit objednávku č. %d?", sw.sale.orderNumber ?: 0)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Objednávka nebyla zaplacena, proto se nic neodesílá do EET. Zůstane v historii jako zrušená."))
                    OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text(tr("Důvod (nezaplaceno, vráceno, …)")) }, singleLine = true)
                }
            },
            confirmButton = {
                val needReason = vm.settings.collectAsState().value.on(cz.flos.pos.data.AdvFeature.STORNO_REASON)
                Button(onClick = { vm.cancelOrder(sw, reason); cancelling = null }, enabled = !needReason || reason.isNotBlank()) { Text(tr("Zrušit objednávku")) }
            },
            dismissButton = { TextButton(onClick = { cancelling = null }) { Text(tr("Zpět")) } },
        )
    }
}

/** Where the order is: waiting in the kitchen, ready, with the driver, or waiting for the bank. */
@Composable
private fun OrderStatus(sw: SaleWithItems) {
    val s = sw.sale
    val qr = cz.flos.core.WebOrders.variableSymbol(s.note) != null
    val parts = listOfNotNull(
        if (s.kitchenReadyAt != null) tr("Hotovo z kuchyně") else tr("Připravuje se"),
        s.cashier.takeIf { it.isNotBlank() }?.let { tr("Obsluha: %s", it) },
        if (qr) tr("QR na lístku – čeká na banku") else tr("Čeká na platbu"),
    )
    Text(parts.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
}
