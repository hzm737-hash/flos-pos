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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.Print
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
 * One parking (Parkoviště QR / Parkoviště Hotově): bills with a printed pre-bill Q-0001 / C-0001 that are not paid yet. Each can be
 * confirmed as paid (only then it gets the normal receipt number and goes to EET), changed, printed again
 * or cancelled (nothing is recorded). A QR payment with the pre-bill's symbol closes the bill by itself.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ParkedScreen(vm: PosViewModel, kind: ParkedBills.Kind, onEdit: () -> Unit) {
    val all by vm.parkedBills.collectAsState()
    val bills = remember(all, kind) { all.filter { it.sale.parkingKind == kind } }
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
                Text(tr(kind.title) + " – " + tr("čeká na platbu"), style = MaterialTheme.typography.titleLarge)
                Text(tr("Bez účtenky a bez EET, dokud se nepotvrdí platba. QR platba z předúčtu se zavře sama, jakmile ji potvrdí banka."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(Money.format(bills.sumOf { it.sale.total }), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        if (bills.isNotEmpty()) OutlinedTextField(
            value = search, onValueChange = { search = it }, singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            label = { Text(tr("Číslo účtu z předúčtu (např. 7)")) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        if (shown.isEmpty()) {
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
                            TextButton(onClick = { vm.reprintOrder(sw) }) { Icon(Icons.Rounded.Print, null); Text(tr(" Předúčet znovu")) }
                            TextButton(onClick = { cancelling = sw }) { Icon(Icons.Rounded.Block, null); Text(tr(" Zrušit účet")) }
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
