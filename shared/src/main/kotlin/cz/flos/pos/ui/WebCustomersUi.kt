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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.flos.core.backoffice.BoWebCustomer
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * "Zákazníci z webu": customers who ordered on the website and ticked the box for offers. Sorted by
 * orders, money spent or last order, with a search; a customer can be forgotten (consent withdrawn).
 * The CSV export is in the back office.
 */
@Composable
fun WebCustomersDialog(vm: PosViewModel, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var sort by remember { mutableStateOf("orders") }
    var list by remember { mutableStateOf<List<BoWebCustomer>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var forget by remember { mutableStateOf<BoWebCustomer?>(null) }
    LaunchedEffect(sort) {
        vm.webCustomers(sort).onSuccess { list = it; error = null }.onFailure { error = it.message ?: tr("Chyba spojení") }
    }
    val day = remember { DateTimeFormatter.ofPattern("d.M.yyyy") }
    fun date(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(day)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Zákazníci z webu")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Jen zákazníci, kteří na webu zaškrtli souhlas s nabídkami. Export do CSV je v back office."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("orders" to tr("Nejvíc objednávek"), "total" to tr("Nejvíc utratili"), "last" to tr("Naposledy")).forEach { (k, label) ->
                        FilterChip(selected = sort == k, onClick = { sort = k }, label = { Text(label) })
                    }
                }
                OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text(tr("Hledat jméno, telefon, adresu")) },
                    modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                val shown = list.orEmpty().filter { c ->
                    query.isBlank() || listOf(c.name, c.phone, c.address).any { it.contains(query.trim(), ignoreCase = true) }
                }
                when {
                    list == null && error == null -> Text(tr("Načítám…"))
                    shown.isEmpty() -> Text(tr("Zatím nikdo."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(shown, key = { it.id }) { c ->
                            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(c.name, fontWeight = FontWeight.SemiBold)
                                        Text("+" + c.phone + (if (c.address.isNotBlank()) " · " + c.address else ""), style = MaterialTheme.typography.bodySmall)
                                        Text(tr("%d objednávek · %d Kč · naposledy %s", c.orders, c.total, date(c.lastAt)), style = MaterialTheme.typography.bodySmall)
                                        if (c.favourites.isNotEmpty()) Text(tr("Oblíbené: %s", c.favourites.joinToString(", ")),
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    IconButton(onClick = { forget = c }) { Icon(Icons.Rounded.Delete, tr("Smazat")) }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Zavřít")) } },
    )
    forget?.let { c ->
        AlertDialog(
            onDismissRequest = { forget = null },
            title = { Text(tr("Smazat zákazníka %s?", c.name)) },
            text = { Text(tr("Zákazník zmizí ze seznamu pro nabídky (odvolaný souhlas nebo žádost o výmaz). Jeho účtenky zůstanou.")) },
            confirmButton = {
                Button(onClick = {
                    forget = null
                    scope.launch { if (vm.deleteWebCustomer(c.id)) list = list.orEmpty().filter { it.id != c.id } }
                }) { Text(tr("Smazat")) }
            },
            dismissButton = { TextButton(onClick = { forget = null }) { Text(tr("Zpět")) } },
        )
    }
}
