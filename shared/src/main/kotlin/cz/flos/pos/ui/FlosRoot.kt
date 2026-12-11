package cz.flos.pos.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.EventSeat
import androidx.compose.material.icons.rounded.RequestQuote
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.TableView
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.SoupKitchen
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.DeliveryDining
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.TableRestaurant
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.PointOfSale
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.dp
import cz.flos.pos.LocalPlatform

enum class Screen(val label: String, val icon: ImageVector, val onPhoneBar: Boolean) {
    HOME("Domů", Icons.Rounded.Home, true),
    SELL("Prodej", Icons.Rounded.PointOfSale, true),
    TABLES("Stoly", Icons.Rounded.TableRestaurant, true),
    ORDERS("Objednávky", Icons.Rounded.DeliveryDining, true),
    HISTORY("Účtenky", Icons.Rounded.ReceiptLong, false),
    SHIFTS("Přehledy", Icons.Rounded.History, false),
    SCHEDULE("Rozpis směn", Icons.Rounded.CalendarMonth, false),
    PRODUCTS("Produkty", Icons.Rounded.Inventory2, false),
    REPORT("Uzávěrka", Icons.Rounded.Insights, false),
    STATS("Statistiky", Icons.Rounded.BarChart, false),
    RECEIPT_STATS("Statistiky účtenek", Icons.Rounded.QueryStats, false),
    KITCHEN("Kuchyně", Icons.Rounded.SoupKitchen, false),
    CUSTOMERS("Zákazníci", Icons.Rounded.Groups, false),
    RESERVATIONS("Rezervace", Icons.Rounded.EventSeat, false),
    DOCUMENTS("Nabídky a zakázky", Icons.Rounded.RequestQuote, false),
    WAITERS("Obsluha", Icons.Rounded.Badge, false),
    PRODUCT_TOOLS("Excel a štítky", Icons.Rounded.TableView, false),
    SETTINGS("Nastavení", Icons.Rounded.Settings, false),
    ADVANCED("Pokročilé nastavení", Icons.Rounded.Tune, false),
    CASHBOX("Pokladna", Icons.Rounded.Payments, false),
    HELP("Nápověda", Icons.AutoMirrored.Rounded.HelpOutline, false),
    PARKED("Parkoviště QR", Icons.Rounded.LocalParking, false),
    PARKED_CASH("Parkoviště Hotově", Icons.Rounded.LocalParking, false),
    T_PARK("T-Park", Icons.Rounded.LocalParking, false),
    DRIVERS("Řidiči", Icons.Rounded.DeliveryDining, false),
}

/** Navigation icon with the number of unpaid orders on the Orders tab. */
@Composable
private fun NavIcon(s: Screen, openOrders: Int) {
    if (s == Screen.ORDERS && openOrders > 0) {
        BadgedBox(badge = { Badge { Text("$openOrders") } }) { Icon(s.icon, contentDescription = null) }
    } else {
        Icon(s.icon, contentDescription = null)
    }
}

private val LocalWide = compositionLocalOf { false }

/** True on tablets, desktop windows and phones in landscape: the layout then shows panels side by side. */
@Composable
fun isWide(): Boolean = LocalWide.current

/** Entry point shared by Android and Windows. */
@Composable
fun FlosScreen(vm: PosViewModel) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalPlatform provides vm.platform, LocalWide provides (maxWidth >= 600.dp)) {
            FlosTheme { FlosRoot(vm) }
        }
    }
}

