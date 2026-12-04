package cz.flos.pos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DeliveryDining
import androidx.compose.material.icons.rounded.EventSeat
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LockClock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PointOfSale
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SoupKitchen
import androidx.compose.material.icons.rounded.TableRestaurant
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.flos.core.Money
import cz.flos.core.StaffSchedule
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** A tile of the home screen: what it opens, its icon and colour. */
private data class HomeTile(val label: String, val icon: ImageVector, val color: Color, val screen: Screen)

/**
 * The till's home: "Flos" with the lotus, two big cards to sell (quick sale, tables), the shift card with
 * open / close, who works today, and big friendly tiles for everything else. Calm cream background with
 * a faint food pattern and the lotus watermark.
 */
@Composable
fun HomeScreen(vm: PosViewModel, open: (Screen) -> Unit) {
    val settings by vm.settings.collectAsState()
    val cash by vm.cashState.collectAsState()
    val schedule by vm.schedule.collectAsState()
    val openOrders by vm.openOrders.collectAsState()
    var shiftDialog by remember { mutableStateOf<Boolean?>(null) } // true = open, false = close
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); now = LocalDateTime.now() } }
    val wide = isWide()

    FlosBackground(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 980.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // Header: lotus, Flos, the business and the time.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Lotus(44.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Flos", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = FlosColors.LapisDeep)
                        Text(settings.businessName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(now.format(DateTimeFormatter.ofPattern("H:mm")), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = FlosColors.LapisDeep)
                        Text(dayName(now.toLocalDate()), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                // The two ways to sell.
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BigCard(tr("Rychlý prodej"), tr("Účtenka hned"), Icons.Rounded.PointOfSale, FlosColors.Lapis, Modifier.weight(1f)) { open(Screen.SELL) }
                    BigCard(tr("Stoly"), tr("Účty u stolů"), Icons.Rounded.TableRestaurant, FlosColors.Turquoise, Modifier.weight(1f)) { open(Screen.TABLES) }
                }

                // The shift: open since when, cash in the drawer, open / close.
                ShiftCard(cash.expected, cash.since, cash.float, onOpen = { shiftDialog = true }, onClose = { shiftDialog = false },
                    onList = { open(Screen.SHIFTS) })

                // Who works today, from the rota.
                val today = schedule.on(now.toLocalDate())
                Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f), shadowElevation = 1.dp,
                    onClick = { open(Screen.SCHEDULE) }) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(Icons.Rounded.CalendarMonth, FlosColors.Plum, 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(tr("Dnes pracují"), fontWeight = FontWeight.Bold)
                            Text(if (today.isEmpty()) tr("Rozpis na dnes je prázdný – klepněte a doplňte.")
                                else today.joinToString("   ") { "${it.staff} ${it.from}–${it.to}" },
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                // Everything else as big tiles.
                val tiles = listOf(
                    HomeTile(tr("Ceník"), Icons.Rounded.Sell, FlosColors.GoldDeep, Screen.PRODUCTS),
                    HomeTile(tr("Historie účtenek"), Icons.Rounded.ReceiptLong, FlosColors.Sky, Screen.HISTORY),
                    HomeTile(tr("Objednávky") + if (openOrders.isNotEmpty()) " (${openOrders.size})" else "", Icons.Rounded.DeliveryDining, FlosColors.Tomato, Screen.ORDERS),
                    HomeTile(tr("Uzávěrky směn"), Icons.Rounded.History, FlosColors.Lapis, Screen.SHIFTS),
                    HomeTile(tr("Přehledy"), Icons.Rounded.BarChart, FlosColors.Turquoise, Screen.STATS),
                    HomeTile(tr("Rozpis směn"), Icons.Rounded.CalendarMonth, FlosColors.Plum, Screen.SCHEDULE),
                    HomeTile(tr("Rezervace"), Icons.Rounded.EventSeat, FlosColors.Basil, Screen.RESERVATIONS),
                    HomeTile(tr("Zákazníci"), Icons.Rounded.Groups, FlosColors.Sky, Screen.CUSTOMERS),
                    HomeTile(tr("Kuchyně"), Icons.Rounded.SoupKitchen, FlosColors.Tomato, Screen.KITCHEN),
                    HomeTile(tr("Nastavení"), Icons.Rounded.Settings, FlosColors.LapisDeep, Screen.SETTINGS),
                )
                val cols = if (wide) 4 else 2
                tiles.chunked(cols).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { t -> Tile(t, Modifier.weight(1f)) { open(t.screen) } }
                        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    shiftDialog?.let { opening ->
        ShiftDialog(opening, cash.expected, onDismiss = { shiftDialog = null }) { amount, leave ->
            if (opening) vm.openShift(amount) else vm.closeShift(amount, leave)
            shiftDialog = null
        }
    }
}

private fun dayName(d: LocalDate): String =
    tr(StaffSchedule.DAYS[d.dayOfWeek.value - 1]) + " " + d.dayOfMonth + ". " + d.monthValue + ". " + d.year

@Composable
private fun BigCard(title: String, sub: String, icon: ImageVector, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(26.dp), color = color, shadowElevation = 3.dp, onClick = onClick, modifier = modifier.height(118.dp)) {
        Box(Modifier.fillMaxSize().background(Brushes.soft(color))) {
            Column(Modifier.padding(18.dp).fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = Color.White, modifier = Modifier.size(28.dp))
                }
                Column {
                    Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(sub, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun Tile(t: HomeTile, modifier: Modifier, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f), shadowElevation = 1.dp,
        onClick = onClick, modifier = modifier.height(122.dp)) {
        Column(Modifier.fillMaxSize().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            IconBadge(t.icon, t.color, 56.dp)
            Spacer(Modifier.height(10.dp))
            Text(t.label, textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold, maxLines = 2, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ShiftCard(expected: Long, since: Long, float: Long, onOpen: () -> Unit, onClose: () -> Unit, onList: () -> Unit) {
    val fmt = DateTimeFormatter.ofPattern("d. M. H:mm")
    Surface(shape = RoundedCornerShape(22.dp), color = FlosColors.Gold.copy(alpha = 0.18f), shadowElevation = 0.dp) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Rounded.LockClock, FlosColors.GoldDeep, 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(tr("Směna"), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(
                        if (since > 0) tr("Od poslední uzávěrky %s", Instant.ofEpochMilli(since).atZone(ZoneId.systemDefault()).format(fmt))
                        else tr("Zatím žádná uzávěrka"),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(tr("V pokladně"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(Money.format(expected), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(onClick = onOpen, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(16.dp)) {
                    Icon(Icons.Rounded.LockOpen, null); Text("  " + tr("Otevřít směnu"), fontWeight = FontWeight.Bold)
                }
                Button(onClick = onClose, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FlosColors.LapisDeep)) {
                    Icon(Icons.Rounded.Lock, null); Text("  " + tr("Uzavřít směnu"), fontWeight = FontWeight.Bold)
                }
            }
            if (float > 0) Text(tr("Počáteční stav") + ": " + Money.format(float), style = MaterialTheme.typography.labelMedium)
            TextButton(onClick = onList) { Text(tr("Všechny uzávěrky směn →")) }
        }
    }
}

/** Open: the change money put in. Close: the cash counted and what stays for the next shift. */
@Composable
private fun ShiftDialog(opening: Boolean, expected: Long, onDismiss: () -> Unit, onConfirm: (Long, Long) -> Unit) {
    var amount by remember { mutableStateOf("") }
    var leave by remember { mutableStateOf("") }
    val parsed = Money.parse(amount)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (opening) tr("Otevřít směnu") else tr("Uzavřít směnu")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!opening) Text(tr("Očekáváno v pokladně") + ": " + Money.format(expected), fontWeight = FontWeight.Bold)
                OutlinedTextField(amount, { amount = it }, singleLine = true,
                    label = { Text(if (opening) tr("Počáteční stav – drobné v pokladně (Kč)") else tr("Spočítaná hotovost (Kč)")) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
                if (!opening) {
                    parsed?.let { Text(tr("Rozdíl") + ": " + Money.format(it - expected)) }
                    OutlinedTextField(leave, { leave = it }, singleLine = true, label = { Text(tr("Nechat v pokladně na další směnu (Kč)")) },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
                    Text(tr("Vytiskne se uzávěrka směny."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            Button(enabled = parsed != null && (parsed > 0 || !opening), onClick = { onConfirm(parsed ?: 0, Money.parse(leave) ?: 0) }) {
                Text(if (opening) tr("Otevřít") else tr("Uzavřít"))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Zrušit")) } },
    )
}
