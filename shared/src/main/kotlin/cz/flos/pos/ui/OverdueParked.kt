package cz.flos.pos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.flos.core.Money
import cz.flos.pos.data.SaleWithItems
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A phone number written in the bill's note ("+420 777 123 456", "777123456"), if there is one. */
internal fun phoneIn(note: String): String? =
    Regex("""(\+|00)?\d[\d ]{7,16}\d""").findAll(note).map { it.value }.firstOrNull { cz.flos.core.Notify.phoneDigits(it) != null }

/**
 * Red bar on Home when parked bills wait longer than "Upozornit po" days. A tap lists them with the customer's
 * phone (from the note) to call or write on WhatsApp, and opens T-Park.
 */
@Composable
fun OverdueParkedBanner(vm: PosViewModel, onOpen: () -> Unit) {
    val overdue by vm.overdueParked.collectAsState()
    val settings by vm.settings.collectAsState()
    if (overdue.isEmpty()) return
    var list by remember { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.error, onClick = { list = true }) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.Warning, null, tint = Color.White)
            Column(Modifier.weight(1f)) {
                Text(tr("%d zaparkovaných účtů nezaplaceno déle než %d dní", overdue.size, settings.parkedAlertDays),
                    color = Color.White, fontWeight = FontWeight.Bold)
                Text(tr("Celkem %s · klepněte a zavolejte zákazníkům", Money.format(overdue.sumOf { it.sale.total })),
                    color = Color.White, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (list) OverdueDialog(overdue, onDismiss = { list = false }, onOpen = { list = false; onOpen() })
}

@Composable
private fun OverdueDialog(bills: List<SaleWithItems>, onDismiss: () -> Unit, onOpen: () -> Unit) {
    val platform = cz.flos.pos.LocalPlatform.current
    val fmt = remember { SimpleDateFormat("d.M. HH:mm", Locale.forLanguageTag("cs-CZ")) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Nezaplacené zaparkované účty")) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                bills.forEach { sw ->
                    val s = sw.sale
                    val days = ((System.currentTimeMillis() - (s.openedAt ?: s.createdAt)) / 86_400_000L).toInt()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.parkedLabel.orEmpty() + " · " + tr(s.parkingKind.title), fontWeight = FontWeight.Bold)
                            Text(fmt.format(Date(s.openedAt ?: s.createdAt)) + " · " + tr("%d dní", days) + (s.tableName?.let { " · " + tr("Stůl %s", it) } ?: ""),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (s.note.isNotBlank()) Text(s.note.lines().take(2).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                        }
                        Text(Money.format(s.total), fontWeight = FontWeight.Bold)
                    }
                    val phone = phoneIn(s.note)
                    val digits = phone?.let { cz.flos.core.Notify.phoneDigits(it) }
                    if (digits != null) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { platform.openUrl("tel:+$digits") }) { Icon(Icons.Rounded.Call, null); Text(" " + tr("Zavolat")) }
                        TextButton(onClick = {
                            cz.flos.core.Notify.whatsapp(phone, tr("Dobrý den, připomínáme nezaplacený účet %s na %s. Děkujeme.",
                                s.parkedLabel.orEmpty(), Money.format(s.total)))?.let { platform.openUrl(it) }
                        }) { Icon(Icons.AutoMirrored.Rounded.Chat, null); Text(" WhatsApp") }
                    } else Text(tr("Telefon u účtu není (přidejte ho do poznámky)."), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    HorizontalDivider()
                }
            }
        },
        confirmButton = { TextButton(onClick = onOpen) { Text(tr("Otevřít T-Park")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Zavřít")) } },
    )
}