@Composable
private fun FlosRoot(vm: PosViewModel) {
    var screen by rememberSaveable { mutableStateOf(if (vm.settings.value.startOnHome) Screen.HOME else Screen.SELL) }
    // Where "back" goes: the screens opened before this one (names, so it survives turning the tablet).
    var backStack by rememberSaveable { mutableStateOf(listOf<String>()) }
    /** Opens [s] from another screen; back returns there. */
    val open: (Screen) -> Unit = { s -> if (s != screen) { backStack = (backStack + screen.name).takeLast(20); screen = s } }
    /** A tab of the bottom bar: a fresh start, back leads to the home screen. */
    val tab: (Screen) -> Unit = { s -> backStack = if (s == Screen.HOME) emptyList() else listOf(Screen.HOME.name); screen = s }
    val canGoBack = backStack.isNotEmpty() || screen != Screen.HOME
    val goBack: () -> Unit = {
        val prev = backStack.lastOrNull()?.let { n -> Screen.entries.firstOrNull { it.name == n } }
        backStack = backStack.dropLast(1)
        screen = prev ?: Screen.HOME
    }
    // The system back gesture / button goes to the previous screen instead of leaving the app.
    LocalPlatform.current.BackHandler(enabled = canGoBack, onBack = goBack)
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    val wide = isWide()
    val settings by vm.settings.collectAsState()
    val allOpen by vm.openOrders.collectAsState()
    // The Orders badge counts unpaid orders; parked bills have their own tile.
    val openOrders = remember(allOpen) { allOpen.filterNot { it.sale.isParked } }
    // Set before anything below is composed, and re-key the tree so every tr() call re-runs on a switch.
    I18n.language = settings.language
    key(settings.language) {

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            // The four screens used most; everything else is a tile on the home screen.
            if (!wide) NavigationBar {
                Screen.entries.filter { it.onPhoneBar }.forEach { s ->
                    NavigationBarItem(
                        selected = screen == s || (s == Screen.HOME && !screen.onPhoneBar),
                        onClick = { tab(s) },
                        icon = { NavIcon(s, openOrders.size) },
                        label = { Text(tr(s.label), maxLines = 1) },
                    )
                }
            }
        },
    ) { padding ->
        val busy by vm.busy.collectAsState()
        Column(Modifier.fillMaxSize().padding(padding)) {
        busy?.let { text ->
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
        }
        // Printing on the main printer: shown at once, so nobody taps "print" again while a slow printer works.
        val printing by vm.printing.collectAsState()
        if (busy == null && printing.isNotEmpty()) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = FlosColors.GoldDeep)
            Text(tr("Tisknu…"), style = MaterialTheme.typography.labelMedium, color = FlosColors.GoldDeep,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
        }
        // A new version in Google Play (Play build only).
        StoreUpdateBanner(vm)
        // Orders from the tables and the website: ringing, taken now or not, and "stop orders".
        OrderControlBar(vm)
        // A bank payment that just arrived: big and green, on every screen.
        PaymentArrivedBanner(vm)
        // A driver is back in a few minutes (Řidiči): red, on every screen, until tapped.
        DriverAlertBanner(vm)
        Row(Modifier.fillMaxSize()) {
            if (wide) NavigationRail(Modifier.verticalScroll(rememberScrollState())) {
                Screen.entries.filter { it.onPhoneBar }.forEach { s ->
                    NavigationRailItem(
                        selected = screen == s || (s == Screen.HOME && !screen.onPhoneBar),
                        onClick = { tab(s) },
                        icon = { NavIcon(s, openOrders.size) },
                        label = { Text(tr(s.label)) },
                    )
                }
            }
            // Screens that print: the Bluetooth printer is connected now, not when the first print is asked for.
            LaunchedEffect(screen) {
                if (screen in PRINTING_SCREENS) vm.warmUpPrinter()
            }
            val needs = when (screen) {
                Screen.SETTINGS, Screen.ADVANCED -> cz.flos.core.Permission.SETTINGS
                Screen.PRODUCTS, Screen.PRODUCT_TOOLS -> cz.flos.core.Permission.PRODUCTS
                Screen.STATS, Screen.RECEIPT_STATS -> cz.flos.core.Permission.STATISTICS
                Screen.REPORT, Screen.SHIFTS -> cz.flos.core.Permission.CLOSE_SHIFT
                Screen.DOCUMENTS -> cz.flos.core.Permission.DOCUMENTS
                else -> null
            }
            // Swipe in from the left edge = back (also where the system has no back gesture, e.g. Windows).
            Box(Modifier.weight(1f).fillMaxHeight().edgeSwipeBack(enabled = canGoBack, onBack = goBack)) {
            if (needs != null && settings.permissions.isNotEmpty() && !vm.can(needs)) NoPermission(tr(needs.label)) else
            when (screen) {
                Screen.HOME -> HomeScreen(vm, open = open)
                Screen.SELL -> SellScreen(vm)
                Screen.SHIFTS -> ShiftsScreen(vm)
                Screen.SCHEDULE -> ScheduleScreen(vm)
                Screen.TABLES -> TablesScreen(vm, onOpen = { open(Screen.SELL) })
                Screen.STATS -> StatsScreen(vm)
                Screen.RECEIPT_STATS -> ReceiptStatsScreen(vm)
                Screen.ORDERS -> OrdersScreen(vm, onEdit = { open(Screen.SELL) })
                Screen.PRODUCTS -> ProductsScreen(vm)
                Screen.HISTORY -> HistoryScreen(vm, onEditOrder = { open(Screen.SELL) })
                Screen.REPORT -> ReportScreen(vm)
                Screen.SETTINGS -> SettingsScreen(vm)
                Screen.KITCHEN -> KitchenScreen(vm)
                Screen.CUSTOMERS -> CustomersScreen(vm)
                Screen.RESERVATIONS -> ReservationsScreen(vm, onSeat = { open(Screen.SELL) })
                Screen.DOCUMENTS -> DocumentsScreen(vm, onSell = { open(Screen.SELL) })
                Screen.WAITERS -> WaitersScreen(vm)
                Screen.PRODUCT_TOOLS -> ProductToolsScreen(vm)
                Screen.ADVANCED -> AdvancedScreen(vm)
                Screen.CASHBOX -> CashboxScreen(vm, open = open)
                Screen.HELP -> HelpScreen(open = open)
                Screen.PARKED -> ParkedScreen(vm, cz.flos.core.ParkedBills.Kind.QR, onEdit = { open(Screen.SELL) })
                Screen.PARKED_CASH -> ParkedScreen(vm, cz.flos.core.ParkedBills.Kind.CASH, onEdit = { open(Screen.SELL) })
                Screen.T_PARK -> ParkedScreen(vm, null, onEdit = { open(Screen.SELL) })
                Screen.DRIVERS -> DriversScreen(vm)
            }
            }
        }
        }
    }
    // An order from a table waiting for the staff (Pokročilé nastavení → Objednávky z QR).
    TableOrderDialog(vm)
    WebOrderDialog(vm)
    WebReservationDialog(vm)
    PrintQuestionDialog(vm)
}
}

