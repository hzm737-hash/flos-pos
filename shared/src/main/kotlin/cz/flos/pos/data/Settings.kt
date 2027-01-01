package cz.flos.pos.data

import cz.flos.core.BusinessInfo
import cz.flos.core.CzechBankAccount
import cz.flos.core.PaperWidth
import cz.flos.core.PrinterCharset
import cz.flos.core.PrintSpeed
import cz.flos.core.eet.EetEnvironment
import cz.flos.pos.KeyValueStore
import cz.flos.pos.print.NetworkPrinter
import cz.flos.pos.print.PrinterType
import cz.flos.pos.ui.Language
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppSettings(
    /** Language of the till screens. Receipts always print in Czech. */
    val language: Language = Language.CS,
    val businessName: String = "Moje provozovna",
    val address1: String = "",
    val address2: String = "",
    val ico: String = "",
    val dic: String = "",
    val vatPayer: Boolean = false,
    val footer: String = "Děkujeme za nákup!",
    /** As the user typed it: a domestic account ("19-2000145399/0800") or an IBAN. */
    val bankAccount: String = "",
    val cashier: String = "",
    val paperWidth: PaperWidth = PaperWidth.MM58,
    val charset: PrinterCharset = PrinterCharset.ASCII,
    val printerAddress: String = "",
    val printerName: String = "",
    val autoPrint: Boolean = true,
    /** Nothing prints by itself: every print that would start on its own asks "Tisknout?" first. */
    val askBeforePrint: Boolean = true,
    val printerType: PrinterType = PrinterType.BLUETOOTH,
    /** IP address or host name of a Wi-Fi / LAN printer. */
    val printerHost: String = "",
    val printerPort: Int = NetworkPrinter.DEFAULT_PORT,
    /** Send the drawer-kick pulse through the receipt printer for cash payments. */
    val openDrawer: Boolean = false,
    /** The printer draws the QR code itself (faster); off = Flos sends it as a picture. */
    val printerNativeQr: Boolean = false,
    /** How fast data goes to a Bluetooth / COM printer; faster only if the printer keeps up. */
    val printerSpeed: PrintSpeed = PrintSpeed.NORMAL,

    // ---- EET 2.0 ----
    val eetEnabled: Boolean = false,
    val eetEnvironment: EetEnvironment = EetEnvironment.PLAYGROUND,
    /** Verification mode (overeni): messages are checked but sales are not recorded. */
    val eetVerification: Boolean = false,
    /** EIČ; when empty the DIČ is used. */
    val eetEic: String = "",
    val eetIdJednotky: String = "",
    val eetIdPokl: String = "POKL1",
    /** Response time limit; the law requires at least 2 seconds. */
    val eetTimeoutMs: Int = 3000,
    val eetCertPassword: String = "",

    // ---- Bank payment confirmation and tips ----
    val bankSource: BankSource = BankSource.OFF,
    val imapHost: String = "",
    val imapPort: Int = 993,
    val imapUser: String = "",
    val imapPassword: String = "",
    val imapFolder: String = "INBOX",
    val fioToken: String = "",
    /** ČSOB CEB contract number for Business Connector; its key and certificate stay on this till (see SettingsStore.csobKey). */
    val csobContract: String = "",
    /** Who keeps the tips: staff (outside EET, tax-free up to 7 % of monthly catering revenue) or the business (recorded in EET). */
    val tipsOwner: TipsOwner = TipsOwner.STAFF,
    /** Account for SEPA payments from abroad (a Fio EUR account is best); empty = the main account. */
    val eurAccount: String = "",
    /** Own CZK per EUR rate, e.g. "24,50"; empty = today's ČNB rate. */
    val eurRateManual: String = "",
    /** After how many days an unpaid transfer is shown as overdue. */
    val transferDueDays: Int = 3,
    /** Table names for the table map, separated by commas ("1, 2, 3, Terasa 1"); empty hides the map. */
    val tables: String = "1, 2, 3, 4, 5, 6, 7, 8",

    // ---- Back office ----
    /** Address of the back office, e.g. "https://flos.example.cz". */
    val boUrl: String = "",
    /** Device token from pairing; empty = not paired. */
    val boToken: String = "",
    val boDeviceName: String = "",
    /** Server time of the last catalogue download, so only changes are fetched next time. */
    val boCatalogSince: Long = 0,
    /** Back office ids of categories deleted on this till, waiting to be sent ("12,15"). */
    val boDeletedCategories: String = "",
    /** Staff with their PIN hashes from the back office, as JSON. */
    val boStaff: String = "",
    /** Receipts sent by older versions were corrected once in the back office (day of the bill, storno). */
    val boSalesRefreshed: Boolean = false,
    val boLastSync: Long = 0,

    // ---- Customers ----
    /** Crowns spent for one loyalty point; 0 switches points off. */
    val loyaltyCrownsPerPoint: Int = 100,
    /** Show the cart and total to the customer on a second screen. */
    val customerDisplay: Boolean = false,

    // ---- Prices, discounts and scale labels ----
    /** Service types, one per line ("Rozvoz: +10 %, ceník Rozvoz"), see cz.flos.core.Pricing; empty = none. */
    val serviceTypes: String = "",
    /** Automatic discounts, one rule per line ("Happy hour: 20 %, 15:00-17:00, Po-Pá, kategorie Nápoje"). */
    val discountRules: String = "",
    /** Highest discount in percent a cashier may give by hand; managers and owners are not limited. 100 = no limit. */
    val maxCashierDiscount: Int = 100,
    /** EAN prefixes of scale labels with the weight ("28") and with the price ("29"). */
    val scaleWeightPrefixes: String = "",
    val scalePricePrefixes: String = "",
    val scalePluDigits: Int = 5,

    // ---- Waiters and documents ----
    /** Waiter names besides the back office staff, comma separated. */
    val waiters: String = "",
    /** Waiters who are not on shift now, one per line. */
    val waitersAway: String = "",
    /** Days a quotation is valid by default. */
    val quoteValidDays: Int = 14,

    // ---- Business details, receipt layout, roles ----
    val phone: String = "",
    val email: String = "",
    val web: String = "",
    /** Commercial/trade register entry printed at the bottom ("Zapsáno v OR …"). */
    val registry: String = "",
    /** Opening hours as text, one day or range per line ("Po-Pá 8:00-20:00"). */
    val openingHours: String = "",
    val receiptShowCashier: Boolean = true,
    val receiptItemVat: Boolean = true,
    val receiptBigTotal: Boolean = false,
    val receiptExtraFooter: String = "",
    /** Terms printed on quotations, pro forma invoices and customer orders. */
    val documentTerms: String = "",
    /** Roles of staff without the back office, one per line ("Eva: pokladní"). */
    val staffRoles: String = "",
    /** What roles may not do, see cz.flos.core.Permissions. Empty = everyone may do everything. */
    val permissions: String = "",

    // ---- Messages to customers and the QR menu ----
    val msgReservation: String = cz.flos.core.Notify.RESERVATION,
    val msgReminder: String = cz.flos.core.Notify.REMINDER,
    val msgOrderReady: String = cz.flos.core.Notify.ORDER_READY,
    val msgDocument: String = cz.flos.core.Notify.DOCUMENT,
    /** Public address of the menu: from the back office or the owner's own web. */
    val menuUrl: String = "",
    val menuNote: String = "",
    /** Payment buttons the owner switched off, e.g. "INVOICE,MEAL_VOUCHER,MIXED". Empty = all shown. */
    val hiddenPayments: String = "",

    // ---- Add-ons and kitchen notes ----
    /** Add-ons for whole categories, see cz.flos.core.Addons ("[Pizza] Přísady*: Sýr +15"). */
    val addons: String = "",
    /** Ready-made kitchen notes offered with a product, comma separated. */
    val quickNotes: String = "Pálivé, Extra pálivé, Bez cibule, Bez lepku, Málo propečené, Dobře propečené",

    // ---- Advanced settings (Pokročilé nastavení): optional features, all off until switched on ----
    /** Names of the [AdvFeature]s switched on, comma separated. */
    val advanced: String = "",
    /** Service charge in percent of the bill. */
    val serviceChargePercent: Int = 10,
    /** VAT rate of the service charge (it follows the meal: 12 % in restaurants). */
    val serviceChargeVat: Int = 12,
    /** Tables of each waiter, one per line: "Eva: 1, 2, 3". */
    val waiterTables: String = "",
    /** Own rate for cash in euros ("24,50"); empty = the ČNB rate or the rate from Platby z banky. */
    val eurCashRate: String = "",
    /** Where each table sits on the plan, one per line: "x;y;name" with x and y from 0 to 1. */
    val tablePlan: String = "",
    /** QR ordering: an order from a table waits until the staff accepts it (otherwise it goes straight on the bill). */
    val qrOrderApprove: Boolean = true,
    /** QR ordering: print a kitchen ticket for each accepted order. */
    val qrOrderPrint: Boolean = true,
    /** Web orders (delivery / pick-up): print the order ticket at once when it is accepted. */
    val webOrderPrint: Boolean = true,
    /** Web orders (delivery / pick-up): the order ticket carries a QR payment for the amount (needs the bank account). */
    val webOrderQr: Boolean = true,
    /** Reservations from the website: most guests per booking, days ahead, first and last time, minutes of notice, closed weekdays ("1,7"). */
    val webResMaxGuests: Int = 8,
    val webResDaysAhead: Int = 30,
    val webResFrom: String = "11:00",
    val webResTo: String = "21:00",
    val webResNotice: Int = 60,
    val webResClosedDays: String = "",
    /**
     * QR ordering: the restaurant's own website menu for the tables (e.g. https://pizzafresca.cz/menu).
     * When set, the tables' QR codes open this page with the table and its key (?t=…&k=…), and the
     * website sends the order to the back office. Empty = the Flos menu page, as before.
     */
    val tableMenuUrl: String = "",

    // ---- When orders from the tables and the website are taken (kept by the back office too) ----
    /** Orders from the tables only at [qrHours]; off = any time. */
    val qrHoursOn: Boolean = false,
    /** Seven lines, Monday first, e.g. "11:00-20:30"; an empty line = no orders that day. */
    val qrHours: String = cz.flos.core.OrderHours.DEFAULT_WEEK.joinToString("\n"),
    /** Delivery and pick-up orders from the website only at [webHours]; off = any time. */
    val webHoursOn: Boolean = false,
    val webHours: String = cz.flos.core.OrderHours.DEFAULT_WEEK.joinToString("\n"),
    /** "Stop orders": no new orders from the tables until switched back. */
    val qrPaused: Boolean = false,
    /** "Stop orders": no new orders from the website until switched back. */
    val webPaused: Boolean = false,
    /** What customers see while orders are stopped; empty = the default text. */
    val pauseMessage: String = "",
    /** A table with an open bill may keep ordering after hours. */
    val openTablesAfterHours: Boolean = true,

    // ---- Ringing for a new order ----
    /** A loud ring that repeats until someone stops it; off = one short beep (as before). */
    val orderAlarm: Boolean = false,
    /** ALARM (the phone's alarm sound), RINGTONE (the ringtone) or BEEP (repeated beeps). */
    val orderAlarmSound: String = "ALARM",
    /** How loud the ring is, 10–100 % of the alarm volume, whatever the phone's volume is (put back afterwards). */
    val orderAlarmVolume: Int = 100,
    /** Android: keep checking for orders and ring also with the screen off (a notification stays shown). */
    val orderBackground: Boolean = false,
    /** Category names counted as pizza ("|" between); empty = categories whose name says pizza. */
    val pizzaCategories: String = "",
    /** Days after which an unpaid parked bill is shown as overdue on Home and in the day close (0 = off). */
    val parkedAlertDays: Int = 3,
    /** Where the restaurant delivers, e.g. "Opava"; shown in the customer app, the address must mention it. */
    val webDeliveryArea: String = "",
    /** Smallest delivery order in Kč (items, without the fee) in the customer app; 0 = no minimum. */
    val webMinOrder: Int = 0,
    /** Delivery fee in Kč the customer app adds to delivery orders (0 = none). */
    val webDeliveryFee: Int = 0,
    /** Newest "Smazat testovací data" time the back office announced (epoch ms as text). */
    val boTestResetSeen: String = "",
    /** Time of the back office "Smazat testovací data" this till has already done (epoch ms as text). */
    val boTestResetDone: String = "",
    /** More printers (kitchen, bar, second receipt printer) as JSON, see cz.flos.core.PrinterProfile. */
    val printerProfilesJson: String = "",
    /** The till opens on the home screen with big tiles (otherwise straight on Prodej). */
    val startOnHome: Boolean = true,
    /** Staff rota (Rozpis směn) as JSON, see cz.flos.core.StaffSchedule. */
    val staffScheduleJson: String = "",
    /** Menu numbers left out of names on every print ("25. Tutta Fresca" prints "Tutta Fresca"). */
    val printStripNumbers: Boolean = true,
    /** The clearer receipt: bigger item names, "2 ks x" lines, big total, KOPIE banner, number/time/till at the bottom. */
    val receiptModern: Boolean = true,
    /** The scale button "Prodej na váhu" on the sale screen. */
    val weightSaleButton: Boolean = true,
    /** The "Půl na půl" button on the sale screen (half & half pizza in one line). */
    val halfHalfButton: Boolean = true,
    /** What is sold out now ("Vyprodáno"), as cz.flos.core.SoldOut JSON; empty = nothing. */
    val soldOutJson: String = "",
    /** After the ring is muted, a short soft beep every so many minutes while an order still waits; 0 = never. */
    val orderRemindMinutes: Int = 2,
    /** Print the receipt when the bank confirms a web order paid with the QR code on its ticket (the customer is usually not in the shop). */
    val deliveryPaidPrint: Boolean = false,
    /** Volume of the payment chime, 10–100 %. */
    val paymentChimeVolume: Int = 80,
    /** A soft "ding-ding" and a green banner when the bank confirms a payment. */
    val paymentChime: Boolean = true,
) {
    /** The ordering hours and "stop orders" as the back office keeps them. */
    val orderControl: cz.flos.core.OrderControl get() = cz.flos.core.OrderControl(
        qrHoursOn = qrHoursOn, qrHours = weekOf(qrHours), webHoursOn = webHoursOn, webHours = weekOf(webHours),
        qrPaused = qrPaused, webPaused = webPaused, pauseMessage = pauseMessage, openTablesAfterHours = openTablesAfterHours,
    )

    /** These settings with the ordering hours and "stop orders" from [c]. */
    fun withOrderControl(c: cz.flos.core.OrderControl) = copy(
        qrHoursOn = c.qrHoursOn, qrHours = weekOf(c.qrHours.joinToString("\n")).joinToString("\n"),
        webHoursOn = c.webHoursOn, webHours = weekOf(c.webHours.joinToString("\n")).joinToString("\n"),
        qrPaused = c.qrPaused, webPaused = c.webPaused, pauseMessage = c.pauseMessage, openTablesAfterHours = c.openTablesAfterHours,
    )

    private fun weekOf(text: String): List<String> = text.split('\n').map { it.trim() }.let { l -> List(7) { l.getOrElse(it) { "" } } }

    /** True when the optional feature [f] is switched on in Pokročilé nastavení. */
    fun on(f: AdvFeature): Boolean = f.name in advancedSet
    val advancedSet: Set<String> get() = advanced.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    val eurCashRateOverride: Double? get() = eurCashRate.replace(',', '.').trim().toDoubleOrNull()?.takeIf { it > 0 }
    /** Waiter name → their tables, from [waiterTables]. */
    val waiterTableMap: Map<String, List<String>> get() = waiterTables.lines().mapNotNull { line ->
        val i = line.indexOf(':')
        if (i <= 0) null else line.substring(0, i).trim() to line.substring(i + 1).split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
    }.filter { it.first.isNotEmpty() }.toMap()

    /** Table name → its place on the plan (x, y from 0 to 1), from [tablePlan]. */
    val tablePositions: Map<String, Pair<Float, Float>> get() = tablePlan.lines().mapNotNull { line ->
        val parts = line.split(';', limit = 3)
        if (parts.size < 3) return@mapNotNull null
        val x = parts[0].trim().toFloatOrNull() ?: return@mapNotNull null
        val y = parts[1].trim().toFloatOrNull() ?: return@mapNotNull null
        parts[2].trim().takeIf { it.isNotEmpty() }?.let { it to (x.coerceIn(0f, 1f) to y.coerceIn(0f, 1f)) }
    }.toMap()

    val hiddenPaymentSet: Set<String> get() = hiddenPayments.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    val scale: cz.flos.core.ScaleSettings get() = cz.flos.core.ScaleSettings(scaleWeightPrefixes, scalePricePrefixes, scalePluDigits)
    val serviceTypeList: List<cz.flos.core.ServiceType> get() = cz.flos.core.Pricing.parseServiceTypes(serviceTypes)
    val discountRuleList: List<cz.flos.core.DiscountRule> get() = cz.flos.core.Pricing.parseRules(discountRules)

    val paired: Boolean get() = boToken.isNotBlank() && boUrl.isNotBlank()

    val tableList: List<String> get() = tables.split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /** IBAN for the SEPA QR code: the EUR account when set, otherwise the main account. */
    val eurIban: String? get() = eurAccount.takeIf { it.isNotBlank() }?.let { CzechBankAccount.toIban(it) } ?: iban
    val eurRateOverride: Double? get() = eurRateManual.replace(',', '.').trim().toDoubleOrNull()?.takeIf { it > 0 }
    val effectiveEic: String get() = eetEic.ifBlank { dic }.replace(" ", "").uppercase()

    val iban: String? get() = bankAccount.takeIf { it.isNotBlank() }?.let { CzechBankAccount.toIban(it) }

    val business: BusinessInfo
        get() = BusinessInfo(
            name = businessName,
            addressLines = listOf(address1, address2),
            ico = ico,
            dic = dic,
            vatPayer = vatPayer,
            footer = footer,
            contacts = listOfNotNull(
                listOf(phone.takeIf { it.isNotBlank() }?.let { "tel. $it" }, email.takeIf { it.isNotBlank() }).filterNotNull().joinToString(" · ").ifBlank { null },
                web.takeIf { it.isNotBlank() },
            ),
            registry = registry,
            style = cz.flos.core.ReceiptStyle(receiptShowCashier, receiptItemVat, receiptBigTotal, receiptExtraFooter, documentTerms,
                modern = receiptModern, stripNumbers = printStripNumbers, tillName = boDeviceName),
        )
}

