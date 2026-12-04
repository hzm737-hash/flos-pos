package cz.flos.pos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.LocalBar
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.SoupKitchen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.flos.core.KitchenTicket
import cz.flos.core.PrinterCharset
import cz.flos.core.PrinterProfile
import cz.flos.core.ReceiptLayout
import cz.flos.core.TicketLine
import cz.flos.pos.LocalPlatform
import cz.flos.pos.PrinterDevice

/**
 * More printers, each its own profile: kitchen 58 mm, bar, a second receipt printer. Each has its role,
 * connection, paper, letters, copies, what it prints, which categories and which details.
 */
@Composable
fun PrinterProfilesSection(vm: PosViewModel) {
    val profiles by vm.printerProfiles.collectAsState()
    var editing by remember { mutableStateOf<PrinterProfile?>(null) }
    Section(tr("Další tiskárny (kuchyně, bar…)"))
    Text(tr("Kuchyně a bar dostanou lístek s velkým písmem bez cen, jen se svými kategoriemi, když se uloží objednávka nebo účet stolu."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    profiles.forEach { p ->
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), onClick = { editing = p }) {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBadge(roleIcon(p.role), if (p.enabled) FlosColors.Tomato else FlosColors.LapisDeep.copy(alpha = 0.4f), 40.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.name, fontWeight = FontWeight.Bold)
                    Text(listOf(tr(roleLabel(p.role)), "${p.paperMm} mm", if (p.type == "NETWORK") p.host else p.address,
                        if (p.categories.isEmpty()) tr("vše") else p.categories.joinToString(", ")).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = p.enabled, onCheckedChange = { on -> vm.savePrinterProfiles(profiles.map { if (it.id == p.id) it.copy(enabled = on) else it }) })
            }
        }
    }
    OutlinedButton(onClick = { editing = PrinterProfile(id = "p" + System.currentTimeMillis().toString(36)) }) {
        Icon(Icons.Rounded.Add, null); Text("  " + tr("Přidat tiskárnu"))
    }
    editing?.let { p ->
        PrinterProfileDialog(vm, p, profiles, onDismiss = { editing = null }, onDelete = {
            vm.savePrinterProfiles(profiles.filterNot { it.id == p.id }); editing = null
        }) { saved ->
            vm.savePrinterProfiles(if (profiles.any { it.id == saved.id }) profiles.map { if (it.id == saved.id) saved else it } else profiles + saved)
            editing = null
        }
    }
}

