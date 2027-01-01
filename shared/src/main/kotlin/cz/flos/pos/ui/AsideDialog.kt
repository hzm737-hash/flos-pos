package cz.flos.pos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import cz.flos.core.Qty
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** "Rozpracované (n)" on the sale screen: orders started and left unfinished. Not shown when there are none. */
@Composable
internal fun AsideButton(vm: PosViewModel) {
    val list by vm.asideCarts.collectAsState()
    var open by remember { mutableStateOf(false) }
    if (list.isEmpty()) return
    Button(onClick = { open = true }, shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(containerColor = FlosColors.GoldDeep, contentColor = Color.White)) {
        Text(tr("Rozpracované (%d)", list.size), fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
    if (open) AsideDialog(vm) { open = false }
}

@Composable
private fun AsideDialog(vm: PosViewModel, onDismiss: () -> Unit) {
    val list by vm.asideCarts.collectAsState()
    LaunchedEffect(list.isEmpty()) { if (list.isEmpty()) onDismiss() }
    val fmt = remember { SimpleDateFormat("d.M. HH:mm", Locale.forLanguageTag("cs-CZ")) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Rozpracované objednávky")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Nedokončené objednávky. Nejsou v tržbách ani v kuchyni, dokud je nedokončíte."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(list.asReversed(), key = { it.id }) { a ->
                        val cart = remember(a) { a.cart() }
                        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(listOfNotNull(fmt.format(Date(a.at)), a.label.ifBlank { a.table?.let { tr("Stůl %s", it) } }, a.cashier.ifBlank { null }).joinToString(" · "),
                                        Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                                    Text(Money.format(cart.total), fontWeight = FontWeight.Bold)
                                }
                                Text(cart.items.joinToString(", ") { "${Qty.format(it.quantity)}× ${cz.flos.core.LineNote.split(it.name).first}" },
                                    style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { vm.resumeAside(a); onDismiss() }) { Text(tr("Pokračovat")) }
                                    TextButton(onClick = { vm.deleteAside(a) }) { Text(tr("Smazat"), color = MaterialTheme.colorScheme.error) }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Zavřít")) } },
    )
}
