package cz.flos.pos.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeliveryDining
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.flos.core.DriverView
import cz.flos.core.Drivers
import cz.flos.pos.data.SaleWithItems
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The clock, ticking every 15 s, for "zpět za X min". */
@Composable
private fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = System.currentTimeMillis() } }
    return now
}

private fun statusColor(status: String): Color = when (status) {
    Drivers.OUT -> FlosColors.Tomato
    Drivers.RETURNING -> FlosColors.Lapis
    Drivers.READY -> FlosColors.GoldDeep
    else -> FlosColors.Basil
}

private fun hm(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("H:mm"))

/** "zpět za 4 min · ≈ 19:47" (odhad when not from the live position). */
private fun backIn(d: DriverView, now: Long): String? {
    val eta = d.etaAt ?: return null
    if (d.status != Drivers.OUT && d.status != Drivers.RETURNING) return null
    return tr("zpět za %d min", Drivers.minutesLeft(eta, now)) + " · ≈ " + hm(eta) + if (d.estimate) " · " + tr("odhad") else ""
}

/** Řidiči: each driver, where they are and when they are back. */
@Composable
fun DriversScreen(vm: PosViewModel) {
    val board by vm.driverBoard.collectAsState()
    val now = rememberNow()
    LaunchedEffect(Unit) { vm.refreshDrivers() }
    var backing by remember { mutableStateOf<DriverView?>(null) }
    if (!board.enabled) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.DeliveryDining, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.outline)
                Text(tr("Řidiči jsou vypnutí"), style = MaterialTheme.typography.titleMedium)
                Text(tr("Zapněte je v back office → Řidiči. Tam také přidáte řidiče a pošlete jim odkaz do telefonu."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Text(tr("Řidiči"), style = MaterialTheme.typography.titleLarge)
            Text(tr("Kdy se řidiči vrátí. %d min před návratem pípne pokladna, aby kuchyně stihla další pizzy.", board.alertMinutes),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (board.drivers.isEmpty()) item { Text(tr("Zatím žádní řidiči. Přidejte je v back office → Řidiči."), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(board.drivers, key = { it.id }) { d ->
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(48.dp).clip(CircleShape).background(statusColor(d.status)), contentAlignment = Alignment.Center) {
                        Text(d.name.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(d.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(tr(Drivers.statusText(d.status)), color = statusColor(d.status), style = MaterialTheme.typography.labelLarge)
                        d.orders.forEach { o ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text((if (o.deliveredAt != null) "✓ " else "") + o.ref + " · " + o.address,
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                // Handed to the wrong driver: take it back (not once it is on the road).
                                if (!o.inTrip) TextButton(onClick = { vm.removeDriverOrder(o.id) }) { Text(tr("Vzít zpět")) }
                            }
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        backIn(d, now)?.let { text ->
                            val parts = text.split(" · ", limit = 2)
                            Text(parts[0], style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            if (parts.size > 1) Text(parts[1], style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (d.status == Drivers.OUT || d.status == Drivers.RETURNING) TextButton(onClick = { backing = d }) { Text(tr("Je zpět")) }
                    }
                }
            }
        }
        item { Text(tr("„odhad“ = bez polohy z telefonu, podle adresy doručení."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    backing?.let { d ->
        AlertDialog(
            onDismissRequest = { backing = null },
            title = { Text(tr("%s je zpět?", d.name)) },
            text = { Text(tr("Jízda skončí. Nedoručené objednávky zůstanou řidiči na další jízdu.")) },
            confirmButton = { Button(onClick = { vm.driverBack(d); backing = null }) { Text(tr("Je zpět")) } },
            dismissButton = { TextButton(onClick = { backing = null }) { Text(tr("Zpět")) } },
        )
    }
}

/** "Marek bude zpět za 4 min – můžete připravit další pizzy." on every screen, until tapped. */
@Composable
fun DriverAlertBanner(vm: PosViewModel, modifier: Modifier = Modifier) {
    val alert by vm.driverAlert.collectAsState()
    val now = rememberNow()
    AnimatedVisibility(alert != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically(), modifier = modifier) {
        val d = alert ?: return@AnimatedVisibility
        val minutes = d.etaAt?.let { Drivers.minutesLeft(it, now) } ?: 0
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(20.dp))
                .background(FlosColors.Tomato).clickable { vm.dismissDriverAlert() }.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(Icons.Rounded.NotificationsActive, null, tint = Color.White, modifier = Modifier.size(36.dp))
            Column(Modifier.weight(1f)) {
                Text(if (minutes <= 0) tr("%s bude každou chvíli zpět", d.name) else tr("%s bude zpět za %d min", d.name, minutes),
                    color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(tr("Můžete připravit další pizzy."), color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodyMedium)
            }
            Text("OK", color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}

/** Orders → "Řidič…": hand the delivery to a driver, with the address for the route. */
@Composable
fun AssignDriverDialog(vm: PosViewModel, sw: SaleWithItems, onDismiss: () -> Unit) {
    val board by vm.driverBoard.collectAsState()
    var address by remember(sw.sale.id) { mutableStateOf(Drivers.addressFromNote(sw.sale.note).orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Předat řidiči")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(address, { address = it }, label = { Text(tr("Adresa doručení")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (board.drivers.isEmpty()) Text(tr("Zatím žádní řidiči. Přidejte je v back office → Řidiči."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                board.drivers.forEach { d ->
                    Button(
                        onClick = { vm.assignToDriver(sw, d, address); onDismiss() },
                        enabled = address.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(d.name + " · " + tr(Drivers.statusText(d.status))) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Zrušit")) } },
    )
}