/** "Tisknout?": prints that would start by themselves wait here (Nastavení → Tiskárna → Před každým tiskem se zeptat). */
@Composable
private fun PrintQuestionDialog(vm: PosViewModel) {
    val waiting by vm.printQuestion.collectAsState()
    if (waiting.isEmpty()) return
    androidx.compose.material3.AlertDialog(
        onDismissRequest = {},
        icon = { androidx.compose.material3.Icon(Icons.Rounded.Print, null) },
        title = { Text(tr("Tisknout?")) },
        text = {
            androidx.compose.foundation.layout.Column {
                waiting.forEach { Text("• $it") }
            }
        },
        confirmButton = { androidx.compose.material3.Button(onClick = { vm.answerPrint(true) }) { Text(tr("Tisknout")) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { vm.answerPrint(false) }) { Text(tr("Netisknout")) } },
    )
}

/** Shown instead of a screen the current role may not open. */
@Composable
private fun NoPermission(what: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(tr("Nemáte oprávnění: %s. Přepněte obsluhu na vedoucího nebo majitele (PIN).", what), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Screens from which receipts, pre-bills or tickets are printed (the printer is connected when one opens). */
private val PRINTING_SCREENS = setOf(Screen.SELL, Screen.TABLES, Screen.ORDERS, Screen.PARKED, Screen.PARKED_CASH, Screen.T_PARK, Screen.HISTORY)