private fun roleIcon(role: String) = when (role) { PrinterProfile.BAR -> Icons.Rounded.LocalBar; PrinterProfile.RECEIPT -> Icons.Rounded.Print; else -> Icons.Rounded.SoupKitchen }
private fun roleLabel(role: String) = when (role) { PrinterProfile.BAR -> "Bar"; PrinterProfile.RECEIPT -> "Pokladna"; else -> "Kuchyně" }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PrinterProfileDialog(
    vm: PosViewModel, start: PrinterProfile, all: List<PrinterProfile>,
    onDismiss: () -> Unit, onDelete: () -> Unit, onSave: (PrinterProfile) -> Unit,
) {
    var p by remember { mutableStateOf(start) }
    val platform = LocalPlatform.current
    val categories by vm.categories.collectAsState()
    var devices by remember { mutableStateOf<List<PrinterDevice>?>(null) }
    val type = cz.flos.pos.print.PrinterType.entries.firstOrNull { it.name == p.type }
    val askPermission = platform.rememberPrinterPermission { type?.let { devices = platform.localPrinters(it) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Tiskárna")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(tr("Název"), p.name) { v -> p = p.copy(name = v) }
                Text(tr("Role"), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(PrinterProfile.KITCHEN, PrinterProfile.BAR, PrinterProfile.RECEIPT).forEach { r ->
                        FilterChip(selected = p.role == r, onClick = {
                            p = p.copy(role = r, printsOrders = r != PrinterProfile.RECEIPT, printsReceipts = r == PrinterProfile.RECEIPT,
                                showPrices = r == PrinterProfile.RECEIPT, bigText = r != PrinterProfile.RECEIPT)
                        }, label = { Text(tr(roleLabel(r))) }, shape = RoundedCornerShape(50))
                    }
                }
                Text(tr("Připojení"), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    platform.printerTypes.forEach { t ->
                        FilterChip(selected = p.type == t.name, onClick = { p = p.copy(type = t.name); devices = null },
                            label = { Text(platform.printerTypeLabel(t)) }, shape = RoundedCornerShape(50))
                    }
                }
                if (p.type == "NETWORK") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(tr("IP adresa"), p.host, Modifier.weight(2f), androidx.compose.ui.text.input.KeyboardType.Uri) { v -> p = p.copy(host = v.trim()) }
                    NumberField(tr("Port"), p.port, 1..65535, Modifier.weight(1f)) { v -> p = p.copy(port = v) }
                } else {
                    Text(if (p.address.isBlank()) tr("Není vybrána žádná tiskárna.") else p.address, style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = { if (platform.canUsePrinters()) type?.let { devices = platform.localPrinters(it) } else askPermission() }) {
                        Text(tr("Vybrat tiskárnu"))
                    }
                    devices?.let { list ->
                        if (list.isEmpty()) Text(tr("Nenalezena žádná tiskárna."))
                        list.forEach { d -> FilterChip(selected = d.address == p.address, onClick = { p = p.copy(address = d.address) }, label = { Text("${d.name}  ${d.address}") }) }
                    }
                }
                Text(tr("Papír a písmo"), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(58, 80).forEach { mm -> FilterChip(selected = p.paperMm == mm, onClick = { p = p.copy(paperMm = mm) }, label = { Text("$mm mm") }, shape = RoundedCornerShape(50)) }
                    PrinterCharset.entries.forEach { c -> FilterChip(selected = p.charset == c.name, onClick = { p = p.copy(charset = c.name) }, label = { Text(c.name) }, shape = RoundedCornerShape(50)) }
                }
                SwitchRow(tr("Velké písmo"), p.bigText) { p = p.copy(bigText = it) }
                NumberField(tr("Počet kopií"), p.copies, 1..5) { p = p.copy(copies = it) }
                Text(tr("Co tiskne"), style = MaterialTheme.typography.labelLarge)
                SwitchRow(tr("Objednávky a účty stolů (lístek)"), p.printsOrders) { p = p.copy(printsOrders = it) }
                SwitchRow(tr("Rychlý prodej po zaplacení (lístek)"), p.printsPaidSales) { p = p.copy(printsPaidSales = it) }
                SwitchRow(tr("Kopie každé účtenky"), p.printsReceipts) { p = p.copy(printsReceipts = it) }
                Text(tr("Kategorie (nic nevybráno = vše)"), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    categories.forEach { c ->
                        val on = p.categories.any { it.equals(c.name, true) }
                        FilterChip(selected = on, onClick = {
                            p = p.copy(categories = if (on) p.categories.filterNot { it.equals(c.name, true) } else p.categories + c.name)
                        }, label = { Text(c.name) }, shape = RoundedCornerShape(50))
                    }
                }
                Text(tr("Co je na lístku"), style = MaterialTheme.typography.labelLarge)
                SwitchRow(tr("Ceny"), p.showPrices) { p = p.copy(showPrices = it) }
                SwitchRow(tr("Zákazník a adresa"), p.showCustomer) { p = p.copy(showCustomer = it) }
                SwitchRow(tr("Stůl"), p.showTable) { p = p.copy(showTable = it) }
                SwitchRow(tr("Obsluha"), p.showWaiter) { p = p.copy(showWaiter = it) }
                SwitchRow(tr("Čas"), p.showTime) { p = p.copy(showTime = it) }
                SwitchRow(tr("Poznámky"), p.showNotes) { p = p.copy(showNotes = it) }
                SwitchRow(tr("Odříznout papír"), p.cut) { p = p.copy(cut = it) }
                SwitchRow(tr("Pípnout"), p.beep) { p = p.copy(beep = it) }
                val others = all.filter { it.id != p.id }
                if (others.isNotEmpty()) {
                    Text(tr("Záložní tiskárna, když tato neodpovídá"), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = p.backupId.isBlank(), onClick = { p = p.copy(backupId = "") }, label = { Text(tr("žádná")) }, shape = RoundedCornerShape(50))
                        others.forEach { o -> FilterChip(selected = p.backupId == o.id, onClick = { p = p.copy(backupId = o.id) }, label = { Text(o.name) }, shape = RoundedCornerShape(50)) }
                    }
                }
                Text(tr("Náhled"), style = MaterialTheme.typography.labelLarge)
                val preview = ReceiptLayout.toPlainText(KitchenTicket.layout(p, "Obj. 12", listOf(
                    TicketLine("Margherita · bez bazalky", 2.0, "Pizza", 30000), TicketLine("½ Diavola + ½ Prosciutto", 1.0, "Pizza", 19000),
                ), table = "4", waiter = "Eva", time = "18:30"), p.paper.chars)
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(12.dp)) {
                    Text(preview, fontFamily = FontFamily.Monospace, fontSize = 10.sp, modifier = Modifier.padding(10.dp))
                }
                OutlinedButton(onClick = { vm.testPrintProfile(p) }) { Icon(Icons.Rounded.Print, null); Text("  " + tr("Zkušební tisk")) }
            }
        },
        confirmButton = { Button(onClick = { onSave(p.copy(name = p.name.trim().ifBlank { tr(roleLabel(p.role)) })) }) { Text(tr("Uložit")) } },
        dismissButton = {
            Row {
                if (all.any { it.id == start.id }) TextButton(onClick = onDelete) { Text(tr("Smazat"), color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text(tr("Zrušit")) }
            }
        },
    )
}