enum class BankSource(val label: String) {
    OFF("Vypnuto"),
    EMAIL("E-mail od banky (jakákoli banka)"),
    FIO("Fio banka API"),
    CSOB("ČSOB Business Connector"),
}

enum class TipsOwner(val label: String) {
    STAFF("Zaměstnancům"),
    BUSINESS("Provozovně"),
}

/** Settings live in a [KeyValueStore] and are exposed as a StateFlow for the UI. */
class SettingsStore(private val prefs: KeyValueStore) {
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    private fun str(key: String, def: String) = prefs.get(key) ?: def
    private fun int(key: String, def: Int) = prefs.get(key)?.toIntOrNull() ?: def
    private fun bool(key: String, def: Boolean) = prefs.get(key)?.toBooleanStrictOrNull() ?: def
    private inline fun <reified E : Enum<E>> enum(key: String, def: E): E =
        prefs.get(key)?.let { v -> enumValues<E>().firstOrNull { it.name == v } } ?: def

    private fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            language = Language.entries.firstOrNull { it.code == prefs.get("language") } ?: d.language,
            businessName = str("businessName", d.businessName),
            address1 = str("address1", d.address1),
            address2 = str("address2", d.address2),
            ico = str("ico", d.ico),
            dic = str("dic", d.dic),
            vatPayer = bool("vatPayer", d.vatPayer),
            footer = str("footer", d.footer),
            bankAccount = str("bankAccount", d.bankAccount),
            cashier = str("cashier", d.cashier),
            paperWidth = enum("paperWidth", d.paperWidth),
            charset = enum("charset", d.charset),
            printerAddress = str("printerAddress", d.printerAddress),
            printerName = str("printerName", d.printerName),
            autoPrint = bool("autoPrint", d.autoPrint),
            askBeforePrint = bool("askBeforePrint", d.askBeforePrint),
            printerType = enum("printerType", d.printerType),
            printerHost = str("printerHost", d.printerHost),
            printerPort = int("printerPort", d.printerPort),
            openDrawer = bool("openDrawer", d.openDrawer),
            printerNativeQr = bool("printerNativeQr", d.printerNativeQr),
            printerSpeed = enum("printerSpeed", d.printerSpeed),
            eetEnabled = bool("eetEnabled", d.eetEnabled),
            eetEnvironment = enum("eetEnvironment", d.eetEnvironment),
            eetVerification = bool("eetVerification", d.eetVerification),
            eetEic = str("eetEic", d.eetEic),
            eetIdJednotky = str("eetIdJednotky", d.eetIdJednotky),
            eetIdPokl = str("eetIdPokl", d.eetIdPokl),
            eetTimeoutMs = int("eetTimeoutMs", d.eetTimeoutMs),
            eetCertPassword = str("eetCertPassword", d.eetCertPassword),
            bankSource = enum("bankSource", d.bankSource),
            imapHost = str("imapHost", d.imapHost),
            imapPort = int("imapPort", d.imapPort),
            imapUser = str("imapUser", d.imapUser),
            imapPassword = str("imapPassword", d.imapPassword),
            imapFolder = str("imapFolder", d.imapFolder),
            fioToken = str("fioToken", d.fioToken),
            csobContract = str("csobContract", d.csobContract),
            tipsOwner = enum("tipsOwner", d.tipsOwner),
            eurAccount = str("eurAccount", d.eurAccount),
            eurRateManual = str("eurRateManual", d.eurRateManual),
            transferDueDays = int("transferDueDays", d.transferDueDays),
            tables = str("tables", d.tables),
            boUrl = str("boUrl", d.boUrl),
            boToken = str("boToken", d.boToken),
            boDeviceName = str("boDeviceName", d.boDeviceName),
            boCatalogSince = prefs.get("boCatalogSince")?.toLongOrNull() ?: d.boCatalogSince,
            boDeletedCategories = str("boDeletedCategories", d.boDeletedCategories),
            boStaff = str("boStaff", d.boStaff),
            boSalesRefreshed = bool("boSalesRefreshed", d.boSalesRefreshed),
            boLastSync = prefs.get("boLastSync")?.toLongOrNull() ?: d.boLastSync,
            loyaltyCrownsPerPoint = int("loyaltyCrownsPerPoint", d.loyaltyCrownsPerPoint),
            customerDisplay = bool("customerDisplay", d.customerDisplay),
            serviceTypes = str("serviceTypes", d.serviceTypes),
            discountRules = str("discountRules", d.discountRules),
            maxCashierDiscount = int("maxCashierDiscount", d.maxCashierDiscount),
            scaleWeightPrefixes = str("scaleWeightPrefixes", d.scaleWeightPrefixes),
            scalePricePrefixes = str("scalePricePrefixes", d.scalePricePrefixes),
            scalePluDigits = int("scalePluDigits", d.scalePluDigits),
            waiters = str("waiters", d.waiters),
            waitersAway = str("waitersAway", d.waitersAway),
            quoteValidDays = int("quoteValidDays", d.quoteValidDays),
            phone = str("phone", d.phone),
            email = str("email", d.email),
            web = str("web", d.web),
            registry = str("registry", d.registry),
            openingHours = str("openingHours", d.openingHours),
            receiptShowCashier = bool("receiptShowCashier", d.receiptShowCashier),
            receiptItemVat = bool("receiptItemVat", d.receiptItemVat),
            receiptBigTotal = bool("receiptBigTotal", d.receiptBigTotal),
            receiptExtraFooter = str("receiptExtraFooter", d.receiptExtraFooter),
            documentTerms = str("documentTerms", d.documentTerms),
            staffRoles = str("staffRoles", d.staffRoles),
            permissions = str("permissions", d.permissions),
            msgReservation = str("msgReservation", d.msgReservation),
            msgReminder = str("msgReminder", d.msgReminder),
            msgOrderReady = str("msgOrderReady", d.msgOrderReady),
            msgDocument = str("msgDocument", d.msgDocument),
            menuUrl = str("menuUrl", d.menuUrl),
            menuNote = str("menuNote", d.menuNote),
            hiddenPayments = str("hiddenPayments", d.hiddenPayments),
            addons = str("addons", d.addons),
            quickNotes = str("quickNotes", d.quickNotes),
            advanced = str("advanced", d.advanced),
            serviceChargePercent = int("serviceChargePercent", d.serviceChargePercent),
            serviceChargeVat = int("serviceChargeVat", d.serviceChargeVat),
            waiterTables = str("waiterTables", d.waiterTables),
            tablePlan = str("tablePlan", d.tablePlan),
            qrOrderApprove = bool("qrOrderApprove", d.qrOrderApprove),
            qrOrderPrint = bool("qrOrderPrint", d.qrOrderPrint),
            webOrderPrint = bool("webOrderPrint", d.webOrderPrint),
            webOrderQr = bool("webOrderQr", d.webOrderQr),
            webResMaxGuests = int("webResMaxGuests", d.webResMaxGuests),
            webResDaysAhead = int("webResDaysAhead", d.webResDaysAhead),
            webResFrom = str("webResFrom", d.webResFrom),
            webResTo = str("webResTo", d.webResTo),
            webResNotice = int("webResNotice", d.webResNotice),
            webResClosedDays = str("webResClosedDays", d.webResClosedDays),
            tableMenuUrl = str("tableMenuUrl", d.tableMenuUrl),
            qrHoursOn = bool("qrHoursOn", d.qrHoursOn),
            qrHours = str("qrHours", d.qrHours),
            webHoursOn = bool("webHoursOn", d.webHoursOn),
            webHours = str("webHours", d.webHours),
            qrPaused = bool("qrPaused", d.qrPaused),
            webPaused = bool("webPaused", d.webPaused),
            pauseMessage = str("pauseMessage", d.pauseMessage),
            openTablesAfterHours = bool("openTablesAfterHours", d.openTablesAfterHours),
            orderAlarm = bool("orderAlarm", d.orderAlarm),
            orderAlarmSound = str("orderAlarmSound", d.orderAlarmSound),
            orderAlarmVolume = int("orderAlarmVolume", d.orderAlarmVolume).coerceIn(10, 100),
            orderBackground = bool("orderBackground", d.orderBackground),
            pizzaCategories = str("pizzaCategories", d.pizzaCategories),
            parkedAlertDays = int("parkedAlertDays", d.parkedAlertDays),
            webDeliveryArea = str("webDeliveryArea", d.webDeliveryArea),
            webMinOrder = int("webMinOrder", d.webMinOrder),
            webDeliveryFee = int("webDeliveryFee", d.webDeliveryFee),
            boTestResetSeen = str("boTestResetSeen", d.boTestResetSeen),
            boTestResetDone = str("boTestResetDone", d.boTestResetDone),
            printerProfilesJson = str("printerProfilesJson", d.printerProfilesJson),
            startOnHome = bool("startOnHome", d.startOnHome),
            staffScheduleJson = str("staffScheduleJson", d.staffScheduleJson),
            printStripNumbers = bool("printStripNumbers", d.printStripNumbers),
            receiptModern = bool("receiptModern", d.receiptModern),
            weightSaleButton = bool("weightSaleButton", d.weightSaleButton),
            halfHalfButton = bool("halfHalfButton", d.halfHalfButton),
            soldOutJson = str("soldOutJson", d.soldOutJson),
            orderRemindMinutes = int("orderRemindMinutes", d.orderRemindMinutes),
            deliveryPaidPrint = bool("deliveryPaidPrint", d.deliveryPaidPrint),
            paymentChimeVolume = int("paymentChimeVolume", d.paymentChimeVolume),
            paymentChime = bool("paymentChime", d.paymentChime),
            eurCashRate = str("eurCashRate", d.eurCashRate),
        )
    }

    @Synchronized
    fun update(transform: (AppSettings) -> AppSettings) {
        val old = _state.value
        val s = transform(old)
        val values = toMap(s)
        // Remember what changed here, so the back office gets it (and the later change wins there).
        val before = toMap(old)
        val changed = values.filter { (k, v) -> before[k] != v && cz.flos.core.backoffice.TillSettingKeys.synced(k) }.keys
        if (changed.isEmpty()) prefs.put(values) else {
            val now = System.currentTimeMillis()
            val pending = pendingChanges() + changed.associateWith { now }
            prefs.put(values + (PENDING to encodePending(pending)))
        }
        _state.value = s
    }

    // ---- Settings shared with the back office ----

    /** Settings changed here and not yet confirmed by the back office: key → when. */
    private fun pendingChanges(): Map<String, Long> = prefs.get(PENDING).orEmpty().lines().mapNotNull { line ->
        val i = line.lastIndexOf('=')
        if (i <= 0) null else line.substring(0, i) to (line.substring(i + 1).toLongOrNull() ?: return@mapNotNull null)
    }.toMap()

    private fun encodePending(p: Map<String, Long>) = p.entries.joinToString("\n") { "${it.key}=${it.value}" }

    /** Server time of the last settings answer from the back office; 0 = never (then everything is sent). */
    fun settingsSince(): Long = prefs.get(SINCE)?.toLongOrNull() ?: 0

    /** Starts again from scratch, e.g. after pairing with another back office. */
    fun resetSettingsSync() = prefs.put(mapOf(SINCE to "0"))

    /** What goes to the back office: the changes made here, or the first time everything (0 = not changed here). */
    @Synchronized
    fun settingsToSend(): Map<String, cz.flos.core.backoffice.BoSettingChange> {
        val pending = pendingChanges()
        val values = toMap(_state.value).filterKeys { cz.flos.core.backoffice.TillSettingKeys.synced(it) }
        val keys = if (settingsSince() == 0L) values.keys else pending.keys.filter { it in values }
        return keys.associateWith { cz.flos.core.backoffice.BoSettingChange(values.getValue(it), pending[it] ?: 0) }
    }

    /**
     * Takes the back office's answer: what was sent is no longer pending (unless changed again meanwhile),
     * and the settings changed elsewhere are used here, except those changed here again in the meantime.
     * Returns how many settings changed.
     */
    @Synchronized
    fun applyRemote(sent: Map<String, Long>, remote: Map<String, String>, serverTime: Long): Int {
        val pending = pendingChanges().filter { (k, t) -> sent[k] != t }
        val current = toMap(_state.value)
        val take = remote.filter { (k, v) -> k !in pending && cz.flos.core.backoffice.TillSettingKeys.synced(k) && k in current && v.length <= 20_000 }
            .mapValues { (k, v) -> if (k == "advanced") keepLocalFeatures(v) else v }
            .filter { (k, v) -> current[k] != v }
        prefs.put(take + mapOf(PENDING to encodePending(pending), SINCE to serverTime.toString()))
        if (take.isNotEmpty()) _state.value = load()
        return take.size
    }

    /** Whether this till takes its settings from the back office is decided on the till itself. */
    private fun keepLocalFeatures(remote: String): String {
        val own = AdvFeature.BO_SETTINGS.name
        val set = remote.split(',').map { it.trim() }.filter { it.isNotEmpty() && it != own }.toMutableList()
        if (_state.value.on(AdvFeature.BO_SETTINGS)) set += own
        return set.joinToString(",")
    }

    /**
     * Everything a backup needs: all settings (secrets in plain text, as the app uses them) and the
     * receipt and order counters, so numbering continues after a restore.
     */
    fun exportAll(): Map<String, String> {
        val s = _state.value
        val year = java.time.LocalDate.now().year
        val counters = ((year - 1)..(year + 1)).map { "receiptSeq_$it" } + "orderSeq" + "parkedSeq" + "parkedCashSeq" + "qrSymbolSeq" +
            listOf("imapValidity_${s.imapUser}", "imapUid_${s.imapUser}")
        return toMap(s) + counters.mapNotNull { k -> prefs.get(k)?.let { k to it } }
    }

    private fun toMap(s: AppSettings): Map<String, String> =
            mapOf(
                "language" to s.language.code,
                "businessName" to s.businessName,
                "address1" to s.address1,
                "address2" to s.address2,
                "ico" to s.ico,
                "dic" to s.dic,
                "vatPayer" to s.vatPayer.toString(),
                "footer" to s.footer,
                "bankAccount" to s.bankAccount,
                "cashier" to s.cashier,
                "paperWidth" to s.paperWidth.name,
                "charset" to s.charset.name,
                "printerAddress" to s.printerAddress,
                "printerName" to s.printerName,
                "autoPrint" to s.autoPrint.toString(),
                "askBeforePrint" to s.askBeforePrint.toString(),
                "printerType" to s.printerType.name,
                "printerHost" to s.printerHost,
                "printerPort" to s.printerPort.toString(),
                "openDrawer" to s.openDrawer.toString(),
                "printerNativeQr" to s.printerNativeQr.toString(),
                "printerSpeed" to s.printerSpeed.name,
                "eetEnabled" to s.eetEnabled.toString(),
                "eetEnvironment" to s.eetEnvironment.name,
                "eetVerification" to s.eetVerification.toString(),
                "eetEic" to s.eetEic,
                "eetIdJednotky" to s.eetIdJednotky,
                "eetIdPokl" to s.eetIdPokl,
                "eetTimeoutMs" to s.eetTimeoutMs.toString(),
                "eetCertPassword" to s.eetCertPassword,
                "bankSource" to s.bankSource.name,
                "imapHost" to s.imapHost,
                "imapPort" to s.imapPort.toString(),
                "imapUser" to s.imapUser,
                "imapPassword" to s.imapPassword,
                "imapFolder" to s.imapFolder,
                "fioToken" to s.fioToken,
                "csobContract" to s.csobContract,
                "tipsOwner" to s.tipsOwner.name,
                "eurAccount" to s.eurAccount,
                "eurRateManual" to s.eurRateManual,
                "transferDueDays" to s.transferDueDays.toString(),
                "tables" to s.tables,
                "boUrl" to s.boUrl,
                "boToken" to s.boToken,
                "boDeviceName" to s.boDeviceName,
                "boCatalogSince" to s.boCatalogSince.toString(),
                "boDeletedCategories" to s.boDeletedCategories,
                "boStaff" to s.boStaff,
                "boSalesRefreshed" to s.boSalesRefreshed.toString(),
                "boLastSync" to s.boLastSync.toString(),
                "loyaltyCrownsPerPoint" to s.loyaltyCrownsPerPoint.toString(),
                "customerDisplay" to s.customerDisplay.toString(),
                "serviceTypes" to s.serviceTypes,
                "discountRules" to s.discountRules,
                "maxCashierDiscount" to s.maxCashierDiscount.toString(),
                "scaleWeightPrefixes" to s.scaleWeightPrefixes,
                "scalePricePrefixes" to s.scalePricePrefixes,
                "scalePluDigits" to s.scalePluDigits.toString(),
                "waiters" to s.waiters,
                "waitersAway" to s.waitersAway,
                "quoteValidDays" to s.quoteValidDays.toString(),
                "phone" to s.phone,
                "email" to s.email,
                "web" to s.web,
                "registry" to s.registry,
                "openingHours" to s.openingHours,
                "receiptShowCashier" to s.receiptShowCashier.toString(),
                "receiptItemVat" to s.receiptItemVat.toString(),
                "receiptBigTotal" to s.receiptBigTotal.toString(),
                "receiptExtraFooter" to s.receiptExtraFooter,
                "documentTerms" to s.documentTerms,
                "staffRoles" to s.staffRoles,
                "permissions" to s.permissions,
                "msgReservation" to s.msgReservation,
                "msgReminder" to s.msgReminder,
                "msgOrderReady" to s.msgOrderReady,
                "msgDocument" to s.msgDocument,
                "menuUrl" to s.menuUrl,
                "menuNote" to s.menuNote,
                "hiddenPayments" to s.hiddenPayments,
                "addons" to s.addons,
                "quickNotes" to s.quickNotes,
                "advanced" to s.advanced,
                "serviceChargePercent" to s.serviceChargePercent.toString(),
                "serviceChargeVat" to s.serviceChargeVat.toString(),
                "waiterTables" to s.waiterTables,
                "tablePlan" to s.tablePlan,
                "qrOrderApprove" to s.qrOrderApprove.toString(),
                "qrOrderPrint" to s.qrOrderPrint.toString(),
                "webOrderPrint" to s.webOrderPrint.toString(),
                "webOrderQr" to s.webOrderQr.toString(),
                "webResMaxGuests" to s.webResMaxGuests.toString(),
                "webResDaysAhead" to s.webResDaysAhead.toString(),
                "webResFrom" to s.webResFrom,
                "webResTo" to s.webResTo,
                "webResNotice" to s.webResNotice.toString(),
                "webResClosedDays" to s.webResClosedDays,
                "tableMenuUrl" to s.tableMenuUrl,
                "qrHoursOn" to s.qrHoursOn.toString(),
                "qrHours" to s.qrHours,
                "webHoursOn" to s.webHoursOn.toString(),
                "webHours" to s.webHours,
                "qrPaused" to s.qrPaused.toString(),
                "webPaused" to s.webPaused.toString(),
                "pauseMessage" to s.pauseMessage,
                "openTablesAfterHours" to s.openTablesAfterHours.toString(),
                "orderAlarm" to s.orderAlarm.toString(),
                "orderAlarmSound" to s.orderAlarmSound,
                "orderAlarmVolume" to s.orderAlarmVolume.toString(),
                "orderBackground" to s.orderBackground.toString(),
                "pizzaCategories" to s.pizzaCategories,
                "parkedAlertDays" to s.parkedAlertDays.toString(),
                "webDeliveryArea" to s.webDeliveryArea,
                "webMinOrder" to s.webMinOrder.toString(),
                "webDeliveryFee" to s.webDeliveryFee.toString(),
                "boTestResetSeen" to s.boTestResetSeen,
                "boTestResetDone" to s.boTestResetDone,
                "printerProfilesJson" to s.printerProfilesJson,
                "startOnHome" to s.startOnHome.toString(),
                "staffScheduleJson" to s.staffScheduleJson,
                "printStripNumbers" to s.printStripNumbers.toString(),
                "receiptModern" to s.receiptModern.toString(),
                "weightSaleButton" to s.weightSaleButton.toString(),
                "halfHalfButton" to s.halfHalfButton.toString(),
                "soldOutJson" to s.soldOutJson,
                "orderRemindMinutes" to s.orderRemindMinutes.toString(),
                "deliveryPaidPrint" to s.deliveryPaidPrint.toString(),
                "paymentChimeVolume" to s.paymentChimeVolume.toString(),
                "paymentChime" to s.paymentChime.toString(),
                "eurCashRate" to s.eurCashRate,
            )

    private companion object {
        const val PENDING = "boSettingsPending"
        const val SINCE = "boSettingsSince"
    }

    /** Where reading the mailbox stopped: UIDVALIDITY and the last UID read. */
    fun imapPosition(account: String): Pair<Long, Long> =
        (prefs.get("imapValidity_$account")?.toLongOrNull() ?: 0L) to (prefs.get("imapUid_$account")?.toLongOrNull() ?: 0L)

    fun saveImapPosition(account: String, validity: Long, uid: Long) =
        prefs.put(mapOf("imapValidity_$account" to validity.toString(), "imapUid_$account" to uid.toString()))

    // ---- ČSOB Business Connector: key and certificate of this till, never sent to the back office ----

    /** Private key (PKCS#8, Base64) that belongs to [csobCert]; saved encrypted. */
    fun csobKey(): String? = prefs.get("csobKey")?.takeIf { it.isNotBlank() }
    /** Key of a certificate request that waits for the certificate from CEB. */
    fun csobPendingKey(): String? = prefs.get("csobPendingKey")?.takeIf { it.isNotBlank() }
    /** Certificate issued by CEB (PEM). */
    fun csobCert(): String? = prefs.get("csobCert")?.takeIf { it.isNotBlank() }

    fun saveCsobPendingKey(key: String) = prefs.put(mapOf("csobPendingKey" to key))

    /** The key and certificate that now work; a waiting request is dropped. The position is reset, the new certificate starts afresh. */
    fun saveCsobCertificate(key: String, certPem: String) =
        prefs.put(mapOf("csobKey" to key, "csobCert" to certPem, "csobPendingKey" to ""))

    fun clearCsobCertificate() = prefs.put(mapOf("csobKey" to "", "csobCert" to "", "csobPendingKey" to ""))

    /** Id of this till for Business Connector, made once. */
    fun csobAppGuid(): String = prefs.get("csobAppGuid")?.takeIf { it.length == 36 }
        ?: java.util.UUID.randomUUID().toString().also { prefs.put(mapOf("csobAppGuid" to it)) }

    /** QueryTimestamp of the last complete check for a contract; null = not asked yet. */
    fun csobPosition(contract: String): String? = prefs.get("csobTs_$contract")?.takeIf { it.isNotBlank() }

    fun saveCsobPosition(contract: String, timestamp: String) = prefs.put(mapOf("csobTs_$contract" to timestamp))

    /** Orders started and left unfinished ("Rozpracované"), as JSON; kept through a restart. */
    var asideCarts: String
        get() = prefs.get("asideCarts").orEmpty()
        set(v) = prefs.put(mapOf("asideCarts" to v))

    private fun nextIn(key: String): Int = int(key, 0) + 1

    /** The number the next receipt will get, without using it up. */
    fun peekReceiptNumber(year: Int): String = "$year-" + nextIn("receiptSeq_$year").toString().padStart(6, '0')

    /** Next receipt number in the form "2025-000001"; the counter restarts every year. */
    @Synchronized
    fun nextReceiptNumber(year: Int): String {
        val key = "receiptSeq_$year"
        val next = nextIn(key)
        prefs.put(mapOf(key to next.toString()))
        return "$year-" + next.toString().padStart(6, '0')
    }

    /** Receipt and order numbers start again from 1 (after test data was cleared). */
    @Synchronized
    fun restartNumbering() {
        val year = java.time.LocalDate.now().year
        prefs.put(((year - 1)..(year + 1)).associate { "receiptSeq_$it" to "0" } + ("orderSeq" to "0") + ("parkedSeq" to "0") + ("parkedCashSeq" to "0"))
    }

    /** Next number for an open order (delivery, table); separate from receipt numbers. */
    @Synchronized
    fun nextOrderNumber(): Int {
        val next = nextIn("orderSeq")
        prefs.put(mapOf("orderSeq" to next.toString()))
        return next
    }

    /** Next number for the variable symbol of a QR payment shown before the receipt exists (see ParkedBills.paymentSymbol). */
    @Synchronized
    fun nextPaymentSymbolNumber(): Int {
        val next = nextIn("qrSymbolSeq")
        prefs.put(mapOf("qrSymbolSeq" to next.toString()))
        return next
    }

    /** Next parked bill number (Q-0001… / C-0001…); each parking has its own counter, apart from receipts and orders. */
    @Synchronized
    fun nextParkedNumber(kind: cz.flos.core.ParkedBills.Kind = cz.flos.core.ParkedBills.Kind.QR): Int {
        val key = if (kind == cz.flos.core.ParkedBills.Kind.CASH) "parkedCashSeq" else "parkedSeq"
        val next = nextIn(key)
        prefs.put(mapOf(key to next.toString()))
        return next
    }
}
