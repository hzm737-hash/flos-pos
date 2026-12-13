package cz.flos.pos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Badge
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.RequestQuote
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.TableView
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Info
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
private data class HomeTile(val label: String, val icon: ImageVector, val color: Color, val screen: Screen, val note: String? = null) {
    /** The note is a count shown as a red badge on the icon (unpaid orders, parked bills). */
    val badge: Boolean get() = screen == Screen.ORDERS || screen == Screen.PARKED || screen == Screen.PARKED_CASH || screen == Screen.T_PARK
}

/**
 * The till's home: the business and the time, a warning only when EET needs attention, three big
 * cards to start selling, then every other screen as a big icon with its name. The Flos lotus is drawn
 * large and very light behind everything.
 */
@Composable
fun HomeScreen(vm: PosViewModel, open: (Screen) -> Unit) {
    val settings by vm.settings.collectAsState()
    val cash by vm.cashState.collectAsState()
    val allOpen by vm.openOrders.collectAsState()
    val openOrders = remember(allOpen) { allOpen.filterNot { it.sale.isParked } }
    val parked by vm.parkedBills.collectAsState()
    val drivers by vm.driverBoard.collectAsState()
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); now = LocalDateTime.now() } }

    FlosBackground(Modifier.fillMaxSize(), watermark = false) {
        // The lotus big in the middle, about 14 % strong: clearly seen, still light enough to read over.
        LotusWatermark(Modifier.align(Alignment.Center))
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val cols = (maxWidth / 132.dp).toInt().coerceIn(3, 6)
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.widthIn(max = 980.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    // Header: lotus, Flos, the business and the time.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Lotus(40.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("FLOS POS", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = FlosColors.LapisDeep, letterSpacing = 1.sp)
                            // The till's name from the back office (e.g. "Pizza Fresca – hlavní"), else the business.
                            Text(settings.boDeviceName.ifBlank { settings.businessName }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(now.format(DateTimeFormatter.ofPattern("H:mm")), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = FlosColors.LapisDeep)
                            Text(dayName(now.toLocalDate()), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    EetProblemBanner(vm) { open(Screen.SETTINGS) }
                    OverdueParkedBanner(vm) { open(Screen.T_PARK) }

                    // Three ways to start selling.
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BigCard(tr("Prodej"), tr("Dlaždice produktů"), Icons.Rounded.PointOfSale, FlosColors.Lapis, Modifier.weight(1f)) { open(Screen.SELL) }
                        BigCard(tr("Rychlý prodej"), tr("Zadat částku"), Icons.Rounded.Calculate, FlosColors.Tomato, Modifier.weight(1f)) {
                            vm.setQuickAmount(true); open(Screen.SELL)
                        }
                        BigCard(tr("Stoly"), tr("Účty u stolů"), Icons.Rounded.TableRestaurant, FlosColors.Turquoise, Modifier.weight(1f)) { open(Screen.TABLES) }
                    }

                    // Everything else as big icons with their names.
                    val shiftOpen = cash.isOpen
                    val tiles = listOf(
                        HomeTile(tr("Pokladna"), Icons.Rounded.Payments, FlosColors.GoldDeep, Screen.CASHBOX,
                            if (shiftOpen) Money.format(cash.expected) else tr("Zavřená")),
                        HomeTile(tr("Historie účtenek"), Icons.Rounded.ReceiptLong, FlosColors.Sky, Screen.HISTORY),
                        HomeTile(tr("Ceník"), Icons.Rounded.Sell, FlosColors.Tomato, Screen.PRODUCTS),
                        HomeTile(tr("Přehledy"), Icons.Rounded.PieChart, FlosColors.Turquoise, Screen.SHIFTS),
                        HomeTile(tr("Objednávky"), Icons.Rounded.DeliveryDining, FlosColors.Tomato, Screen.ORDERS,
                            if (openOrders.isNotEmpty()) "${openOrders.size}" else null),
                        // Two parkings: QR and cash, each with the number of bills waiting.
                        HomeTile(tr("Parkoviště QR"), Icons.Rounded.LocalParking, FlosColors.GoldDeep, Screen.PARKED,
                            parked.count { it.sale.parkingKind == cz.flos.core.ParkedBills.Kind.QR }.takeIf { it > 0 }?.toString()),
                        HomeTile(tr("Parkoviště Hotově"), Icons.Rounded.LocalParking, FlosColors.Basil, Screen.PARKED_CASH,
                            parked.count { it.sale.parkingKind == cz.flos.core.ParkedBills.Kind.CASH }.takeIf { it > 0 }?.toString()),
                        // Both parkings together, with their totals.
                        HomeTile("T-Park", Icons.Rounded.LocalParking, FlosColors.Plum, Screen.T_PARK,
                            parked.size.takeIf { it > 0 }?.toString()),
                        HomeTile(tr("Denní uzávěrka"), Icons.Rounded.Insights, FlosColors.Lapis, Screen.REPORT),
                        HomeTile(tr("Statistiky"), Icons.Rounded.BarChart, FlosColors.Plum, Screen.STATS),
                        HomeTile(tr("Statistiky účtenek"), Icons.Rounded.QueryStats, FlosColors.Sky, Screen.RECEIPT_STATS),
                        HomeTile(tr("Kuchyně"), Icons.Rounded.SoupKitchen, FlosColors.Tomato, Screen.KITCHEN),
                        // Drivers (switched on in the back office): how many are on the road.
                        HomeTile(tr("Řidiči"), Icons.Rounded.DeliveryDining, FlosColors.Lapis, Screen.DRIVERS,
                            drivers.drivers.count { it.status == cz.flos.core.Drivers.OUT || it.status == cz.flos.core.Drivers.RETURNING }.takeIf { it > 0 }?.let { tr("%d na cestě", it) }),
                        HomeTile(tr("Rezervace"), Icons.Rounded.EventSeat, FlosColors.Basil, Screen.RESERVATIONS),
                        HomeTile(tr("Zákazníci"), Icons.Rounded.Groups, FlosColors.Sky, Screen.CUSTOMERS),
                        HomeTile(tr("Nabídky a zakázky"), Icons.Rounded.RequestQuote, FlosColors.GoldDeep, Screen.DOCUMENTS),
                        HomeTile(tr("Obsluha"), Icons.Rounded.Badge, FlosColors.Lapis, Screen.WAITERS),
                        HomeTile(tr("Rozpis směn"), Icons.Rounded.CalendarMonth, FlosColors.Plum, Screen.SCHEDULE),
                        HomeTile(tr("Excel a štítky"), Icons.Rounded.TableView, FlosColors.Basil, Screen.PRODUCT_TOOLS),
                        HomeTile(tr("Nastavení"), Icons.Rounded.Settings, FlosColors.LapisDeep, Screen.SETTINGS),
                        HomeTile(tr("Pokročilé nastavení"), Icons.Rounded.Tune, FlosColors.Turquoise, Screen.ADVANCED),
                        HomeTile(tr("Nápověda"), Icons.Rounded.Lightbulb, FlosColors.Gold, Screen.HELP),
                    )
                    tiles.chunked(cols).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { t -> Tile(t, Modifier.weight(1f)) { open(t.screen) } }
                            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

/** The lotus watermark of the home screen. */
@Composable
private fun LotusWatermark(modifier: Modifier) {
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val size = minOf(maxWidth, maxHeight) * 0.8f
        androidx.compose.foundation.Image(LotusIcon, contentDescription = null,
            modifier = Modifier.size(size).alpha(if (dark) 0.10f else 0.14f))
    }
}

/**
 * Shown only when EET is switched on and something is wrong: no certificate, a wrong password or an
 * expired certificate. "Nastavit" opens the settings.
 */
@Composable
private fun EetProblemBanner(vm: PosViewModel, onSetup: () -> Unit) {
    val settings by vm.settings.collectAsState()
    if (!settings.eetEnabled) return
    val problem = remember(settings.eetCertPassword) {
        val cert = runCatching { vm.eet.certificate() }.getOrNull()
        when {
            !vm.eet.hasCertificate() -> tr("Pokladna zatím nemá aktivní certifikát EET.")
            cert == null -> tr("Certifikát EET nejde otevřít – heslo nesouhlasí.")
            !cert.isValidAt() -> tr("Certifikát EET už neplatí. Nahrajte nový.")
            else -> null
        }
    } ?: return
    Surface(shape = RoundedCornerShape(18.dp), color = FlosColors.Gold.copy(alpha = 0.28f)) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Info, null, tint = FlosColors.GoldDeep)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("EET", fontWeight = FontWeight.Bold)
                Text(problem, style = MaterialTheme.typography.bodyMedium)
            }
            TextButton(onClick = onSetup) { Text(tr("Nastavit"), fontWeight = FontWeight.Bold) }
        }
    }
}

private fun dayName(d: LocalDate): String =
    tr(StaffSchedule.DAYS[d.dayOfWeek.value - 1]) + " " + d.dayOfMonth + ". " + d.monthValue + ". " + d.year

@Composable
private fun BigCard(title: String, sub: String, icon: ImageVector, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp), color = color, shadowElevation = 3.dp, onClick = onClick, modifier = modifier.height(112.dp)) {
        Box(Modifier.fillMaxSize().background(Brushes.soft(color))) {
            Column(Modifier.padding(14.dp).fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = Color.White, modifier = Modifier.size(26.dp))
                }
                Column {
                    Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(sub, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** A big icon with its name under it, on the background itself (no card), so the lotus shows through. */
@Composable
private fun Tile(t: HomeTile, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            IconBadge(t.icon, t.color, 60.dp)
            if (t.note != null && t.badge) Badge(Modifier.align(Alignment.TopEnd)) { Text(t.note) }
        }
        Spacer(Modifier.height(8.dp))
        Text(t.label, textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold, maxLines = 2, minLines = 2,
            style = MaterialTheme.typography.bodyMedium, overflow = TextOverflow.Ellipsis)
        if (t.note != null && !t.badge)
            Text(t.note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}
