package cz.flos.pos.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cz.flos.core.Align
import cz.flos.core.Cart
import cz.flos.core.DailyReport
import cz.flos.core.DocumentKind
import cz.flos.core.CartItem
import cz.flos.core.VatRate
import cz.flos.core.EetReceiptInfo
import cz.flos.core.EscPosEncoder
import cz.flos.core.Money
import cz.flos.core.PaymentMethod
import cz.flos.core.QrPlatba
import cz.flos.core.Qty
import cz.flos.core.Receipt
import cz.flos.core.ReceiptBlock
import cz.flos.core.ReceiptLayout
import cz.flos.pos.FlosContainer
import cz.flos.pos.data.AppSettings
import cz.flos.pos.data.CategoryEntity
import cz.flos.pos.data.EetRecordEntity
import cz.flos.pos.data.EetStatus
import cz.flos.pos.data.ProductEntity
import cz.flos.pos.data.SaleEntity
import cz.flos.pos.data.SaleItemEntity
import cz.flos.pos.data.SaleStatus
import cz.flos.pos.data.SaleWithItems
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import cz.flos.pos.data.CashDao
import cz.flos.pos.data.CashKind
import cz.flos.pos.data.CashMovementEntity
import cz.flos.pos.data.CashState
import cz.flos.pos.data.BankPaymentEntity
import cz.flos.pos.data.BankSource
import cz.flos.pos.data.TipsOwner
import cz.flos.pos.data.TransferStatus
import cz.flos.pos.bank.BankCheck
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import androidx.room.useWriterConnection
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Product id of lines typed in by hand (not in the catalogue); the back office stores them without a product. */
const val MANUAL_ITEM_ID = 0L

/** Product id of the service charge line (Pokročilé nastavení → Servisní poplatek). */
const val SERVICE_CHARGE_ID = -1L

class PosViewModel(private val flos: FlosContainer) : ViewModel() {
    val platform = flos.platform
    private val catalog = flos.database.catalog()
    private val salesDao = flos.database.sales()
    private val eetDao = flos.database.eet()
    private val cashDao: CashDao = flos.database.cash()
    private val bankDao = flos.database.bank()
    private val customerDao = flos.database.customers()
    val printer = flos.printer
    val eet = flos.eet

    val settings: StateFlow<AppSettings> = flos.settings.state

    /** What waits for "Tisknout / Netisknout": one line per document, all answered together. */
    private val _printQuestion = MutableStateFlow<List<String>>(emptyList())
    val printQuestion: StateFlow<List<String>> = _printQuestion
    private class PendingPrint(val label: String, val job: () -> Unit, val skip: () -> Unit, val back: (() -> Unit)?)
    private val pendingPrints = mutableListOf<PendingPrint>()
    /** The print question can be taken back ("Zpět"): a bill was just parked and is still open. */
    private val _printBack = MutableStateFlow(false)
    val printBack: StateFlow<Boolean> = _printBack.asStateFlow()
    /** A bill went back into the cart ("Zpět" in the print question): the sale screen opens. */
    private val _openSale = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val openSale: kotlinx.coroutines.flow.SharedFlow<Unit> = _openSale

    /** Variable symbol given to the cart on the till before payment (QR on the screen or a pre-bill), with that cart. */
    private var qrReservation: Pair<Cart, String>? = null

    /** Symbols just given to open orders, for a list entry read before the database had them. */
    private val orderSymbols = mutableMapOf<Long, String>()

    val categories = catalog.categories().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val products = catalog.products().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val recentSales = salesDao.recent().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    /** EET records that are still waiting to be sent or were rejected. */
    val eetOpen = eetDao.open().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val eetRecent = eetDao.recent().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Orders waiting for payment (delivery, takeaway, a table). */
    val openOrders = salesDao.openOrders().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Parked bills waiting for payment (pre-bill P-0001 printed, no receipt and no EET yet). */
    val parkedBills: StateFlow<List<SaleWithItems>> = openOrders.map { list -> list.filter { it.sale.isParked } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Ticks every 10 minutes, so a bill becomes overdue without anything else changing. */
    private val tenMinutes = kotlinx.coroutines.flow.flow { while (true) { emit(Unit); kotlinx.coroutines.delay(600_000L) } }

    /**
     * Parked bills still unpaid after "parkedAlertDays" days (0 = no alert), oldest first: shown in red on Home and
     * in the day close, so someone calls the customer.
     */
    val overdueParked: StateFlow<List<SaleWithItems>> = combine(parkedBills, settings, tenMinutes) { bills, s, _ ->
        if (s.parkedAlertDays <= 0) emptyList()
        else {
            val before = System.currentTimeMillis() - s.parkedAlertDays * 86_400_000L
            bills.filter { (it.sale.openedAt ?: it.sale.createdAt) < before }.sortedBy { it.sale.openedAt ?: it.sale.createdAt }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Cash that should be in the drawer since the last shift close. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val cashState: StateFlow<CashState> = cashDao.closes(1).flatMapLatest { last ->
        val close = last.firstOrNull()
        val since = close?.at ?: 0L
        combine(cashDao.since(since), salesDao.cashReceivedSince(since), salesDao.cashRefundedSince(since)) { moves, sales, refunds ->
            CashState.of(close, moves, sales, refunds)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CashState(0, 0, 0, 0, 0, 0))

    /** True = nobody has opened the shift after the last close; null until the database has answered. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val shiftClosed: StateFlow<Boolean?> = cashDao.closes(1).flatMapLatest { last ->
        cashDao.since(last.firstOrNull()?.at ?: 0L).map { moves -> moves.none { it.cashKind == CashKind.FLOAT } }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val shiftCloses = cashDao.closes().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _cart = MutableStateFlow(Cart())
    val cart: StateFlow<Cart> = _cart.asStateFlow()

    private val _editingOrder = MutableStateFlow<SaleEntity?>(null)
    /** The open order currently loaded into the cart, or null for a new sale. */
    val editingOrder: StateFlow<SaleEntity?> = _editingOrder.asStateFlow()

    /** History of a period (epoch millis, end exclusive); open orders are always included. */
    fun history(from: Long, to: Long): Flow<List<SaleWithItems>> = salesDao.history(from, to)

    /** Receipts matching [text] (number, amount, item, note, table, cashier, customer) in a period. */
    fun searchHistory(text: String, from: Long, to: Long): Flow<List<SaleWithItems>> {
        val t = text.trim()
        val amount = if (t.any(Char::isDigit) && t.all { it.isDigit() || it == ',' || it == '.' || it == ' ' }) Money.parse(t) else null
        return salesDao.search(t, amount, from, to)
    }

    /** The receipt a refund belongs to, and the refunds made from this receipt. */
    suspend fun relatedReceipts(sw: SaleWithItems): Pair<SaleWithItems?, List<SaleWithItems>> =
        (sw.sale.refundOf?.let { salesDao.get(it) }) to salesDao.refundsOf(sw.sale.id)

    suspend fun customerName(id: Long?): String? = id?.let { customerDao.get(it)?.name }

    /** Puts the items of an old receipt into the cart again (the same order once more). */
    fun repeatSale(sw: SaleWithItems) {
        setCartAside()
        clearCart()
        _cart.value = sw.toCart().let { c -> c.copy(items = c.items.filter { it.quantity > 0 }) }
        sw.sale.customerId?.let { id -> viewModelScope.launch { _customer.value = customerDao.get(id) } }
        _messages.tryEmit(tr("Položky účtenky %s jsou v košíku", sw.sale.number))
    }

    private val _quickAmount = MutableStateFlow(false)
    /** "Rychlý prodej" tapped on the home screen: the sell screen opens the amount dialog once. */
    val quickAmount: StateFlow<Boolean> = _quickAmount.asStateFlow()
    fun setQuickAmount(on: Boolean) { _quickAmount.value = on }

    /** A newer version waiting in Google Play (only the Play build sets it). */
    val storeUpdate = MutableStateFlow<StoreUpdate?>(null)

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

    private val _busy = MutableStateFlow<String?>(null)
    /** Text of a running long operation (e.g. sending to EET), shown in the UI. */
    val busy: StateFlow<String?> = _busy.asStateFlow()

    // ---- Bank payments ----
    val unmatchedPayments = bankDao.unmatched().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val waitingTransfers = bankDao.waitingSalesFlow().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val bankPayments = bankDao.recent().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The last payments paired with a bill, each with the name of that bill (receipt number or Q-0001). */
    val matchedPayments = bankDao.matched().map { list ->
        list.map { p -> p to p.saleId?.let { salesDao.get(it)?.sale }?.let { s -> listOfNotNull(s.parkedLabel, s.number.takeIf { s.isPaid }).joinToString(" · ") }.orEmpty() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    /** Result of the last bank check, shown in settings and on the bank dialog. */
    private val _bankState = MutableStateFlow<String?>(null)
    val bankState: StateFlow<String?> = _bankState.asStateFlow()

    // ---- App updates from the back office (Pokročilé nastavení → Aktualizace z back office) ----
    private val _update = MutableStateFlow<cz.flos.core.backoffice.BoUpdateInfo?>(null)
    /** A newer app build waiting in the back office, or null. */
    val appUpdate: StateFlow<cz.flos.core.backoffice.BoUpdateInfo?> = _update.asStateFlow()
    private var updateAnnounced = 0

    /** Asks the back office for a newer build; [silent] = no message when there is none. */
    private suspend fun checkAppUpdate(silent: Boolean) {
        val s = settings.value
        val platform = flos.platform.updatePlatform
        if (!s.paired || !s.on(cz.flos.pos.data.AdvFeature.APP_UPDATES) || platform == null) { _update.value = null; return }
        runCatching { flos.backOffice.checkUpdate(platform, flos.platform.appVersionCode, flos.platform.appVersionName) }
            .onSuccess { u ->
                _update.value = u.takeIf { it.available && it.url.isNotBlank() }
                val found = _update.value
                if (found != null && (found.versionCode != updateAnnounced || !silent)) {
                    updateAnnounced = found.versionCode
                    _messages.tryEmit(tr("Je k dispozici nová verze aplikace %s. Najdete ji v Nastavení → Back office.", found.versionName))
                } else if (found == null && !silent) _messages.tryEmit(tr("Aplikace je aktuální."))
            }
            .onFailure { if (!silent) _messages.tryEmit(tr("Kontrola aktualizace selhala: %s", it.message ?: it.javaClass.simpleName)) }
    }

    fun checkAppUpdateNow() = viewModelScope.launch { checkAppUpdate(silent = false) }

    /** Opens the download of the new build; Android then offers to install it over this app (data stay). */
    fun installAppUpdate() {
        val u = _update.value ?: return
        if (!flos.platform.openUrl(u.url)) _messages.tryEmit(tr("Odkaz se nepodařilo otevřít: %s", u.url))
    }

    // ---- Drivers and when they are back (Řidiči) ----
    private val _driverBoard = MutableStateFlow(cz.flos.core.DriverBoard())
    /** The drivers as the back office keeps them: status, deliveries, when they are back. */
    val driverBoard: StateFlow<cz.flos.core.DriverBoard> = _driverBoard.asStateFlow()
    private val _driverAlert = MutableStateFlow<cz.flos.core.DriverView?>(null)
    /** "Marek bude zpět za 4 min": shown on every screen until tapped away. */
    val driverAlert: StateFlow<cz.flos.core.DriverView?> = _driverAlert.asStateFlow()
    /** Trips whose alert was already shown on this till. */
    private val driverAlertsShown = mutableSetOf<Long>()

    init {
        viewModelScope.launch { if (catalog.productCount() == 0) seedDemoData() }

        // Asks the bank only while a payment is expected (BankPollPolicy): banks block tokens that are asked all the time.
        viewModelScope.launch {
            while (true) {
                val src = settings.value.bankSource
                if (src != BankSource.OFF) {
                    val now = System.currentTimeMillis()
                    if (now - lastBankCheck >= bankInterval(src, now)) checkBank(silent = true)
                }
                delay(5_000)
            }
        }
        // Syncs with the back office every five minutes (settings every minute) while the till is open.
        viewModelScope.launch {
            var minute = 0
            while (true) {
                if (settings.value.paired && minute % 5 == 0) syncBackOffice(silent = true)
                else if (settings.value.paired && settings.value.on(cz.flos.pos.data.AdvFeature.BO_SETTINGS)) runCatching { flos.backOffice.syncSettings() }
                if (settings.value.paired && settings.value.on(cz.flos.pos.data.AdvFeature.BO_LIVE)) runCatching { flos.backOffice.uploadSnapshot(tillSnapshot()) }
                if (minute % 30 == 1) checkAppUpdate(silent = true)
                minute++
                delay(60_000)
            }
        }
        // Orders from the tables and from the website: every 10 seconds while switched on.
        viewModelScope.launch {
            var round = 0
            while (true) {
                val s = settings.value
                // From the second round on (the first one runs while the till is still being set up).
                // What is sold out: sent at once after a tap; here again if that failed, and taken from other tills.
                if (round > 0 && s.paired) pushSoldOut(pull = round % 6 == 1)
                if (round > 0 && s.paired && (s.on(cz.flos.pos.data.AdvFeature.QR_ORDERING) || s.on(cz.flos.pos.data.AdvFeature.WEB_ORDERING))) {
                    syncOrderControl(pull = round % 6 == 1)
                    sendOpenTables(force = round % 30 == 1)
                }
                round++
                if (s.paired && s.on(cz.flos.pos.data.AdvFeature.QR_ORDERING)) pollTableOrders()
                // Orders from the tables on the restaurant's own website come the same way as web orders.
                if (s.paired && (s.on(cz.flos.pos.data.AdvFeature.WEB_ORDERING) ||
                        (s.on(cz.flos.pos.data.AdvFeature.QR_ORDERING) && s.tableMenuUrl.isNotBlank()))) pollWebOrders()
                // Table reservations from the website (Pokročilé nastavení → Rezervace z webu).
                if (s.paired && s.on(cz.flos.pos.data.AdvFeature.WEB_RESERVATIONS)) pollWebReservations()
                // Drivers and when they are back (switched on in the back office → Řidiči): every 10 s while on,
                // otherwise once a minute to notice it was switched on.
                if (s.paired && (_driverBoard.value.enabled || round % 6 == 1)) pollDrivers()
                delay(10_000)
            }
        }
    }

    // ---- Payers from abroad (SEPA QR code in euro) ----
    private val _foreignTransfer = MutableStateFlow(false)
    /** Set by the payment dialog: the next QR payment gets a SEPA QR code in euro. */
    val foreignTransfer: StateFlow<Boolean> = _foreignTransfer.asStateFlow()
    fun setForeignTransfer(on: Boolean) { _foreignTransfer.value = on }

    /** Set by "Zaplaceno + tisk" on the QR screen: the next QR payment is confirmed by hand at once (no wait for the bank). */
    @Volatile private var paidByHand = false
    fun setPaidByHand(on: Boolean) { paidByHand = on }

    private var cnbRate: Pair<LocalDate, Double>? = null

    /** CZK per EUR: the owner's own rate when set, otherwise the ČNB rate, fetched once a day. */
    suspend fun eurRate(): Double? {
        settings.value.eurRateOverride?.let { return it }
        cnbRate?.takeIf { it.first == LocalDate.now() }?.let { return it.second }
        val fresh = runCatching { withContext(Dispatchers.IO) { cz.flos.core.CnbRates.fetch() }.of("EUR") }.getOrNull()
        if (fresh != null) cnbRate = LocalDate.now() to fresh
        return fresh ?: cnbRate?.second
    }

    /** SEPA QR code for [amount] in crowns, or null when there is no account or no exchange rate. */
    suspend fun prepareForeignQr(amount: Long = _cart.value.total): Pair<cz.flos.core.EpcQr, Double>? {
        val s = settings.value
        val iban = s.eurIban ?: return null
        val rate = eurRate() ?: return null
        val vs = qrSymbolFor(_cart.value, _editingOrder.value)
        return epcFor(s, iban, amount, rate, vs, vs) to rate
    }

    private fun epcFor(s: AppSettings, iban: String, amount: Long, rate: Double, vs: String, number: String) = cz.flos.core.EpcQr(
        name = s.businessName, iban = iban, amount = cz.flos.core.EpcQr.eurFor(amount, rate),
        // Czech banks read "/VS/…" in a foreign payment's message into the variable symbol.
        text = "/VS/$vs Uctenka $number", bic = cz.flos.core.EpcQr.bicForIban(iban),
    )

    fun checkBankNow() = viewModelScope.launch { checkBank(silent = false) }

    /** When the bank was asked last, and whether it was still preparing a file with payments then. */
    @Volatile private var lastBankCheck = 0L
    @Volatile private var bankFilePending = false

    /** A parking screen was opened with bills waiting for money: the bank is asked now, unless it was asked a moment ago. */
    fun checkBankForParking() {
        if (settings.value.bankSource == BankSource.OFF || parkedBills.value.isEmpty()) return
        if (System.currentTimeMillis() - lastBankCheck < 60_000L) return
        viewModelScope.launch { checkBank(silent = true) }
    }

    /** Hides the payments without a bill read more than [days] days ago (they stay in the database). */
    fun hideOldPayments(days: Int) = viewModelScope.launch {
        val n = flos.bank.ignoreOlderThan(days)
        _messages.tryEmit(tr("Skryto plateb: %d", n))
    }

    /** A statement file (GPC/ABO or CAMT.053) downloaded from any bank's internet banking. */
    fun importStatement(bytes: ByteArray) = viewModelScope.launch {
        _busy.value = tr("Načítám výpis…")
        try {
            runCatching { flos.bank.importStatement(bytes) }
                .onSuccess { r ->
                    _bankState.value = tr("Výpis načten: %d nových příchozích plateb", r.newPayments)
                    _messages.tryEmit(_bankState.value!!)
                    report(r, silent = true)
                }
                .onFailure { _messages.tryEmit(tr("Výpis nelze načíst: %s", it.message ?: it.javaClass.simpleName)) }
        } finally { _busy.value = null }
    }

    private suspend fun checkBank(silent: Boolean) {
        lastBankCheck = System.currentTimeMillis()
        val time = java.time.LocalTime.now().withNano(0).withSecond(0)
        runCatching { flos.bank.check() }
            .onSuccess { r ->
                bankFilePending = r.pending
                _bankState.value = listOfNotNull(
                    tr("Naposledy zkontrolováno %s: %d nových plateb", time.toString(), r.newPayments),
                    if (r.pending) tr("Banka ještě připravuje soubor s platbami, zkusím to znovu za minutu.") else null,
                    if (r.unreadable > 0) tr("Nepodařilo se přečíst souborů z banky: %d", r.unreadable) else null,
                ).joinToString("\n")
                report(r, silent)
            }
            .onFailure {
                _bankState.value = tr("Kontrola banky selhala (%s): %s", time.toString(), it.message ?: it.javaClass.simpleName)
                if (!silent) _messages.tryEmit(_bankState.value!!)
            }
    }

    /** A bank payment that just arrived: the big green banner "Platba přijata" shows it for a few seconds. */
    data class PaymentArrived(val amount: Long, val number: String, val at: Long = System.currentTimeMillis())
    private val _paymentArrived = MutableStateFlow<PaymentArrived?>(null)
    val paymentArrived: StateFlow<PaymentArrived?> = _paymentArrived.asStateFlow()
    fun dismissPaymentArrived() { _paymentArrived.value = null }

    /** Banner and "ding-ding" for confirmed payments (Nastavení → Platby z banky → Zvuk při platbě). */
    private fun announcePayments(paid: List<Pair<Long, String>>) {
        if (paid.isEmpty()) return
        _paymentArrived.value = PaymentArrived(paid.sumOf { it.first }, paid.joinToString(", ") { it.second })
        val s = settings.value
        if (s.paymentChime) platform.playChime(s.paymentChimeVolume)
    }

    private suspend fun report(r: BankCheck, silent: Boolean) {
        r.tips.forEach { (sale, tip) -> recordTipInEet(sale, tip) }
        // Web orders paid with the QR code on the ticket: closed now with a receipt and EET (Rozvoz – čeká na platbu).
        val paidOrders = r.paidOrders.filter { (sw, _) -> sw.sale.id !in closing && salesDao.statusOf(sw.sale.id) == SaleStatus.OPEN.name }
        paidOrders.forEach { (sw, amount) ->
            leaveCart(sw)
            pay(sw.sale, sw.toCart(), PaymentMethod.QR_TRANSFER, null, bankConfirmed = amount, print = settings.value.deliveryPaidPrint, askPrint = true)
            _messages.tryEmit(if (sw.sale.isParked) tr("Účet %s zaplacen QR platbou, účtenka vystavena", sw.sale.parkedLabel.orEmpty())
                else tr("Objednávka č. %d zaplacena QR platbou, účtenka vystavena", sw.sale.orderNumber ?: 0))
        }
        announcePayments(r.confirmed.map { (it.total + it.tip) to it.number } + paidOrders.map { it.second to orderName(it.first.sale) })
        r.confirmed.forEach { sale ->
            _messages.tryEmit(if (sale.tip > 0) tr("Platba za účtenku %s přišla, spropitné %s", sale.number, Money.format(sale.tip))
                else tr("Platba za účtenku %s přišla", sale.number))
        }
        r.underpaid.forEach { _messages.tryEmit(tr("Účtenka %s: přišlo jen %s, chybí %s", it.number, Money.format(it.bankPaid), Money.format(it.transferMissing))) }
        if (r.unmatched > 0) _messages.tryEmit(tr("%d plateb nelze přiřadit, zkontrolujte je v Historii → Platby z banky", r.unmatched))
        else if (!silent && r.newPayments == 0) _messages.tryEmit(tr("Žádné nové platby"))
    }

    /**
     * The bank closed a bill that is open in the cart: the cart lets go of it, so it cannot be paid or saved again.
     * Dishes added in the cart and not saved yet were not paid; they stay in the cart as a new sale.
     */
    private fun leaveCart(paid: SaleWithItems) {
        if (_editingOrder.value?.id != paid.sale.id) return
        val rest = _cart.value.without(paid.toCart())
        val table = _editingOrder.value?.tableName
        clearCart()
        if (rest.isEmpty()) return
        _cart.value = rest
        _pendingTable.value = table
        _messages.tryEmit(tr("Účet mezitím zaplatila banka. V košíku zůstalo jen to, co ještě zaplaceno není."))
    }

    /** Open orders and bills being closed right now, and receipts being changed: a second tap must not do it twice. */
    private val closing = mutableSetOf<Long>()

    /** Whether the order can still be changed or paid: not paid, cancelled or erased meanwhile. Says so when it cannot. */
    private suspend fun stillOpen(id: Long): Boolean =
        (id !in closing && salesDao.statusOf(id) == SaleStatus.OPEN.name)
            .also { if (!it) sayClosed() }

    private fun sayClosed() { _messages.tryEmit(tr("Tento účet už je zaplacený nebo zrušený, nic se nezměnilo.")) }

    /**
     * When the business keeps the tips they are its takings and go to EET (outside the VAT base).
     * Tips that belong to the staff are not recorded in EET.
     */
    private suspend fun recordTipInEet(sale: SaleEntity, tip: Long) {
        if (tip <= 0 || settings.value.tipsOwner != TipsOwner.BUSINESS || sale.paymentMethod?.eet != true) return
        val now = LocalDateTime.now()
        val number = flos.settings.nextReceiptNumber(now.year)
        eet.createRecord(sale.id, number, nowMillis(now), tip, storno = false)?.let { sendToEet(it) }
    }

    fun assignPayment(p: BankPaymentEntity, sale: SaleEntity) = viewModelScope.launch {
        val (updated, tip) = flos.bank.assign(p, sale)
        recordTipInEet(updated, tip)
        _messages.tryEmit(if (updated.transferStatus == TransferStatus.CONFIRMED) tr("Platba přiřazena k účtence %s", updated.number)
            else tr("Účtenka %s: přišlo jen %s, chybí %s", updated.number, Money.format(updated.bankPaid), Money.format(updated.transferMissing)))
    }

    fun ignorePayment(p: BankPaymentEntity) = viewModelScope.launch { flos.bank.ignore(p) }

    /** The money is seen in internet banking: confirm by hand; [amount] above the total is the tip. */
    fun confirmTransfer(sale: SaleEntity, amount: Long) = viewModelScope.launch {
        val (updated, tip) = flos.bank.confirmManually(sale, amount)
        recordTipInEet(updated, tip)
        _messages.tryEmit(tr("Platba za účtenku %s potvrzena", updated.number))
    }

    /** Sets the tip of a paid sale (e.g. a card or cash tip given after the receipt was printed). */
    fun setTip(sale: SaleEntity, tip: Long) = viewModelScope.launch {
        if (tip < 0 || !sale.isPaid || sale.cancelled) return@launch
        salesDao.update(sale.copy(tip = tip, uploaded = false))
        recordTipInEet(sale, tip - sale.tip)
        _messages.tryEmit(tr("Spropitné uloženo: %s", Money.format(tip)))
    }

    fun testBank(s: AppSettings) = viewModelScope.launch {
        _busy.value = tr("Ověřuji spojení s bankou…")
        val text = try { runCatching { flos.bank.test(s) }.getOrElse { tr("Chyba: %s", it.message ?: it.javaClass.simpleName) } } finally { _busy.value = null }
        _bankState.value = text
        _messages.tryEmit(text)
    }

    // ---- ČSOB Business Connector certificate (kept only on this till) ----

    /** What the settings screen shows about the ČSOB certificate. */
    data class CsobCertInfo(val name: String?, val validUntil: java.util.Date?, val pending: Boolean)

    private fun readCsobInfo(): CsobCertInfo {
        val cert = flos.settings.csobCert()?.let { pem ->
            runCatching { cz.flos.core.bank.CsobCertificate.certificates(pem.toByteArray(Charsets.ISO_8859_1)).firstOrNull() }.getOrNull()
        }
        val name = cert?.subjectX500Principal?.name?.split(',')?.firstOrNull { it.trim().startsWith("CN=") }?.substringAfter("CN=")
        return CsobCertInfo(name ?: cert?.let { "?" }, cert?.notAfter, flos.settings.csobPendingKey() != null)
    }

    private val _csob = MutableStateFlow(readCsobInfo())
    val csobCert: StateFlow<CsobCertInfo> = _csob.asStateFlow()

    /** Creates a new key on this till and a certificate request for CEB; [onReady] gets the .csr file text. */
    fun csobNewRequest(onReady: (String) -> Unit) = viewModelScope.launch {
        _busy.value = tr("Vytvářím žádost o certifikát…")
        try {
            val name = "Flos " + java.text.Normalizer.normalize(settings.value.boDeviceName.ifBlank { settings.value.businessName }, java.text.Normalizer.Form.NFD)
                .replace(Regex("[^A-Za-z0-9 ._-]"), "").trim().take(40)
            val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { cz.flos.core.bank.CsobCertificate.newRequest(name) }
            flos.settings.saveCsobPendingKey(r.privateKeyPkcs8)
            _csob.value = readCsobInfo()
            onReady(r.csrPem)
        } catch (e: Exception) {
            _messages.tryEmit(tr("Žádost se nepodařilo vytvořit: %s", e.message ?: e.javaClass.simpleName))
        } finally { _busy.value = null }
    }

    /** The certificate downloaded from CEB (.crt/.cer), or a .p12/.pfx with its key when [password] is given. */
    fun csobImportCertificate(bytes: ByteArray, password: String? = null) = viewModelScope.launch {
        val store = flos.settings
        runCatching {
            if (password != null) {
                val (key, pem) = cz.flos.core.bank.CsobCertificate.fromPkcs12(bytes, password)
                store.saveCsobCertificate(key, pem)
            } else {
                // The certificate belongs to the waiting request, or (downloaded again) to the key in use.
                val keys = listOfNotNull(store.csobPendingKey(), store.csobKey())
                if (keys.isEmpty()) throw IllegalArgumentException(tr("Nejdřív vytvořte žádost o certifikát"))
                var lastError: Exception? = null
                val found = keys.firstNotNullOfOrNull { k ->
                    try {
                        k to cz.flos.core.bank.CsobCertificate.matching(cz.flos.core.bank.CsobCertificate.privateKey(k), bytes)
                    } catch (e: Exception) { lastError = e; null }
                } ?: throw lastError ?: IllegalArgumentException()
                store.saveCsobCertificate(found.first, cz.flos.core.bank.CsobCertificate.certPem(found.second))
            }
        }.onSuccess {
            _csob.value = readCsobInfo()
            _messages.tryEmit(tr("Certifikát ČSOB nahrán"))
        }.onFailure { _messages.tryEmit(it.message ?: tr("Certifikát se nepodařilo nahrát")) }
    }

    fun csobRemoveCertificate() {
        flos.settings.clearCsobCertificate()
        _csob.value = readCsobInfo()
    }

    /** Tips and revenue of the current month, for the tax-free tips limit (7 % of monthly catering revenue). */
    suspend fun monthTips(month: java.time.YearMonth = java.time.YearMonth.now()): Pair<Long, Long> {
        val zone = ZoneId.systemDefault()
        val from = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val to = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return bankDao.tipsBetween(from, to) to bankDao.revenueBetween(from, to)
    }

    // ---- Cart ----
    private val _halfPortion = MutableStateFlow(false)
    /** "½ porce" switched on: the next product tapped is added as a half portion (0,5). */
    val halfPortion: StateFlow<Boolean> = _halfPortion.asStateFlow()
    fun toggleHalfPortion() { _halfPortion.value = !_halfPortion.value; if (_halfPortion.value) _pendingQty.value = null }

    /** Quantity for the product being added: 0,5 once after "½ porce", otherwise 1. */
    private fun nextQty(): Double {
        _pendingQty.value?.let { q -> _pendingQty.value = null; _halfPortion.value = false; return q }
        return if (_halfPortion.value) { _halfPortion.value = false; 0.5 } else 1.0
    }

    private val _pendingQty = MutableStateFlow<Double?>(null)
    /** Quantity typed before tapping a product ("5 ×"); used once, then back to 1. */
    val pendingQty: StateFlow<Double?> = _pendingQty.asStateFlow()
    fun setPendingQty(q: Double?) { _pendingQty.value = q?.let(Qty::norm)?.takeIf { it >= Qty.MIN }; if (_pendingQty.value != null) _halfPortion.value = false }

    // ---- Add-ons, kitchen notes, open prices and manual items ----
    /** The product's own variants and extras, then the add-ons from Settings for its category. */
    fun optionGroupsFor(p: ProductEntity): List<cz.flos.core.OptionGroup> {
        val category = p.categoryId?.let { id -> categories.value.firstOrNull { it.id == id }?.name }
        val own = cz.flos.core.ProductOptions.parse(p.options)
        if (!settings.value.on(cz.flos.pos.data.AdvFeature.ADDONS)) return own
        return own + cz.flos.core.Addons.forCategory(cz.flos.core.Addons.parse(settings.value.addons), category)
    }

    /** Writes a kitchen note on one cart line ("pálivé, bez cibule"); an empty note removes it. */
    fun setLineNote(index: Int, note: String) = _cart.update { cart ->
        val item = cart.items.getOrNull(index) ?: return@update cart
        cart.rename(index, cz.flos.core.LineNote.join(cz.flos.core.LineNote.split(item.name).first, note))
    }

    /** An open-price product with the price typed in at the till ([name] may carry extras and a note). */
    fun addOpenPrice(p: ProductEntity, name: String, price: Long) {
        if (!allow(cz.flos.core.Permission.MANUAL_PRICE) || price < 0) return
        val q = nextQty()
        _cart.update { it.add(p.id, name, price, p.vatRate, q) }
    }

    /** A product added in the split screen: on the bill, and to the kitchen printers when it is a saved order or table. */
    fun addForSplit(p: ProductEntity, name: String, price: Long) {
        if (isSoldOut(p)) { _messages.tryEmit(tr("%s je vyprodáno. Podržte dlaždici a vraťte ho do prodeje.", p.name)); return }
        val (unit, auto) = priced(p, extras = price - p.price)
        _cart.update { it.add(p.id, name, unit, p.vatRate, 1.0, auto) }
        val table = currentTable
        if (_editingOrder.value != null || table != null) askToPrint(tr("Bon do kuchyně: %s", name)) {
            printProfiles(orderCart = Cart().add(p.id, name, unit, p.vatRate, 1.0), title = table?.let { tr("Stůl %s", it) } ?: tr("Přidáno"),
                table = table, waiter = settings.value.cashier)
        }
    }

    /** "Zaplatit hned" in a dialog on the sell screen: the screen opens the payment for the cart. */
    val payRequests = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /**
     * A line sold by weight: [grams] of a product (or a name typed in) at [perKg] haléře per kilo.
     * The quantity is in kilos (0,350), the unit price is the price per kilo, so the receipt reads
     * "0,35 kg x 480,00" and the total is exact to the haléř.
     */
    fun addWeighed(p: ProductEntity?, name: String, grams: Int, perKg: Long, vat: VatRate): Boolean {
        if (grams <= 0 || perKg <= 0 || name.isBlank()) return false
        if (p == null && !allow(cz.flos.core.Permission.MANUAL_PRICE)) return false
        if (p != null && isSoldOut(p)) { _messages.tryEmit(tr("%s je vyprodáno. Podržte dlaždici a vraťte ho do prodeje.", p.name)); return false }
        val kg = cz.flos.core.Qty.norm(grams / 1000.0)
        val line = name.trim() + " (" + cz.flos.core.Money.format(perKg) + "/kg)"
        _cart.update { it.add(p?.id ?: MANUAL_ITEM_ID, line, perKg, vat, kg) }
        return true
    }

    /**
     * One half & half pizza as one cart line, priced by the same rule as web orders
     * ([cz.flos.core.WebOrders.unitPrice]): half of each pizza, an extra on one half at half price.
     * [extras] are (name, price in haléře, half: 0 whole / 1 first / 2 second).
     */
    fun addHalfHalf(a: ProductEntity, b: ProductEntity, extras: List<Triple<String, Long, Int>>, note: String = "") {
        if (isSoldOut(a) || isSoldOut(b)) { _messages.tryEmit(tr("%s je vyprodáno. Podržte dlaždici a vraťte ho do prodeje.", if (isSoldOut(a)) a.name else b.name)); return }
        var unit = (priced(a).first + priced(b).first) / 2
        for ((_, price, half) in extras) unit += if (half != 0) price / 2 else price
        val line = cz.flos.core.WebOrderLine(0, a.name, half = 0, halfName = b.name, qty = 1, note = note,
            extras = extras.map { (n, pr, h) -> cz.flos.core.WebExtra(n, pr / 100, h) })
        val name = cz.flos.core.WebOrders.lineName(line, a.name, b.name)
        val q = nextQty()
        _cart.update { it.add(a.id, name, unit, a.vatRate, q) }
    }

    /** Something that is not in the catalogue: name, price and VAT typed in at the till. */
    fun addManualItem(name: String, price: Long, vat: VatRate) {
        if (!allow(cz.flos.core.Permission.MANUAL_PRICE) || price < 0 || name.isBlank()) return
        val q = nextQty()
        _cart.update { it.add(MANUAL_ITEM_ID, name.trim(), price, vat, q) }
    }

    // ---- Backup and restore (Pokročilé nastavení) ----
    /** The whole till in one .zip: database, settings with counters, certificate and attachments. */
    /** The backup encrypted with [password] (it holds bank and EET secrets and customer data). */
    suspend fun createBackup(password: String): ByteArray = cz.flos.core.BackupCrypto.encrypt(createPlainBackup(), password)

    private suspend fun createPlainBackup(): ByteArray = withContext(Dispatchers.IO) {
        // Writes the recent changes from the write-ahead log into the main file first, so the copy is
        // one consistent file even if a sale is saved meanwhile (the -wal file is still copied too).
        runCatching { flos.database.useWriterConnection { c -> c.usePrepared("PRAGMA wal_checkpoint(FULL)") { it.step() } } }
        cz.flos.pos.backup.FlosBackup.create(platform.dataDir, flos.settings.exportAll())
    }

    // ---- Clearing test data (Pokročilé nastavení) ----
    /** How much was sold and recorded on this till, shown before clearing it. */
    suspend fun testDataCounts(): cz.flos.pos.data.TestDataCounts = withContext(Dispatchers.IO) { flos.database.testReset().counts() }

    /**
     * Deletes the receipts, orders, shifts and payments made while trying the till out, here and in the back office,
     * keeping products, customers and all settings. Refused while a receipt is recorded for real in EET.
     * Returns null when done, or why nothing was deleted.
     */
    suspend fun resetTestData(documents: Boolean, reservations: Boolean, points: Boolean, restartNumbers: Boolean): String? = withContext(Dispatchers.IO) {
        if (!can(cz.flos.core.Permission.SETTINGS)) return@withContext tr("Nemáte oprávnění: %s.", tr(cz.flos.core.Permission.SETTINGS.label))
        val dao = flos.database.testReset()
        val real = dao.realEetCount()
        if (real > 0) return@withContext tr("Nelze smazat: %d účtenek je skutečně evidováno v EET. Evidované tržby musí zůstat.", real)
        // A copy of the database as it was, next to it, just in case (not part of later backups).
        runCatching {
            flos.database.useWriterConnection { c -> c.usePrepared("PRAGMA wal_checkpoint(FULL)") { it.step() } }
            val file = cz.flos.pos.backup.FlosBackup.databaseFile(platform.dataDir)
            if (file.isFile) file.copyTo(java.io.File(file.path + ".before-test-reset"), overwrite = true)
        }
        val done = runCatching {
            flos.backOffice.resetTestData {
                dao.clear(documents, reservations, points)
                if (restartNumbers) flos.settings.restartNumbering()
            }
        }
        done.exceptionOrNull()?.let { return@withContext tr("Back office neodpověděl, nic nebylo smazáno: %s", it.message ?: "") }
        clearCart()
        null
    }

    /**
     * "Smazat testovací data" pressed in the back office: the server is already clear, so this till clears
     * its own receipts, orders and shifts once (not again for the same time). Never with real EET receipts,
     * and never for an announcement older than a week (a till paired later keeps its data).
     */
    private suspend fun remoteTestReset() = withContext(Dispatchers.IO) {
        val s = settings.value
        val stamp = s.boTestResetSeen.toLongOrNull() ?: return@withContext
        if (stamp <= (s.boTestResetDone.toLongOrNull() ?: 0L)) return@withContext
        updateSettings { it.copy(boTestResetDone = stamp.toString()) }
        if (System.currentTimeMillis() - stamp > 7 * 86_400_000L) return@withContext
        val dao = flos.database.testReset()
        if (dao.realEetCount() > 0) { _messages.tryEmit(tr("Testovací data na pokladně nesmazána: jsou tu účtenky skutečně evidované v EET.")); return@withContext }
        dao.clear(true, true, false)
        flos.settings.restartNumbering()
        withContext(Dispatchers.Main) { clearCart() }
        _messages.tryEmit(tr("Back office smazal testovací data; na této pokladně jsou smazána také."))
    }

    /** Checks a backup and leaves it to be restored at the next start; returns why not, or null when ready. */
    suspend fun stageRestore(bytes: ByteArray, password: String?): String? = withContext(Dispatchers.IO) {
        if (!can(cz.flos.core.Permission.SETTINGS)) return@withContext tr("Nemáte oprávnění: %s.", tr(cz.flos.core.Permission.SETTINGS.label))
        // Backups made before the password existed are plain .zip files and still restore.
        val zip = if (!cz.flos.core.BackupCrypto.isEncrypted(bytes)) bytes else when (val o = cz.flos.core.BackupCrypto.decrypt(bytes, password.orEmpty())) {
            is cz.flos.core.BackupCrypto.Opened.Ok -> o.zip
            cz.flos.core.BackupCrypto.Opened.WrongPassword -> return@withContext tr("Špatné heslo zálohy.")
            cz.flos.core.BackupCrypto.Opened.Damaged -> return@withContext tr("Soubor zálohy je poškozený.")
        }
        cz.flos.pos.backup.FlosBackup.check(zip, platform.dataDir)?.let { return@withContext tr(it) }
        cz.flos.pos.backup.FlosBackup.stage(zip, platform.dataDir)
        null
    }

    /** True when a backup file needs its password before it can be restored. */
    fun backupNeedsPassword(bytes: ByteArray): Boolean = cz.flos.core.BackupCrypto.isEncrypted(bytes)

    // ---- Service charge (Pokročilé nastavení) ----
    /** Adds the service charge line to the cart, or removes it when it is there. */
    fun toggleServiceCharge() {
        if (!settings.value.on(cz.flos.pos.data.AdvFeature.SERVICE_CHARGE)) return
        _cart.update { c ->
            val i = c.items.indexOfFirst { it.productId == SERVICE_CHARGE_ID }
            if (i >= 0) c.remove(i)
            else withServiceCharge(c.copy(items = c.items + CartItem(SERVICE_CHARGE_ID, "", 0, VatRate.fromPercent(settings.value.serviceChargeVat), 1.0)))
        }
    }

    /** The service charge line follows the rest of the cart: [percent] of everything else, one piece, no line discount. */
    private fun withServiceCharge(c: Cart): Cart {
        val i = c.items.indexOfFirst { it.productId == SERVICE_CHARGE_ID }
        if (i < 0) return c
        val s = settings.value
        val pct = s.serviceChargePercent.coerceIn(0, 100)
        val base = c.items.filter { it.productId != SERVICE_CHARGE_ID }.sumOf { it.total }
        val line = c.items[i]
        val want = line.copy(
            name = "Servisní poplatek $pct %", unitPrice = Math.round(base * pct / 100.0).coerceAtLeast(0),
            quantity = 1.0, discountPercent = 0,
        )
        return if (want == line) c else c.copy(items = c.items.toMutableList().also { it[i] = want })
    }

    init {
        // Keeps the service charge up to date whenever the cart changes.
        viewModelScope.launch { _cart.collect { c -> val n = withServiceCharge(c); if (n != c) _cart.value = n } }
    }

    // ---- Sold out ("Vyprodáno"): one tap on the till, at once on the website and the QR menu ----
    /** What is sold out now (dishes and extras); expired "today only" entries are left out. */
    val soldOut: StateFlow<cz.flos.core.SoldOut> = settings.map { parseSoldOut(it.soldOutJson) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, parseSoldOut(settings.value.soldOutJson))

    private fun parseSoldOut(json: String): cz.flos.core.SoldOut = cz.flos.core.Availability.parse(json)

    fun isSoldOut(p: ProductEntity): Boolean = soldOut.value.productOff(p.id, name = p.name)
    fun isExtraSoldOut(name: String): Boolean = soldOut.value.extraOff(name)

    /** Not sent to the back office yet (no connection at the moment of the tap); tried again every 10 seconds. */
    @Volatile private var soldOutDirty = false

    /** Switches a product off ([today] = back on sale by itself at midnight) or on again. */
    fun setSoldOut(p: ProductEntity, off: Boolean, today: Boolean = true) {
        saveSoldOut(cz.flos.core.Availability.setProduct(soldOut.value, p.id, p.name, off, today))
        _messages.tryEmit(if (off) tr("%s: vyprodáno", p.name) else tr("%s: zpět v prodeji", p.name))
    }

    /** Switches an extra (e.g. Burrata) off for all products, or on again. */
    fun setExtraSoldOut(name: String, off: Boolean, today: Boolean = true) {
        saveSoldOut(cz.flos.core.Availability.setExtra(soldOut.value, name, off, today))
        _messages.tryEmit(if (off) tr("%s: vyprodáno", name) else tr("%s: zpět v prodeji", name))
    }

    /** Everything back on sale. */
    fun clearSoldOut() = saveSoldOut(cz.flos.core.SoldOut(updatedAt = System.currentTimeMillis()))

    private fun saveSoldOut(next: cz.flos.core.SoldOut) {
        updateSettings { it.copy(soldOutJson = cz.flos.core.Availability.encode(next)) }
        soldOutDirty = true
        viewModelScope.launch { pushSoldOut() }
    }

    /** Sends the list to the back office (web and table orders then follow it), or takes a newer one made on another till. */
    private suspend fun pushSoldOut(pull: Boolean = false) {
        val s = settings.value
        if (!s.paired) return
        if (soldOutDirty) {
            val mine = soldOut.value
            runCatching { withContext(Dispatchers.IO) { boClient(s).setAvailability(mine) } }
                .onSuccess { if (soldOut.value == mine) soldOutDirty = false }
        } else if (pull) {
            val remote = runCatching { withContext(Dispatchers.IO) { boClient(s).availability() } }.getOrNull() ?: return
            if (!soldOutDirty && remote.updatedAt > soldOut.value.updatedAt)
                updateSettings { it.copy(soldOutJson = cz.flos.core.Availability.encode(remote)) }
        }
    }

    /** The extras offered on the till (product options and add-ons), for the "Vyprodáno" list. */
    fun allExtraNames(): List<String> = products.value.flatMap { optionGroupsFor(it) }
        .filter { it.multiple }.flatMap { g -> g.choices.map { it.name.trim() } }
        .filter { it.isNotEmpty() }.distinctBy { cz.flos.core.Availability.key(it) }.sortedBy { cz.flos.core.Availability.key(it) }

    fun addToCart(p: ProductEntity) {
        if (isSoldOut(p)) { _messages.tryEmit(tr("%s je vyprodáno. Podržte dlaždici a vraťte ho do prodeje.", p.name)); return }
        // An open-price product needs its price typed in (tap the tile); never sell it for 0 by accident.
        if (p.openPrice) { _messages.tryEmit(tr("%s: cena se zadává při prodeji, klepněte na produkt.", p.name)); return }
        val q = nextQty()
        val (unit, auto) = priced(p)
        _cart.update { it.add(p.id, p.name, unit, p.vatRate, q, auto) }
    }

    /** Adds a product with the variants and extras chosen for it ("Pizza (Velká, Sýr)"). */
    fun addToCart(p: ProductEntity, name: String, price: Long) {
        if (isSoldOut(p)) { _messages.tryEmit(tr("%s je vyprodáno. Podržte dlaždici a vraťte ho do prodeje.", p.name)); return }
        val q = nextQty()
        val (unit, auto) = priced(p, extras = price - p.price)
        _cart.update { it.add(p.id, name, unit, p.vatRate, q, auto) }
    }

    // ---- Service types, price lists and automatic discounts ----
    private val _serviceType = MutableStateFlow<String?>(null)
    /** Service type of the cart ("Na místě", "S sebou", "Rozvoz"); null = none chosen. */
    val serviceType: StateFlow<String?> = _serviceType.asStateFlow()

    private val _priceList = MutableStateFlow<String?>(null)
    /** Price list chosen by hand for the cart; null = the service type's list or the normal prices. */
    val priceList: StateFlow<String?> = _priceList.asStateFlow()

    /** Price lists the products and service types use, for the choice on the sell screen. */
    fun priceListNames(): List<String> = cz.flos.core.Pricing.priceListNames(products.value.map { it.prices }, settings.value.serviceTypeList)

    private fun serviceNamed(name: String?): cz.flos.core.ServiceType? =
        name?.let { n -> settings.value.serviceTypeList.firstOrNull { cz.flos.core.Pricing.key(it.name) == cz.flos.core.Pricing.key(n) } }

    /** Unit price and automatic discount (percent) of [p] for a service type and price list; [extras] = variants and extras. */
    private fun priced(p: ProductEntity, extras: Long = 0, service: String? = _serviceType.value, list: String? = _priceList.value): Pair<Long, Int> {
        val svc = serviceNamed(service)
        val listed = cz.flos.core.Pricing.unitPrice(p.price, p.prices, list ?: svc?.priceList, null) + extras
        val unit = if (svc == null || svc.percent == 0.0) listed else Math.round(listed * (1 + svc.percent / 100.0)).coerceAtLeast(0)
        val category = p.categoryId?.let { id -> categories.value.firstOrNull { it.id == id }?.name }
        val rule = cz.flos.core.Pricing.discount(settings.value.discountRuleList, p.name, category, svc?.name, LocalDateTime.now())
        return unit to (rule?.percent ?: 0)
    }

    /** Switches the service type and price list; the lines already in the cart get the new prices. */
    fun setPricing(service: String?, list: String?) {
        val oldService = _serviceType.value
        val oldList = _priceList.value
        _serviceType.value = service
        _priceList.value = list
        val byId = products.value.associateBy { it.id }
        _cart.update { cart ->
            cart.copy(items = cart.items.map { item ->
                val p = byId[item.productId] ?: return@map item
                val (oldBase, oldAuto) = priced(p, 0, oldService, oldList)
                val oldPct = serviceNamed(oldService)?.percent ?: 0.0
                // Extras chosen with the product, as they were before the service type's surcharge.
                val extras = Math.round(item.unitPrice / (1 + oldPct / 100.0)) - Math.round(oldBase / (1 + oldPct / 100.0))
                val (unit, auto) = priced(p, extras, service, list)
                item.copy(unitPrice = unit, discountPercent = if (item.discountPercent == oldAuto) auto else item.discountPercent)
            })
        }
    }

    // ---- Roles and permissions ----
    /** Role of whoever is at the till now (owner when staff roles are not set up). */
    fun currentRole(): cz.flos.core.StaffRole {
        val s = settings.value
        val staff = cz.flos.core.backoffice.BackOfficeClient.staffFromJson(s.boStaff).map { it.name to it.role }
        return cz.flos.core.Permissions.roleOf(s.cashier, staff, s.staffRoles)
    }

    fun can(p: cz.flos.core.Permission): Boolean = cz.flos.core.Permissions.parse(settings.value.permissions).allowed(currentRole(), p)

    /** True when allowed; otherwise tells the cashier why nothing happened. */
    private fun allow(p: cz.flos.core.Permission): Boolean {
        if (can(p)) return true
        _messages.tryEmit(tr("Nemáte oprávnění: %s. Přepněte obsluhu na vedoucího.", tr(p.label)))
        return false
    }

    /** Highest manual discount the current cashier may give (managers and owners: 100). */
    fun discountLimit(): Int {
        val s = settings.value
        if (s.maxCashierDiscount >= 100) return 100
        val staff = cz.flos.core.backoffice.BackOfficeClient.staffFromJson(s.boStaff).firstOrNull { it.name == s.cashier }
        return if (staff?.role == "OWNER" || staff?.role == "MANAGER") 100 else s.maxCashierDiscount.coerceIn(0, 100)
    }

    private fun limited(percent: Int): Int {
        val max = discountLimit()
        if (percent > max) _messages.tryEmit(tr("Nejvyšší sleva pro pokladníka je %d %%", max))
        return percent.coerceAtMost(max)
    }

    // ---- Customers and loyalty ----
    val customers = customerDao.all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _customer = MutableStateFlow<cz.flos.pos.data.CustomerEntity?>(null)
    /** Customer chosen for the cart; gets loyalty points and their discount. */
    val customer: StateFlow<cz.flos.pos.data.CustomerEntity?> = _customer.asStateFlow()

    fun selectCustomer(c: cz.flos.pos.data.CustomerEntity?) {
        _customer.value = c
        if (c != null && c.discountPercent > 0) _cart.update { it.setDiscount(c.discountPercent) }
        if (c != null && settings.value.on(cz.flos.pos.data.AdvFeature.BIRTHDAYS)) {
            val bd = cz.flos.core.Birthdays.parse(c.birthday)
            if (bd != null && cz.flos.core.Birthdays.daysUntil(bd, LocalDate.now()) == 0) _messages.tryEmit(tr("%s má dnes narozeniny!", c.name))
        }
    }

    /** Saves a customer; [select] also picks them for the cart (a new customer made at the till). */
    fun saveCustomer(c: cz.flos.pos.data.CustomerEntity, select: Boolean = false) = viewModelScope.launch {
        if (!allow(cz.flos.core.Permission.CUSTOMERS)) return@launch
        val rowId = customerDao.upsert(if (c.createdAt == 0L) c.copy(createdAt = System.currentTimeMillis()) else c)
        val id = if (c.id != 0L) c.id else rowId
        if (select || (_customer.value?.id == id && id != 0L)) customerDao.get(id)?.let { selectCustomer(it) }
        _messages.tryEmit(tr("Zákazník %s uložen", c.name))
    }

    fun deleteCustomer(c: cz.flos.pos.data.CustomerEntity) = viewModelScope.launch {
        if (!allow(cz.flos.core.Permission.CUSTOMERS)) return@launch
        customerDao.delete(c.id)
        if (_customer.value?.id == c.id) _customer.value = null
    }

    suspend fun customerTotals(c: cz.flos.pos.data.CustomerEntity) = customerDao.totals(c.id)

    /** Finds a customer by the loyalty card code (scanned or typed). */
    suspend fun customerByCard(code: String) = customerDao.byCard(code.trim())

    /** Points for a paid amount (in haléře): one point per [AppSettings.loyaltyCrownsPerPoint] crowns. */
    private fun pointsFor(received: Long): Long {
        val per = settings.value.loyaltyCrownsPerPoint
        return if (per <= 0 || received <= 0) 0 else received / (per * 100L)
    }

    // ---- Back office ----
    private val _syncState = MutableStateFlow<String?>(null)
    val syncState: StateFlow<String?> = _syncState.asStateFlow()

    fun pairBackOffice(url: String, code: String) = viewModelScope.launch {
        _busy.value = tr("Páruji s back office…")
        try {
            runCatching { flos.backOffice.pair(url, code) }
                .onSuccess { name ->
                    _messages.tryEmit(tr("Pokladna spárována jako %s", name))
                    syncBackOffice(silent = false)
                }
                .onFailure { _messages.tryEmit(tr("Párování se nezdařilo: %s", it.message ?: it.javaClass.simpleName)) }
        } finally { _busy.value = null }
    }

    fun unpairBackOffice() {
        flos.backOffice.unpair()
        _syncState.value = null
        _messages.tryEmit(tr("Pokladna odpojena od back office"))
    }

    fun syncNow() = viewModelScope.launch { syncBackOffice(silent = false) }

    private suspend fun syncBackOffice(silent: Boolean) {
        val time = java.time.LocalTime.now().withNano(0).withSecond(0)
        runCatching {
            flos.backOffice.sync().also { if (settings.value.on(cz.flos.pos.data.AdvFeature.BO_SETTINGS)) flos.backOffice.syncSettings() }
        }
            .onSuccess { r ->
                remoteTestReset()
                _syncState.value = tr("Synchronizováno %s: %d změn katalogu, odesláno %d účtenek", time.toString(), r.productsChanged, r.salesSent)
                if (!silent) _messages.tryEmit(_syncState.value!!)
            }
            .onFailure {
                _syncState.value = tr("Synchronizace selhala (%s): %s", time.toString(), it.message ?: it.javaClass.simpleName)
                if (!silent) _messages.tryEmit(_syncState.value!!)
            }
    }

    /** Switches the cashier to the staff member with this PIN (checked offline). Returns false for a wrong PIN. */
    suspend fun loginWithPin(pin: String): Boolean {
        val staff = flos.backOffice.staffForPin(pin) ?: return false
        updateSettings { it.copy(cashier = staff.name) }
        _messages.tryEmit(tr("Přihlášen(a): %s", staff.name))
        return true
    }

    /** Clocks in or out in the back office attendance. */
    fun clockInOut(pin: String) = viewModelScope.launch {
        runCatching { flos.backOffice.clock(pin) }
            .onSuccess { (name, action) -> _messages.tryEmit(if (action == "IN") tr("%s: příchod zapsán", name) else tr("%s: odchod zapsán", name)) }
            .onFailure { _messages.tryEmit(tr("Docházku nelze zapsat: %s", it.message ?: it.javaClass.simpleName)) }
    }

    // ---- Customer display ----
    data class LastPaid(val at: Long, val amount: Long, val change: Long?)
    private val _lastPaid = MutableStateFlow<LastPaid?>(null)
    /** The last payment, for the thank-you on the customer display. */
    val lastPaid: StateFlow<LastPaid?> = _lastPaid.asStateFlow()

    private val _displayQr = MutableStateFlow<Any?>(null)
    /** QR code shown to the customer while the payment dialog shows it ([QrPlatba] or [cz.flos.core.EpcQr]). */
    val displayQr: StateFlow<Any?> = _displayQr.asStateFlow()
    fun showOnDisplay(qr: Any?) {
        if (qr != null && _displayQr.value == null) qrShownSince = System.currentTimeMillis()
        if (qr == null) qrShownSince = null
        _displayQr.value = qr
    }

    /** When a QR code for payment appeared on the screen (null = none shown); the bank is asked faster meanwhile. */
    @Volatile private var qrShownSince: Long? = null

    /** Milliseconds between bank checks right now: fast only while a payment is expected. */
    private fun bankInterval(src: BankSource, now: Long): Long {
        val source = when (src) {
            BankSource.FIO -> cz.flos.core.bank.BankPollPolicy.Source.FIO
            BankSource.CSOB -> cz.flos.core.bank.BankPollPolicy.Source.CSOB
            else -> cz.flos.core.bank.BankPollPolicy.Source.MAIL
        }
        val waiting = waitingTransfers.value.maxOfOrNull { it.createdAt }
        // A delivery / pick-up web order whose ticket carries a QR payment may be paid before the driver is back.
        val webQr = if (settings.value.webOrderQr) openOrders.value.filter { cz.flos.core.WebOrders.variableSymbol(it.sale.note) != null }
            .maxOfOrNull { it.sale.openedAt ?: it.sale.createdAt } else null
        val parked = parkedBills.value.maxOfOrNull { it.sale.openedAt ?: it.sale.createdAt }
        val newest = listOfNotNull(waiting, webQr, parked).maxOrNull()
        return cz.flos.core.bank.BankPollPolicy.intervalMs(source, now, qrShownSince, newest, bankFilePending)
    }

    // ---- Kitchen ----
    /** Marks an open order as ready in the kitchen (or back to preparing). */
    fun kitchenReady(sw: SaleWithItems, ready: Boolean) = viewModelScope.launch {
        salesDao.update(sw.sale.copy(kitchenReadyAt = if (ready) System.currentTimeMillis() else null))
    }

    // ---- Tables ----
    private val _pendingTable = MutableStateFlow<String?>(null)
    /** Table chosen on the table map for a new order that has not been saved yet. */
    val pendingTable: StateFlow<String?> = _pendingTable.asStateFlow()

    /** Starts a new order for a free table: an empty cart that is saved or paid with that table. */
    fun startTable(name: String) {
        setCartAside()
        _cart.value = Cart()
        _editingOrder.value = null
        _pendingTable.value = name
    }

    /**
     * Moves every open bill of table [from] to table [to] (Pokročilé nastavení → Plán stolů).
     * When [to] already has a bill, both stay there as separate bills.
     */
    fun moveTable(from: String, to: String) = viewModelScope.launch {
        if (from == to) return@launch
        val bills = openOrders.value.filter { it.sale.tableName == from }
        if (bills.isEmpty()) return@launch
        bills.forEach { salesDao.update(it.sale.copy(tableName = to)) }
        _editingOrder.value?.let { e -> if (e.tableName == from) _editingOrder.value = e.copy(tableName = to) }
        if (_pendingTable.value == from) _pendingTable.value = to
        audit(tr("Účet přesunut ze stolu %s na stůl %s", from, to), "")
        _messages.tryEmit(tr("Účet přesunut na stůl %s.", to))
    }

    /**
     * "Na stůl…": the cart (a counter order, a takeaway, or an open order being edited) goes onto table
     * [table]. When the table already has an open bill, the items are added to it (one bill); otherwise
     * the order becomes that table's bill. Items that were not saved yet go to the kitchen printers.
     */
    fun moveCartToTable(table: String) {
        val cart = _cart.value
        if (cart.isEmpty() || table.isBlank()) return
        val source = _editingOrder.value
        val target = openOrders.value.firstOrNull { it.sale.tableName == table && it.sale.id != source?.id }
        if (target == null) {
            if (source != null) _editingOrder.value = source.copy(tableName = table) else _pendingTable.value = table
            saveOpenOrder(source?.note.orEmpty(), print = false)
            if (source == null) askToPrint(tr("Bon do kuchyně – stůl %s", table)) {
                printProfiles(orderCart = cart, title = tr("Stůl %s", table), table = table, waiter = settings.value.cashier)
            }
            viewModelScope.launch { audit(tr("Objednávka přesunuta na stůl %s", table), "") }
            return
        }
        clearCart()
        viewModelScope.launch {
            val merged = cart.items.fold(target.toCart()) { c, i -> c.copy(items = c.items + i) }
            val note = listOf(target.sale.note, source?.note).filterNot { it.isNullOrBlank() }.distinct().joinToString(" · ")
            salesDao.replace(target.sale.copy(total = merged.total, received = merged.total, note = note), itemsOf(merged))
            if (source != null) salesDao.update(source.copy(status = SaleStatus.VOID.name, createdAt = System.currentTimeMillis(),
                note = listOf(source.note, tr("Přesunuto na stůl %s", table)).filter { it.isNotBlank() }.joinToString(" · ")))
            else askToPrint(tr("Bon do kuchyně – stůl %s", table)) {
                printProfiles(orderCart = cart, title = tr("Stůl %s", table), table = table, waiter = settings.value.cashier)
            }
            audit(tr("Objednávka přidána k účtu stolu %s", table), "")
            _messages.tryEmit(tr("Přidáno k účtu stolu %s.", table))
        }
    }

    /** An open order from the list (counter, takeaway) moved onto a table, joined with its bill if it has one. */
    fun moveOrderToTable(sw: SaleWithItems, table: String) {
        setCartAside()
        _cart.value = sw.toCart()
        _editingOrder.value = sw.sale
        _pendingTable.value = null
        moveCartToTable(table)
    }

    /** Saves where table [name] sits on the plan; x and y run from 0 to 1. */
    fun placeTable(name: String, x: Float, y: Float) = updateSettings { s ->
        val others = s.tablePositions - name
        val all = others + (name to (x.coerceIn(0f, 1f) to y.coerceIn(0f, 1f)))
        s.copy(tablePlan = all.entries.joinToString("\n") { (n, p) -> "%.4f;%.4f;%s".format(java.util.Locale.ROOT, p.first, p.second, n) })
    }

    /** Puts every table back in rows on the plan. */
    fun resetTablePlan() = updateSettings { it.copy(tablePlan = "") }

    /** Table of the cart: the loaded order's table or the one just picked on the map. */
    val currentTable: String? get() = _editingOrder.value?.tableName ?: _pendingTable.value
    fun setQuantity(index: Int, qty: Double) = _cart.update { it.setQuantity(index, qty) }
    fun setLineDiscount(index: Int, percent: Int) { if (percent > 0 && !allow(cz.flos.core.Permission.DISCOUNT)) return; val p = limited(percent); _cart.update { it.setLineDiscount(index, p) } }
    fun setCartDiscount(percent: Int) { if (percent > 0 && !allow(cz.flos.core.Permission.DISCOUNT)) return; val p = limited(percent); _cart.update { it.setDiscount(p) } }
    // ---- "Rozpracované": orders started and left unfinished ----
    private val _asideCarts = MutableStateFlow(cz.flos.core.AsideCarts.parse(flos.settings.asideCarts))
    val asideCarts: StateFlow<List<cz.flos.core.AsideCart>> = _asideCarts.asStateFlow()

    private fun saveAside(change: (List<cz.flos.core.AsideCart>) -> List<cz.flos.core.AsideCart>) {
        _asideCarts.update(change)
        flos.settings.asideCarts = cz.flos.core.AsideCarts.encode(_asideCarts.value)
    }

    /**
     * The sale screen was left for the home screen, or another bill is about to open in the cart: an unfinished order is set
     * aside, so the next one starts empty. A saved bill with no changes is just closed; it is still in its list.
     */
    fun setCartAside() {
        val cart = _cart.value
        val order = _editingOrder.value
        val base = cartBase
        if (!cart.isEmpty() && (order == null || base == null || cz.flos.core.CartText.encode(cart) != cz.flos.core.CartText.encode(withServiceCharge(base)))) {
            val now = System.currentTimeMillis()
            val entry = cz.flos.core.AsideCart(
                id = maxOf(now, (_asideCarts.value.maxOfOrNull { it.id } ?: 0) + 1), at = now, items = cz.flos.core.CartText.encode(cart),
                table = currentTable, customerId = _customer.value?.id, service = _serviceType.value, priceList = _priceList.value,
                cashier = settings.value.cashier, orderId = order?.id, base = if (order != null) base?.let(cz.flos.core.CartText::encode) else null,
                label = order?.let { orderName(it) }.orEmpty(),
            )
            saveAside { it + entry }
            _messages.tryEmit(tr("Nedokončená objednávka je v Rozpracované."))
        } else if (cart.isEmpty() && order == null && _pendingTable.value == null) return
        clearCart()
    }

    /** "Pokračovat": the unfinished order comes back into the cart (what is there now is set aside first). */
    fun resumeAside(a: cz.flos.core.AsideCart) = viewModelScope.launch {
        if (_asideCarts.value.none { it.id == a.id }) return@launch
        val stored = a.orderId?.let { id -> salesDao.get(id)?.takeIf { id !in closing && it.sale.saleStatus == SaleStatus.OPEN } }
        val cart = if (a.orderId == null) a.cart() else a.resume(stored?.toCart())
        setCartAside()
        saveAside { l -> l.filterNot { it.id == a.id } }
        if (stored != null) { editOrder(stored) } else if (a.orderId != null) sayClosed()
        _cart.value = cart
        if (cart.isEmpty()) return@launch
        if (stored == null) _pendingTable.value = a.table
        _serviceType.value = a.service
        _priceList.value = a.priceList
        _customer.value = a.customerId?.let { customerDao.get(it) }
    }

    fun deleteAside(a: cz.flos.core.AsideCart) = saveAside { l -> l.filterNot { it.id == a.id } }

    /** What the saved bill in the cart held when it was opened there. */
    private var cartBase: Cart? = null

    fun clearCart() {
        cartBase = null
        _cart.update { it.clear() }
        _editingOrder.value = null
        _pendingTable.value = null
        _customer.value = null
        _serviceType.value = null
        _priceList.value = null
    }

    /** The QR payment for an amount, or null when no valid bank account is set. */
    fun qrFor(amount: Long, variableSymbol: String?, message: String): QrPlatba? {
        val iban = settings.value.iban ?: return null
        return QrPlatba(iban = iban, amount = amount, variableSymbol = variableSymbol, message = message)
    }

    /** Variable symbol derived from the receipt number: "2027-000123" → "2027000123". */
    private fun variableSymbolOf(number: String) = number.filter(Char::isDigit).takeLast(10)

    /**
     * QR code to show on screen before the customer pays: for the cart on the till, or for [listOrder] when an
     * order is paid from a list. Its variable symbol is the bill's own (see [qrSymbolFor]); the receipt keeps it.
     */
    fun preparePaymentQr(amount: Long = _cart.value.total, listOrder: SaleWithItems? = null): QrPlatba? {
        val s = settings.value
        if (s.iban == null) return null
        val vs = if (listOrder != null) qrSymbolFor(listOrder.toCart(), listOrder.sale) else qrSymbolFor(_cart.value, _editingOrder.value)
        return qrFor(amount, vs, "${s.businessName} platba $vs")
    }

    /**
     * The variable symbol for a QR payment before the receipt exists. Every bill gets its own: a web order its WEB
     * number, an open order or parked bill the one it already has, otherwise a new one ("2026800012") that is kept
     * on the open order, or with this cart while it does not change. Two guests never get the same symbol, so each
     * bank payment pairs with the right receipt. (It used to be the number the next receipt would get, which every
     * pre-bill printed before the next payment shared.)
     */
    private fun qrSymbolFor(cart: Cart, order: SaleEntity?): String {
        order?.variableSymbol?.let { return it }
        order?.id?.let { orderSymbols[it] }?.let { return it }
        order?.note?.let { cz.flos.core.WebOrders.variableSymbol(it) }?.let { return it }
        if (order == null) qrReservation?.takeIf { it.first == cart }?.let { return it.second }
        val vs = cz.flos.core.ParkedBills.paymentSymbol(LocalDate.now().year, flos.settings.nextPaymentSymbolNumber())
        if (order != null && order.isOpen && order.id != 0L) {
            // Kept on the open order (a table, a delivery), so a pre-bill printed now and the payment later match.
            orderSymbols[order.id] = vs
            if (_editingOrder.value?.id == order.id) _editingOrder.value = _editingOrder.value?.copy(variableSymbol = vs)
            viewModelScope.launch { salesDao.setOpenSymbol(order.id, vs) }
        } else qrReservation = cart to vs
        return vs
    }

    private fun nowMillis(now: LocalDateTime) = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun itemsOf(cart: Cart) = cart.items.map {
        SaleItemEntity(saleId = 0, productId = it.productId, name = it.name, unitPrice = it.unitPrice,
            vatPercent = it.vatRate.percent, quantity = it.quantity, discountPercent = it.discountPercent)
    }

    /** Pays the cart. When an open order is loaded into the cart, that order is paid and closed.
     *  [tip] = given on top of the bill; [print] = the person already chose (true / false), null = as in the settings. */
    fun checkout(payment: PaymentMethod, cashGiven: Long?, tip: Long = 0, print: Boolean? = null, onDone: () -> Unit) {
        val cart = _cart.value
        if (cart.isEmpty()) return
        val order = _editingOrder.value
        val table = currentTable
        val customer = _customer.value
        val foreign = _foreignTransfer.value && payment == PaymentMethod.QR_TRANSFER
        val service = _serviceType.value
        _foreignTransfer.value = false
        _cart.value = Cart()
        _editingOrder.value = null
        _pendingTable.value = null
        _customer.value = null
        _serviceType.value = null
        _priceList.value = null
        onDone()
        viewModelScope.launch { pay(order, cart, payment, cashGiven, foreign, table, customer, service = service, print = print, tipGiven = tip) }
    }

    /**
     * Pays the cart with several methods at once, e.g. meal vouchers and the rest in cash.
     * [parts] must add up to the cart total; [cashGiven] is the cash handed over for the cash part.
     */
    fun checkoutMixed(parts: List<cz.flos.core.PaymentPart>, cashGiven: Long?, print: Boolean? = null, onDone: () -> Unit) {
        val cart = _cart.value
        val used = parts.filter { it.amount > 0 }
        if (cart.isEmpty() || used.sumOf { it.amount } != cart.total) return
        if (used.size < 2) return checkout(used.firstOrNull()?.method ?: PaymentMethod.CASH, cashGiven, print = print, onDone = onDone)
        val order = _editingOrder.value
        val table = currentTable
        val customer = _customer.value
        val service = _serviceType.value
        _cart.value = Cart()
        _editingOrder.value = null
        _pendingTable.value = null
        _customer.value = null
        _serviceType.value = null
        _priceList.value = null
        onDone()
        viewModelScope.launch { pay(order, cart, cz.flos.core.PaymentPart.main(used), cashGiven, false, table, customer, used, service, print = print) }
    }

    /**
     * Split bill: pays only the chosen quantities of the cart lines ([selected]: line index →
     * quantity) as a receipt of its own. The rest stays in the cart, and on the open order or
     * table when one is loaded, for the next guest.
     */
    fun payPart(selected: Map<Int, Double>, payment: PaymentMethod, cashGiven: Long?, tip: Long = 0, print: Boolean? = null, onDone: () -> Unit) {
        val cart = _cart.value
        val partItems = cart.items.mapIndexedNotNull { i, item ->
            val q = Qty.norm((selected[i] ?: 0.0).coerceIn(0.0, item.quantity))
            if (q >= Qty.MIN) item.copy(quantity = q) else null
        }
        if (partItems.isEmpty()) return
        val restItems = cart.items.mapIndexedNotNull { i, item ->
            val q = Qty.norm(item.quantity - (selected[i] ?: 0.0).coerceIn(0.0, item.quantity))
            if (q >= Qty.MIN) item.copy(quantity = q) else null
        }
        if (restItems.isEmpty()) return checkout(payment, cashGiven, tip, print, onDone)
        val part = Cart(partItems, cart.discountPercent)
        val rest = Cart(restItems, cart.discountPercent)
        val order = _editingOrder.value
        val table = currentTable
        val foreign = _foreignTransfer.value && payment == PaymentMethod.QR_TRANSFER
        _foreignTransfer.value = false
        // The QR code shown for this part carried the whole bill's symbol; the rest gets a new one next time.
        val partVs = order?.variableSymbol ?: qrReservation?.takeIf { it.first == cart }?.second
        qrReservation = null
        if (order != null && !order.isParked) orderSymbols.remove(order.id)
        _cart.value = rest
        onDone()
        viewModelScope.launch {
            if (order != null) {
                if (!stillOpen(order.id)) { clearCart(); return@launch }
                val updated = order.copy(total = rest.total, received = rest.total, variableSymbol = order.variableSymbol.takeIf { order.isParked })
                salesDao.replace(updated, itemsOf(rest))
                _editingOrder.value = updated
                cartBase = rest
            }
            pay(null, part, payment, cashGiven, foreign, table, _customer.value, presetVs = partVs,
                kitchen = order == null, partOf = order, print = print, tipGiven = tip)
        }
    }

    /** Pays an open order straight from the order list. */
    fun payOrder(sw: SaleWithItems, payment: PaymentMethod, cashGiven: Long?, tip: Long = 0, print: Boolean? = null) {
        val foreign = _foreignTransfer.value && payment == PaymentMethod.QR_TRANSFER
        _foreignTransfer.value = false
        viewModelScope.launch { pay(sw.sale, sw.toCart(), payment, cashGiven, foreign, print = print, tipGiven = tip) }
    }

    /**
     * Creates the receipt: only now the sale gets its receipt number, the time of payment and,
     * when the payment type is covered by EET, its EET record. Nothing is sent to the tax
     * administration for an order that is never paid.
     */
    private suspend fun pay(
        order: SaleEntity?, cart: Cart, payment: PaymentMethod, cashGiven: Long?, foreign: Boolean = false, table: String? = order?.tableName,
        customer: cz.flos.pos.data.CustomerEntity? = null,
        parts: List<cz.flos.core.PaymentPart> = emptyList(),
        service: String? = order?.serviceType,
        /** The bank already confirmed this amount (a web order paid with the QR code on its ticket). */
        bankConfirmed: Long? = null,
        /** Variable symbol already shown or printed for this bill (split bill: the one of the whole cart). */
        presetVs: String? = null,
        print: Boolean? = null,
        /** [print] comes from a setting (the bank closed the order), not from a person: ask before printing. */
        askPrint: Boolean = false,
        /** False for a receipt that replaces another one: the kitchen already has the order. */
        kitchen: Boolean = true,
        /** The bill this receipt is a part of (split bill) or replaces: it stays on that bill's day in every report. */
        partOf: SaleEntity? = null,
        /** Tip typed in the payment dialog: kept outside the sale, and part of the amount in the QR code. */
        tipGiven: Long = 0,
    ) {
        if (order != null) {
            // Paid once only: a second tap, or the bank closing the same bill at this moment, stops here.
            // The id is taken before the stored status is read, so two calls can never both get through.
            if (!closing.add(order.id)) { paidByHand = false; sayClosed(); return }
            val open = try { salesDao.statusOf(order.id) == SaleStatus.OPEN.name } catch (e: Exception) { closing.remove(order.id); throw e }
            if (!open) { closing.remove(order.id); paidByHand = false; sayClosed(); return }
        }
        val s = settings.value
        val mixed = parts.size > 1
        val confirmedByHand = bankConfirmed != null || (paidByHand && !mixed && payment == PaymentMethod.QR_TRANSFER)
        paidByHand = false
        val rate = if (foreign) try { eurRate() } catch (e: Exception) { order?.let { closing.remove(it.id) }; throw e } else null
        val now = LocalDateTime.now()
        val millis = nowMillis(now)
        val number = flos.settings.nextReceiptNumber(now.year)
        // A web order keeps the variable symbol of the QR payment printed on its ticket (its WEB number).
        // An open order or parked bill keeps the variable symbol of the QR payment shown or printed for it;
        // a cart paid on the till keeps the one its QR code or pre-bill showed.
        val reserved = if (order == null) qrReservation?.takeIf { it.first == cart }?.second else null
        if (reserved != null) qrReservation = null
        val vs = presetVs ?: order?.variableSymbol ?: order?.id?.let { orderSymbols.remove(it) } ?: order?.note?.let { cz.flos.core.WebOrders.variableSymbol(it) } ?: reserved ?: variableSymbolOf(number)
        val epc = if (foreign && rate != null) s.eurIban?.let { epcFor(s, it, cart.total, rate, vs, number) } else null
        if (foreign && epc == null) _messages.tryEmit(tr("Kurz EUR není k dispozici, tisknu českou QR platbu"))
        // A mixed payment with a QR part: the QR code is for that part only, and the bank waits for that part.
        val qrPart = if (mixed) parts.filter { it.method == PaymentMethod.QR_TRANSFER }.sumOf { it.amount } else 0L
        val qr = if (mixed) { if (qrPart > 0) qrFor(qrPart, vs, "${s.businessName} uctenka $number") else null }
            else if (payment == PaymentMethod.QR_TRANSFER && epc == null && !confirmedByHand) qrFor(cart.total + tipGiven, vs, "${s.businessName} uctenka $number") else null
        val transfer = if (mixed) qrPart > 0 else payment == PaymentMethod.QR_TRANSFER || payment == PaymentMethod.BANK_TRANSFER
        val received = if (payment == PaymentMethod.CASH && !mixed) Money.roundToCrowns(cart.total) else cart.total
        val sale = (order ?: SaleEntity(number = number, createdAt = millis, total = cart.total, payment = payment.name)).copy(
            number = number, createdAt = millis, total = cart.total, payment = payment.name, cashGiven = cashGiven,
            cashier = s.cashier, discountPercent = cart.discountPercent,
            variableSymbol = if (transfer) vs else null,
            received = received, status = SaleStatus.PAID.name,
            bankStatus = if (confirmedByHand) TransferStatus.CONFIRMED.name else if (transfer) TransferStatus.WAITING.name else null,
            bankPaid = if (confirmedByHand) bankConfirmed ?: (cart.total + tipGiven) else 0, bankConfirmedAt = if (confirmedByHand) millis else null,
            tip = if (bankConfirmed != null) (bankConfirmed - cart.total).coerceAtLeast(0) else tipGiven.takeIf { it > 0 } ?: order?.tip ?: 0,
            payCurrency = epc?.let { "EUR" }, payAmount = epc?.amount, eurRate = epc?.let { rate },
            tableName = table, customerId = customer?.id ?: order?.customerId,
            paymentParts = if (mixed) cz.flos.core.PaymentPart.format(parts) else null,
            cashPart = if (mixed) parts.filter { it.method == PaymentMethod.CASH }.sumOf { it.amount } else 0,
            serviceType = service,
            // A paid web order keeps no customer's name, phone or address on the till; the receipt still prints them.
            note = cz.flos.core.WebOrders.withoutCustomer(order?.note.orEmpty()),
        ).let { new ->
            if (partOf == null) new
            else new.copy(openedAt = partOf.dayAt, parkedKind = if (partOf.isParked || partOf.isParkedPart) partOf.parkingKind.name else null)
        }
        // The sale and its EET record are stored before anything is sent or printed.
        val saleId = if (order == null) salesDao.insert(sale, itemsOf(cart)) else { try { salesDao.replace(sale, itemsOf(cart)) } finally { closing.remove(sale.id) }; sale.id }
        val record = if (payment.eet && received != 0L) eet.createRecord(saleId, number, millis, received, storno = false) else null
        // The customer may have paid the QR code on the screen already: that payment is matched now.
        if (transfer && !confirmedByHand && s.bankSource != BankSource.OFF) viewModelScope.launch { runCatching { flos.bank.rematch() }.onSuccess { report(it, silent = true) } }

        _lastPaid.value = LastPaid(System.currentTimeMillis(), received, cashGiven?.let { it - received - tipGiven }?.takeIf { it > 0 })
        val sent = record?.let { sendToEet(it) }
        val buyer = customer ?: sale.customerId?.let { customerDao.get(it) }
        val earned = if (buyer != null) pointsFor(received) else 0L
        if (buyer != null && earned > 0) customerDao.addPoints(buyer.id, earned)
        val note = listOfNotNull(
            service,
            table?.let { tr("Stůl %s", it) },
            buyer?.let { "Zákazník: ${it.name}" + if (earned > 0) ", body +$earned (celkem ${it.points + earned})" else "" },
            (order?.note ?: sale.note).takeIf { it.isNotBlank() },
        ).joinToString(" · ")
        val receipt = Receipt(number, now, s.cashier, cart, payment, cashGiven, qr, eet = sent?.let(::eetInfo), note = note,
            epc = epc, eurRate = epc?.let { rate }, parts = if (mixed) parts else emptyList(), tip = sale.tip)
        val drawer = s.openDrawer && (payment == PaymentMethod.CASH || sale.cashPart > 0)
        if ((bankConfirmed != null || tipGiven > 0) && sale.tip > 0) recordTipInEet(sale.copy(id = saleId), sale.tip)
        // More printers: a copy of the receipt, and a kitchen ticket for a counter sale paid at once.
        // "Netisknout" in the payment dialog prints nothing; "Tisknout" prints it without another question.
        val toKitchen = order == null && kitchen && printerProfiles.value.any { it.enabled && it.printsPaidSales }
        if (toKitchen && print == true && !askPrint) printProfiles(paidCart = cart, title = number.takeLast(6), note = "")
        else if (toKitchen && print == null)
            askToPrint(tr("Bon do kuchyně – účtenka %s", number)) { printProfiles(paidCart = cart, title = number.takeLast(6), note = "") }
        if (print == true && !askPrint) {
            printProfiles(receipt = receipt)
            printBlocks(ReceiptLayout(s.paperWidth.chars).layout(s.business, receipt), tr("Účtenka %s vytištěna", number), drawer)
        } else if (print == null && s.autoPrint || print == true && askPrint) {
            // Said no: the receipt stays saved (Historie → Tisk) and the drawer still opens for cash.
            askToPrint(tr("Účtenka %s", number), onSkip = { if (drawer) openDrawer(); _messages.tryEmit(tr("Účtenka %s uložena", number)) }) {
                printProfiles(receipt = receipt)
                printBlocks(ReceiptLayout(s.paperWidth.chars).layout(s.business, receipt), tr("Účtenka %s vytištěna", number), drawer)
            }
        } else {
            if (drawer) openDrawer()
            _messages.tryEmit(tr("Účtenka %s uložena", number))
        }
    }

    /** Prints the cart as a check print (předběžný účet) before payment. Nothing is stored or sent to EET. */
    fun printPreBill() {
        val cart = _cart.value
        if (cart.isEmpty()) return
        val s = settings.value
        val order = _editingOrder.value
        val note = order?.note
        // QR Platba for the whole amount with the bill's own variable symbol (the same as the QR on screen), which the
        // receipt keeps, so the bank payment pairs with this bill only. None when no bank account is set.
        val qr = if (s.iban == null) null else runCatching { qrFor(cart.total, qrSymbolFor(cart, order), "${s.businessName} platba") }.getOrNull()
        val doc = Receipt(order?.parkedLabel.orEmpty(), LocalDateTime.now(), s.cashier, cart, PaymentMethod.CARD, qr = qr, note = note.orEmpty(),
            kind = DocumentKind.PRE_BILL)
        printBlocks(ReceiptLayout(s.paperWidth.chars).layout(s.business, doc), tr("Předběžný účet vytištěn"), key = PRE_BILL_KEY)
    }

    /**
     * Saves the cart as an open order (for a delivery, takeaway or table) without payment and
     * optionally prints an order ticket. It can later be paid by any method, changed or cancelled;
     * EET only sees it once it is paid.
     */
    fun saveOpenOrder(note: String, print: Boolean) {
        val cart = _cart.value
        if (cart.isEmpty()) return
        val existing = _editingOrder.value
        val table = currentTable
        val customer = _customer.value
        val service = _serviceType.value
        _cart.value = Cart()
        _editingOrder.value = null
        _pendingTable.value = null
        _customer.value = null
        _serviceType.value = null
        _priceList.value = null
        viewModelScope.launch {
            if (existing != null && !stillOpen(existing.id)) return@launch
            val s = settings.value
            val now = LocalDateTime.now()
            val sale = if (existing != null) {
                existing.copy(total = cart.total, received = cart.total, discountPercent = cart.discountPercent, note = note.trim(),
                    kitchenReadyAt = null, customerId = customer?.id ?: existing.customerId, serviceType = service)
                    .also { salesDao.replace(it, itemsOf(cart)) }
            } else {
                val orderNo = flos.settings.nextOrderNumber()
                val millis = nowMillis(now)
                SaleEntity(
                    number = "O-$millis", createdAt = millis, openedAt = millis, total = cart.total, received = cart.total,
                    payment = "", cashier = s.cashier, discountPercent = cart.discountPercent,
                    status = SaleStatus.OPEN.name, orderNumber = orderNo, note = note.trim(), tableName = table, customerId = customer?.id,
                    serviceType = service,
                ).let { it.copy(id = salesDao.insert(it, itemsOf(cart))) }
            }
            _messages.tryEmit(sale.tableName?.let { tr("Stůl %s uložen", it) } ?: tr("Objednávka č. %d uložena", sale.orderNumber ?: 0))
            // The save dialog's "Vytisknout" box is the question here.
            if (print) printOrder(sale, cart)
        }
    }

    private fun printOrder(sale: SaleEntity, cart: Cart) {
        val s = settings.value
        val opened = LocalDateTime.ofInstant(Instant.ofEpochMilli(sale.openedAt ?: sale.createdAt), ZoneId.systemDefault())
        // A delivery / pick-up web order: a QR payment for the amount, so the customer can pay on receipt.
        val webVs = if (s.webOrderQr && cart.total > 0) cz.flos.core.WebOrders.variableSymbol(sale.note) else null
        val qr = webVs?.let { runCatching { qrFor(cart.total, it, "${s.businessName} objednavka WEB $it") }.getOrNull() }
        val doc = Receipt((sale.orderNumber ?: 0).toString(), opened, sale.cashier, cart, PaymentMethod.CARD, qr = qr, note = sale.note,
            kind = DocumentKind.ORDER)
        printBlocks(ReceiptLayout(s.paperWidth.chars).layout(s.business, doc), tr("Objednávka vytištěna"), key = orderPrintKey(sale.id))
        printProfiles(orderCart = cart, title = sale.tableName?.let { tr("Stůl %s", it) } ?: tr("Obj. %d", sale.orderNumber ?: 0),
            table = sale.tableName, waiter = sale.cashier, note = sale.note,
            time = opened.format(java.time.format.DateTimeFormatter.ofPattern("H:mm")))
    }

    fun reprintOrder(sw: SaleWithItems) = if (sw.sale.isParked) printParked(sw.sale, sw.toCart()) else printOrder(sw.sale, sw.toCart())

    /**
     * Parks the cart as an unpaid bill (Zaparkovat) in parking [kind]: it gets that parking's number (Q-0001 / C-0001) and a pre-bill with a QR
     * payment, but no receipt number and nothing in EET. Paying it later (Zaparkované účty) makes the normal
     * receipt with the next receipt number and sends it to EET; cancelling it records nothing.
     * A parked bill being changed keeps its number.
     */
    fun parkBill(kind: cz.flos.core.ParkedBills.Kind = cz.flos.core.ParkedBills.Kind.QR) {
        val cart = _cart.value
        if (cart.isEmpty()) return
        val existing = _editingOrder.value
        val table = currentTable
        val customer = _customer.value
        val service = _serviceType.value
        // A QR already shown or printed for this bill keeps its symbol, in case the guest pays that one.
        val shownVs = existing?.variableSymbol ?: existing?.id?.let { orderSymbols.remove(it) }
            ?: if (existing == null) qrReservation?.takeIf { it.first == cart }?.second?.also { qrReservation = null } else null
        _cart.value = Cart()
        _editingOrder.value = null
        _pendingTable.value = null
        _customer.value = null
        _serviceType.value = null
        _priceList.value = null
        viewModelScope.launch {
            if (existing != null && !stillOpen(existing.id)) return@launch
            val s = settings.value
            val now = LocalDateTime.now()
            // A parked bill changed and parked again in the same parking keeps its number; moved to the other one, it gets that one's next.
            val keep = existing?.parkedNumber?.takeIf { existing.parkingKind == kind }
            val number = keep ?: flos.settings.nextParkedNumber(kind)
            val kindName = if (keep != null) existing?.parkedKind else kind.name
            val vs = shownVs ?: cz.flos.core.ParkedBills.variableSymbol(kind, now.year, number)
            val sale = if (existing != null) {
                existing.copy(total = cart.total, received = cart.total, discountPercent = cart.discountPercent, parkedNumber = number,
                    parkedKind = kindName, variableSymbol = vs, customerId = customer?.id ?: existing.customerId, serviceType = service)
                    .also { salesDao.replace(it, itemsOf(cart)) }
            } else {
                val millis = nowMillis(now)
                SaleEntity(
                    number = "P-$millis", createdAt = millis, openedAt = millis, total = cart.total, received = cart.total,
                    payment = "", cashier = s.cashier, discountPercent = cart.discountPercent, variableSymbol = vs,
                    status = SaleStatus.OPEN.name, tableName = table, customerId = customer?.id, serviceType = service, parkedNumber = number,
                    parkedKind = kindName,
                ).let { it.copy(id = salesDao.insert(it, itemsOf(cart))) }
            }
            val label = sale.parkedLabel.orEmpty()
            askToPrint(tr("Předúčet %s", label), onSkip = { _messages.tryEmit(tr("Účet %s zaparkován", label)) },
                onBack = { reopenParked(sale.id) }) { printParked(sale, cart) }
        }
    }

    /** The bill just parked goes back into the cart; parked again in the same parking it keeps its number. */
    private fun reopenParked(id: Long) = viewModelScope.launch {
        if (!stillOpen(id)) return@launch
        val sw = salesDao.get(id) ?: return@launch
        editOrder(sw)
        _openSale.tryEmit(Unit)
    }

    /** The pre-bill of a parked bill: its number P-0001 and a QR payment with its own variable symbol. */
    private fun printParked(sale: SaleEntity, cart: Cart) {
        val s = settings.value
        val label = sale.parkedLabel.orEmpty()
        val qr = runCatching { qrFor(cart.total, sale.variableSymbol, "${s.businessName} ucet $label") }.getOrNull()
        val opened = LocalDateTime.ofInstant(Instant.ofEpochMilli(sale.openedAt ?: sale.createdAt), ZoneId.systemDefault())
        val doc = Receipt(label, opened, sale.cashier, cart, PaymentMethod.CARD, qr = qr,
            note = listOfNotNull(sale.tableName?.let { "Stůl $it" }, sale.note.takeIf { it.isNotBlank() }).joinToString("\n"),
            kind = DocumentKind.PRE_BILL)
        printBlocks(ReceiptLayout(s.paperWidth.chars).layout(s.business, doc), tr("Účet %s zaparkován, předúčet vytištěn", label), key = orderPrintKey(sale.id))
    }

    /** "účet P-0007" for a parked bill, "objednávka č. 12" for any other open order. */
    fun orderName(sale: SaleEntity): String = sale.parkedLabel?.let { tr("účet %s", it) } ?: tr("objednávka č. %d", sale.orderNumber ?: 0)

    // ---- More printers (kitchen, bar, a second receipt printer) ----
    val printerProfiles: StateFlow<List<cz.flos.core.PrinterProfile>> = settings.map { cz.flos.core.PrinterProfile.parse(it.printerProfilesJson) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, cz.flos.core.PrinterProfile.parse(settings.value.printerProfilesJson))

    fun savePrinterProfiles(list: List<cz.flos.core.PrinterProfile>) =
        updateSettings { it.copy(printerProfilesJson = cz.flos.core.PrinterProfile.encode(list)) }

    /** The settings that send to this profile's printer (the main printer's settings with its connection). */
    private fun settingsFor(p: cz.flos.core.PrinterProfile): AppSettings {
        val s = settings.value
        val type = cz.flos.pos.print.PrinterType.entries.firstOrNull { it.name == p.type } ?: s.printerType
        return s.copy(printerType = type, printerAddress = p.address, printerHost = p.host, printerPort = p.port, printerName = p.name)
    }

    private fun categoryOf(productId: Long): String? =
        products.value.firstOrNull { it.id == productId }?.categoryId?.let { id -> categories.value.firstOrNull { it.id == id }?.name }

    /**
     * Sends to the extra printers: [orderCart] as a kitchen/bar ticket (only that printer's categories),
     * [paidCart] the same for a counter sale paid at once, [receipt] as a copy on second receipt printers.
     * A printer that fails hands its job to its backup printer.
     */
    private fun printProfiles(
        orderCart: Cart? = null, paidCart: Cart? = null, receipt: Receipt? = null,
        title: String = "", table: String? = null, waiter: String = "", note: String = "", time: String = "",
    ) {
        val all = printerProfiles.value
        val list = all.filter { it.enabled }
        if (list.isEmpty()) return
        val s = settings.value
        val clock = time.ifBlank { LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("H:mm")) }
        for (p in list) {
            val blocks: List<ReceiptBlock> = when {
                receipt != null && p.printsReceipts -> ReceiptLayout(p.paper.chars).layout(s.business, receipt)
                orderCart != null && p.printsOrders || paidCart != null && p.printsPaidSales -> {
                    val cart = orderCart ?: paidCart!!
                    val lines = cart.items.filter { p.takes(categoryOf(it.productId)) }
                        .map { cz.flos.core.TicketLine(it.name, it.quantity, categoryOf(it.productId).orEmpty(), it.gross - it.discount) }
                    if (lines.isEmpty()) continue
                    cz.flos.core.KitchenTicket.layout(p, title, lines, table, waiter, clock, note)
                }
                else -> continue
            }
            sendToProfile(p, blocks, all)
        }
    }

    private fun sendToProfile(p: cz.flos.core.PrinterProfile, blocks: List<ReceiptBlock>, all: List<cz.flos.core.PrinterProfile>, test: Boolean = false) {
        viewModelScope.launch {
            val bytes = EscPosEncoder(p.paper, p.printerCharset, nativeQr = settings.value.printerNativeQr).encode(blocks, cut = p.cut)
            val beep = if (p.beep) byteArrayOf(0x1B, 0x42, 2, 2) else ByteArray(0)
            val job = bytes + beep
            val result = runCatching { repeat(p.copies.coerceIn(1, 5)) { printer.print(settingsFor(p), job) } }
            if (result.isSuccess) { if (test) _messages.tryEmit(tr("Zkušební tisk odeslán")); return@launch }
            val backup = all.firstOrNull { it.id == p.backupId && it.id != p.id && it.enabled }
            if (backup != null && runCatching { printer.print(settingsFor(backup), job) }.isSuccess) {
                _messages.tryEmit(tr("Tiskárna %s neodpovídá, vytištěno na %s.", p.name, backup.name))
            } else _messages.tryEmit(tr("Tiskárna %s: tisk se nezdařil (%s)", p.name, result.exceptionOrNull()?.message ?: ""))
        }
    }

    /** Test page of one printer: its name, a Czech sentence with every accent, and a sample ticket. */
    fun testPrintProfile(p: cz.flos.core.PrinterProfile) {
        val blocks = buildList {
            add(ReceiptBlock.Line(p.name, Align.CENTER, bold = true, large = true))
            add(ReceiptBlock.Line(tr("Zkušební tisk Flos"), Align.CENTER))
            add(ReceiptBlock.Line(cz.flos.core.KitchenTicket.CZECH_TEST))
            add(ReceiptBlock.Line("${p.paperMm} mm · ${p.charset}", Align.CENTER))
            add(ReceiptBlock.Separator)
            addAll(cz.flos.core.KitchenTicket.layout(p, "Obj. 1", listOf(cz.flos.core.TicketLine("Margherita · bez bazalky", 2.0, "Pizza", 30000))))
        }
        sendToProfile(p, blocks, printerProfiles.value, test = true)
    }

    /** "Test češtiny" for the main printer: shows whether the chosen code page prints č, ř, ů. */
    fun testCzech() {
        val s = settings.value
        printBlocks(listOf(
            ReceiptBlock.Line(tr("Test češtiny"), Align.CENTER, bold = true),
            ReceiptBlock.Line(cz.flos.core.KitchenTicket.CZECH_TEST),
            ReceiptBlock.Line(s.charset.label, Align.CENTER),
            ReceiptBlock.Feed(3),
        ), tr("Zkušební tisk odeslán"))
    }

    // ---- Ringing for new orders and when orders are taken (ordering hours, "stop orders") ----
    private val _ringing = MutableStateFlow(false)
    /** True while the loud ring for a new order sounds; the screens show a button to stop it. */
    val ringing: StateFlow<Boolean> = _ringing.asStateFlow()

    /** A new order arrived: the loud ring until someone stops it, or one short beep (as before). */
    private fun newOrderRing() {
        val s = settings.value
        if (!s.orderAlarm) { platform.beep(); return }
        _ringing.value = true
        platform.startAlarm(s.orderAlarmSound, s.orderAlarmVolume) { _ringing.value = false }
    }

    fun stopRinging() {
        _ringing.value = false
        platform.stopAlarm()
        remindLater()
    }

    private var reminder: kotlinx.coroutines.Job? = null

    /** Muted ("Ztlumit"), but the order still waits: a short soft beep now and then, until someone takes it. */
    private fun remindLater() {
        reminder?.cancel()
        val minutes = settings.value.orderRemindMinutes
        if (minutes <= 0) return
        reminder = viewModelScope.launch {
            while (true) {
                delay(minutes * 60_000L)
                if (_qrInbox.value.isEmpty() && _webInbox.value.isEmpty()) break
                if (!_ringing.value) platform.beep()
            }
        }
    }

    fun testRing() = settings.value.let { platform.testAlarm(it.orderAlarmSound, it.orderAlarmVolume) }

    /** Ordering hours or "stop orders" changed here and not yet saved in the back office. */
    @Volatile private var orderControlDirty = false
    private val orderControlMutex = kotlinx.coroutines.sync.Mutex()

    /**
     * Changes the ordering hours or "stop orders" and saves them in the back office right away, which then
     * turns away orders accordingly. Unreadable hours are not saved (the message says which day).
     */
    fun setOrderControl(transform: (cz.flos.core.OrderControl) -> cz.flos.core.OrderControl) {
        val next = transform(settings.value.orderControl)
        val week = listOf(next.qrHours, next.webHours).firstNotNullOfOrNull { cz.flos.core.OrderHours.problem(it) }
        updateSettings { it.withOrderControl(next) }
        if (week != null) { _messages.tryEmit(tr(week)); return }
        orderControlDirty = true
        viewModelScope.launch { syncOrderControl(pull = false, report = true) }
    }

    /** Sends a change made here, or (with [pull]) takes the one made on another till. */
    private suspend fun syncOrderControl(pull: Boolean, report: Boolean = false) {
        if (!settings.value.paired) return
        orderControlMutex.lock()
        try {
            if (orderControlDirty) {
                val c = settings.value.orderControl
                if (listOf(c.qrHours, c.webHours).any { cz.flos.core.OrderHours.problem(it) != null }) return
                runCatching { withContext(Dispatchers.IO) { boClient().setOrderControl(c) } }
                    .onSuccess { if (settings.value.orderControl == c) orderControlDirty = false }
                    .onFailure { if (report) _messages.tryEmit(tr("Nepodařilo se uložit do back office, zkusím to znovu: %s", it.message ?: "")) }
            } else if (pull) {
                val remote = runCatching { withContext(Dispatchers.IO) { boClient().orderControl() } }.getOrNull() ?: return
                if (!orderControlDirty && remote != settings.value.orderControl) updateSettings { it.withOrderControl(remote) }
            }
        } finally { orderControlMutex.unlock() }
    }

    private var sentOpenTables: List<String>? = null

    /** Tables with an open bill here, so their guests may still order after hours (only when that is used). */
    private suspend fun sendOpenTables(force: Boolean) {
        val s = settings.value
        if (!s.on(cz.flos.pos.data.AdvFeature.QR_ORDERING) || !s.qrHoursOn || !s.openTablesAfterHours) return
        val tables = openOrders.value.mapNotNull { it.sale.tableName?.trim()?.takeIf { t -> t.isNotEmpty() } }.distinct().sorted()
        if (!force && tables == sentOpenTables) return
        runCatching { withContext(Dispatchers.IO) { boClient().sendOpenTables(tables) } }.onSuccess { sentOpenTables = tables }
    }

    // ---- Orders from the tables (QR code on the table, Pokročilé nastavení → Objednávky z QR) ----
    private val _qrInbox = MutableStateFlow<List<cz.flos.core.TableOrder>>(emptyList())
    /** Orders from the tables waiting for the staff to accept or decline them. */
    val qrInbox: StateFlow<List<cz.flos.core.TableOrder>> = _qrInbox.asStateFlow()
    /** Orders this till has already shown or taken, so a second fetch does not bring them twice. */
    private val qrSeen = java.util.Collections.synchronizedSet(mutableSetOf<Long>())
    private val qrMutex = kotlinx.coroutines.sync.Mutex()
    private val qrTaking = java.util.Collections.synchronizedSet(mutableSetOf<Long>())

    private val _tableLinks = MutableStateFlow<List<cz.flos.core.TableLink>>(emptyList())
    /** The QR code link of each table, loaded from the back office. */
    val tableLinks: StateFlow<List<cz.flos.core.TableLink>> = _tableLinks.asStateFlow()

    private fun boClient(s: AppSettings = settings.value) = cz.flos.core.backoffice.BackOfficeClient(s.boUrl, s.boToken)

    /** Fetches new orders from the tables; asks the staff or puts them straight on the bill. */
    private suspend fun pollTableOrders() {
        val s = settings.value
        val orders = runCatching { withContext(Dispatchers.IO) { boClient(s).tableOrders() } }.getOrNull() ?: return
        val fresh = orders.filter { qrSeen.add(it.id) }
        if (fresh.isEmpty()) return
        newOrderRing()
        if (s.qrOrderApprove) _qrInbox.update { it + fresh }
        else fresh.forEach { acceptTableOrder(it).join() }
    }

    /** The order's lines as cart lines priced by this till; lines that no longer match a product are left out. */
    fun tableOrderCart(o: cz.flos.core.TableOrder, service: String? = null): Pair<Cart, List<String>> {
        val byId = products.value.associateBy { it.id }
        var cart = Cart()
        val missing = mutableListOf<String>()
        for (l in o.lines) {
            val p = byId[l.id]
            if (p == null || !p.active || p.openPrice) { missing += "#${l.id}"; continue }
            val groups = optionGroupsFor(p)
            if (!cz.flos.core.TableOrders.choicesValid(groups, l.choices) || l.qty !in 1..cz.flos.core.TableOrders.MAX_QTY) { missing += p.name; continue }
            val (name, price) = cz.flos.core.ProductOptions.apply(p.name, p.price, groups, cz.flos.core.TableOrders.chosen(l.choices))
            val (unit, auto) = priced(p, extras = price - p.price, service = service, list = null)
            cart = cart.add(p.id, cz.flos.core.LineNote.join(name, cz.flos.core.TableOrders.cleanNote(l.note)), unit, p.vatRate, l.qty.toDouble(), auto)
        }
        return cart to missing
    }

    /**
     * Takes an order from a table: tells the back office first (so no other till takes it too), then adds
     * the dishes to the table's open bill, or opens a new bill, and prints a ticket for the kitchen.
     */
    fun acceptTableOrder(o: cz.flos.core.TableOrder, print: Boolean? = null) = viewModelScope.launch {
        if (!qrTaking.add(o.id)) return@launch // a second tap while the first one is still running
        qrMutex.lock()
        try {
            val existing = openOrders.value.firstOrNull { it.sale.tableName == o.table }
            val (lines, missing) = tableOrderCart(o, existing?.sale?.serviceType)
            if (lines.isEmpty()) {
                _qrInbox.update { list -> list.filterNot { it.id == o.id } }
                runCatching { withContext(Dispatchers.IO) { boClient().ackTableOrder(o.id, false) } }
                _messages.tryEmit(tr("Objednávku ze stolu %s nelze přijmout: položky už nejsou v nabídce. Zveřejněte menu znovu.", o.table))
                return@launch
            }
            val taken = runCatching { withContext(Dispatchers.IO) { boClient().ackTableOrder(o.id, true) } }
            if (taken.isFailure) {
                // Not confirmed: stays in the list (or is fetched again) and can be tried once more.
                if (!settings.value.qrOrderApprove) qrSeen.remove(o.id)
                _messages.tryEmit(tr("Objednávku ze stolu %s se nepodařilo potvrdit: %s", o.table, taken.exceptionOrNull()?.message ?: ""))
                return@launch
            }
            _qrInbox.update { list -> list.filterNot { it.id == o.id } }
            if (taken.getOrNull() != true) { _messages.tryEmit(tr("Objednávku ze stolu %s už vyřídila jiná pokladna.", o.table)); return@launch }

            val note = listOf(tr("QR objednávka"), o.note.trim()).filter { it.isNotEmpty() }.joinToString(": ")
            val sale = if (existing != null) {
                var cart = existing.toCart()
                lines.items.forEach { cart = cart.add(it.productId, it.name, it.unitPrice, it.vatRate, it.quantity, it.discountPercent) }
                val joinedNote = listOf(existing.sale.note, o.note.trim()).filter { it.isNotBlank() }.joinToString(" · ")
                val updated = existing.sale.copy(total = cart.total, received = cart.total, kitchenReadyAt = null, note = joinedNote)
                salesDao.replace(updated, itemsOf(cart))
                // The same bill is open in the cart: show the new dishes there too, so saving it keeps them.
                if (_editingOrder.value?.id == existing.sale.id) {
                    _cart.update { c -> lines.items.fold(c) { acc, it -> acc.add(it.productId, it.name, it.unitPrice, it.vatRate, it.quantity, it.discountPercent) } }
                    _editingOrder.value = updated
                    cartBase = cart
                }
                updated
            } else {
                val millis = System.currentTimeMillis()
                SaleEntity(
                    number = "O-$millis", createdAt = millis, openedAt = millis, total = lines.total, received = lines.total,
                    payment = "", cashier = settings.value.cashier, status = SaleStatus.OPEN.name,
                    orderNumber = flos.settings.nextOrderNumber(), note = note, tableName = o.table,
                ).let { it.copy(id = salesDao.insert(it, itemsOf(lines))) }
            }
            _messages.tryEmit(tr("Objednávka ze stolu %s přijata", o.table) +
                (if (missing.isNotEmpty()) " " + tr("(vynecháno: %s)", missing.joinToString(", ")) else ""))
            if (print == true) printOrder(sale.copy(note = note), lines)
            else if (print == null && settings.value.qrOrderPrint) askToPrint(tr("Objednávka ze stolu %s", o.table)) { printOrder(sale.copy(note = note), lines) }
        } finally { qrMutex.unlock(); qrTaking.remove(o.id) }
    }

    /** Declines an order from a table; the guest's page says to ask the staff. */
    fun rejectTableOrder(o: cz.flos.core.TableOrder) = viewModelScope.launch {
        runCatching { withContext(Dispatchers.IO) { boClient().ackTableOrder(o.id, false) } }
            .onSuccess { _qrInbox.update { list -> list.filterNot { it.id == o.id } } }
            .onFailure { _messages.tryEmit(tr("Odmítnutí se nepodařilo odeslat: %s", it.message ?: "")) }
    }

    // ---- Orders from the website: delivery and pick-up (Pokročilé nastavení → Objednávky z webu) ----
    private val _webInbox = MutableStateFlow<List<cz.flos.core.WebOrderInbox>>(emptyList())
    /** Web orders waiting for the staff to accept (with a ready time) or decline. */
    val webInbox: StateFlow<List<cz.flos.core.WebOrderInbox>> = _webInbox.asStateFlow()
    private val webSeen = java.util.Collections.synchronizedSet(mutableSetOf<Long>())
    // Table reservations from the website; declared here because the ring watcher below needs it.
    private val _resInbox = MutableStateFlow<List<cz.flos.core.WebReservationInbox>>(emptyList())
    /** Web reservations waiting for the staff to confirm or decline. */
    val webResInbox: StateFlow<List<cz.flos.core.WebReservationInbox>> = _resInbox.asStateFlow()

    init {
        // The ring stops once every waiting order from the tables and the website is answered.
        viewModelScope.launch {
            var before = 0
            kotlinx.coroutines.flow.combine(_qrInbox, _webInbox, _resInbox) { a, b, c -> a.size + b.size + c.size }.collect { n ->
                if (before > 0 && n == 0) stopRinging()
                before = n
            }
        }
    }
    private val webTaking = java.util.Collections.synchronizedSet(mutableSetOf<Long>())

    // ---- Drivers and when they are back (Řidiči); their state is declared before init (the loop there reads it) ----
    private suspend fun pollDrivers() {
        val board = runCatching { withContext(Dispatchers.IO) { boClient().drivers() } }.getOrNull() ?: return
        _driverBoard.value = board
        if (!board.enabled) return
        val due = board.drivers.firstOrNull { it.alert && it.tripId != null && it.tripId !in driverAlertsShown } ?: return
        board.drivers.filter { it.alert }.mapNotNullTo(driverAlertsShown) { it.tripId }
        _driverAlert.value = due
        platform.beep()
        delay(400)
        platform.beep()
    }

    fun refreshDrivers() = viewModelScope.launch { pollDrivers() }

    fun dismissDriverAlert() { _driverAlert.value = null }

    /**
     * Hands an unpaid delivery order to a driver: the address (from the order's note or typed), the
     * customer, the amount and how they pay go to the driver's phone.
     */
    fun assignToDriver(sw: SaleWithItems, driver: cz.flos.core.DriverView, address: String) = viewModelScope.launch {
        val s = sw.sale
        val web = cz.flos.core.WebOrders.variableSymbol(s.note)
        val order = cz.flos.core.DriverOrderIn(
            ref = if (web != null) "WEB $web" else "Obj. č. ${s.orderNumber ?: 0}",
            address = address.trim(),
            label = sw.items.joinToString(", ") { "${cz.flos.core.Qty.format(it.quantity)}× ${it.name}" },
            customer = cz.flos.core.Drivers.customerFromNote(s.note).orEmpty(),
            phone = cz.flos.core.Drivers.phoneFromNote(s.note).orEmpty(),
            amount = s.total,
            payment = cz.flos.core.Drivers.paymentFromNote(s.note) ?: if (web != null) "QR / hotově" else "",
            note = cz.flos.core.Drivers.remarkFromNote(s.note).orEmpty(),
        )
        val r = runCatching { withContext(Dispatchers.IO) { boClient().assignToDriver(driver.id, order) } }
        if (r.isSuccess) _messages.tryEmit(tr("Předáno řidiči %s", driver.name))
        else _messages.tryEmit(tr("Řidiči se nepodařilo předat: %s", r.exceptionOrNull()?.message ?: ""))
        pollDrivers()
    }

    /** The driver is back (forgot to tap "Jsem zpět" on the phone). */
    fun driverBack(driver: cz.flos.core.DriverView) = viewModelScope.launch {
        runCatching { withContext(Dispatchers.IO) { boClient().driverBack(driver.id) } }
            .onFailure { _messages.tryEmit(tr("Nepodařilo se: %s", it.message ?: "")) }
        if (_driverAlert.value?.id == driver.id) _driverAlert.value = null
        pollDrivers()
    }

    /** Takes a delivery back from a driver. */
    fun removeDriverOrder(id: Long) = viewModelScope.launch {
        runCatching { withContext(Dispatchers.IO) { boClient().removeDriverOrder(id) } }
            .onFailure { _messages.tryEmit(tr("Nepodařilo se: %s", it.message ?: "")) }
        pollDrivers()
    }

    /** Fetches new web orders; the staff always confirm them, because the customer waits for a time. */
    private suspend fun pollWebOrders() {
        val orders = runCatching { withContext(Dispatchers.IO) { boClient().webOrders() } }.getOrNull() ?: return
        val fresh = orders.filter { webSeen.add(it.id) }
        if (fresh.isEmpty()) return
        newOrderRing()
        _webInbox.update { it + fresh }
    }

    /**
     * The web order as cart lines priced by this till: pizzas matched to products by number or name
     * (see [cz.flos.core.WebOrders.match]), half & half and extras by the restaurant's rule, and the
     * delivery fee. Lines without a matching product keep the website's price; their names are returned.
     */
    fun webOrderCart(w: cz.flos.core.WebOrderInbox): Pair<Cart, List<String>> {
        val o = w.order
        val prods = products.value.filter { it.active && !it.openPrice }
        fun find(n: Int, name: String) = cz.flos.core.WebOrders.match(n, name, prods) { cz.flos.core.WebOrders.Candidate(it.id, it.name, it.barcode) }
        var cart = Cart()
        val unmatched = mutableListOf<String>()
        var vat: VatRate? = null
        for (l in o.lines) {
            val a = find(l.number, l.name)
            val b = l.half?.let { find(it, l.halfName) }
            val name = cz.flos.core.WebOrders.lineName(l, a?.name ?: l.name, b?.name ?: l.halfName)
            if (a != null && (l.half == null || b != null)) {
                val unit = cz.flos.core.WebOrders.unitPrice(a.price, b?.price, l.extras)
                cart = cart.add(a.id, name, unit, a.vatRate, l.qty.toDouble())
                if (vat == null) vat = a.vatRate
            } else {
                unmatched += if (l.half != null) "${l.name} / ${l.halfName}" else l.name
                cart = cart.add(MANUAL_ITEM_ID, name, l.unitPrice * 100, a?.vatRate ?: VatRate.fromPercent(12), l.qty.toDouble())
            }
        }
        if (o.type == cz.flos.core.WebOrders.DELIVERY && o.deliveryFee > 0) {
            cart = cart.add(MANUAL_ITEM_ID, tr("Rozvoz"), o.deliveryFee * 100, vat ?: VatRate.fromPercent(12), 1.0)
        }
        return cart to unmatched
    }

    /**
     * Accepts a web order: tells the back office first (the customer's page shows the ready time and no
     * other till takes it), then saves it as an open order and prints the ticket with the customer's
     * details. The details stay on the open order (every print shows them) and are removed from the
     * stored sale when it is paid (see the privacy policy).
     */
    /** Whether accepting a web order also opens WhatsApp with the confirmation for the customer (kept while the app runs). */
    val webWhatsApp = MutableStateFlow(true)

    fun acceptWebOrder(w: cz.flos.core.WebOrderInbox, readyMinutes: Int, whatsapp: Boolean = false, readyAt: Long? = null, reply: String = "", print: Boolean? = null) = viewModelScope.launch {
        if (!webTaking.add(w.id)) return@launch
        if (w.order.type == cz.flos.core.WebOrders.TABLE) { try { acceptWebTableOrder(w, readyMinutes, print) } finally { webTaking.remove(w.id) }; return@launch }
        try {
            val (lines, unmatched) = webOrderCart(w)
            val message = cz.flos.core.WebOrders.cleanReply(reply)
            val taken = runCatching { withContext(Dispatchers.IO) { boClient().ackWebOrder(w.id, true, readyMinutes, readyAt, message) } }
            if (taken.isFailure) {
                _messages.tryEmit(tr("Objednávku z webu se nepodařilo potvrdit: %s", taken.exceptionOrNull()?.message ?: ""))
                return@launch
            }
            _webInbox.update { list -> list.filterNot { it.id == w.id } }
            if (taken.getOrNull() != true) { _messages.tryEmit(tr("Objednávku z webu už vyřídila jiná pokladna.")); return@launch }
            val o = w.order
            // A pre-order: its day and time; a clock time typed for today: that time; otherwise the clock time in the chosen minutes.
            val at = readyAt?.let { java.time.Instant.ofEpochMilli(it).atZone(cz.flos.core.OrderHours.ZONE).toLocalDateTime() }
            val laterDay = at != null && at.toLocalDate().isAfter(java.time.LocalDate.now(cz.flos.core.OrderHours.ZONE))
            val ready = if (at != null && laterDay) cz.flos.core.WebOrders.dayText(at.toLocalDate(), o.lang == "en") + " " + at.format(java.time.format.DateTimeFormatter.ofPattern("H:mm"))
                else if (at != null) at.format(java.time.format.DateTimeFormatter.ofPattern("H:mm"))
                else LocalDateTime.now().plusMinutes(readyMinutes.toLong()).format(java.time.format.DateTimeFormatter.ofPattern("H:mm"))
            val kind = if (o.type == cz.flos.core.WebOrders.DELIVERY) tr("Rozvoz") else tr("Osobní odběr")
            val note = "WEB ${w.id} · $kind · " + (if (laterDay) tr("PŘEDOBJEDNÁVKA") + " " else "") + tr("hotovo %s", ready) + " · " + tr(cz.flos.core.WebOrders.paymentText(o.payment))
            val millis = System.currentTimeMillis()
            // The customer's name, phone and address stay on the open order, so every print shows them.
            val ticket = cz.flos.core.WebOrders.ticketNote(note, o)
            val sale = SaleEntity(
                number = "O-$millis", createdAt = millis, openedAt = millis, total = lines.total, received = lines.total,
                payment = "", cashier = settings.value.cashier, status = SaleStatus.OPEN.name,
                orderNumber = flos.settings.nextOrderNumber(), note = ticket,
                // The WEB number is the QR symbol on the ticket: kept on the order, so editing the note cannot lose it.
                variableSymbol = cz.flos.core.WebOrders.variableSymbol(note),
            ).let { it.copy(id = salesDao.insert(it, itemsOf(lines))) }
            // The confirmation goes from the shop's own WhatsApp; the cashier only presses Send.
            val phone = o.customer?.phone.orEmpty()
            if (whatsapp && cz.flos.core.Notify.phoneDigits(phone) != null) {
                val s = settings.value
                sendMessage("whatsapp", phone, cz.flos.core.WebOrders.confirmation(w.id, o, ready, s.businessName, s.phone, message))
            }
            _messages.tryEmit(tr("Objednávka z webu přijata, hotovo v %s", ready) +
                (if (unmatched.isNotEmpty()) " " + tr("(cena z webu: %s)", unmatched.joinToString(", ")) else ""))
            // The ticket carries the name, phone and address for the kitchen and the driver; it can be
            // printed later from Objednávky when printing at once is switched off.
            if (print == true) printOrder(sale, lines)
            else if (print == null && settings.value.webOrderPrint) askToPrint(tr("Objednávka z webu č. %d", sale.orderNumber ?: 0)) { printOrder(sale, lines) }
        } finally { webTaking.remove(w.id) }
    }

    /**
     * A guest's order from a table on the restaurant's website: tells the back office first, then adds the
     * dishes to the table's open bill (or opens one), like an order from the Flos QR menu, and prints the
     * kitchen ticket when that is switched on.
     */
    private suspend fun acceptWebTableOrder(w: cz.flos.core.WebOrderInbox, readyMinutes: Int, print: Boolean? = null) = qrMutex.withLock {
        val o = w.order
        val table = o.table
        val existing = openOrders.value.firstOrNull { it.sale.tableName == table }
        val (lines, unmatched) = webOrderCart(w)
        val taken = runCatching { withContext(Dispatchers.IO) { boClient().ackWebOrder(w.id, true, readyMinutes) } }
        if (taken.isFailure) {
            _messages.tryEmit(tr("Objednávku ze stolu %s se nepodařilo potvrdit: %s", table, taken.exceptionOrNull()?.message ?: ""))
            return@withLock
        }
        _webInbox.update { list -> list.filterNot { it.id == w.id } }
        if (taken.getOrNull() != true) { _messages.tryEmit(tr("Objednávku ze stolu %s už vyřídila jiná pokladna.", table)); return@withLock }
        val note = listOf(tr("QR objednávka") + " (web)", o.note.trim()).filter { it.isNotEmpty() }.joinToString(": ")
        val sale = withContext(Dispatchers.IO) {
            if (existing != null) {
                var cart = existing.toCart()
                lines.items.forEach { cart = cart.add(it.productId, it.name, it.unitPrice, it.vatRate, it.quantity, it.discountPercent) }
                val joinedNote = listOf(existing.sale.note, o.note.trim()).filter { it.isNotBlank() }.joinToString(" · ")
                val updated = existing.sale.copy(total = cart.total, received = cart.total, kitchenReadyAt = null, note = joinedNote)
                salesDao.replace(updated, itemsOf(cart))
                updated
            } else {
                val millis = System.currentTimeMillis()
                SaleEntity(
                    number = "O-$millis", createdAt = millis, openedAt = millis, total = lines.total, received = lines.total,
                    payment = "", cashier = settings.value.cashier, status = SaleStatus.OPEN.name,
                    orderNumber = flos.settings.nextOrderNumber(), note = note, tableName = table,
                ).let { it.copy(id = salesDao.insert(it, itemsOf(lines))) }
            }
        }
        // The same bill is open in the cart: show the new dishes there too, so saving it keeps them.
        if (existing != null && _editingOrder.value?.id == existing.sale.id) {
            _cart.update { c -> lines.items.fold(c) { acc, it -> acc.add(it.productId, it.name, it.unitPrice, it.vatRate, it.quantity, it.discountPercent) } }
            _editingOrder.value = sale
            cartBase = salesDao.get(sale.id)?.toCart()
        }
        _messages.tryEmit(tr("Objednávka ze stolu %s přijata", table) +
            (if (unmatched.isNotEmpty()) " " + tr("(cena z webu: %s)", unmatched.joinToString(", ")) else ""))
        val tableSale = sale.copy(note = "WEB ${w.id} · " + tr("Stůl %s", table) + (if (o.note.isNotBlank()) "\n" + o.note.trim() else ""))
        if (print == true) printOrder(tableSale, lines)
        else if (print == null && settings.value.qrOrderPrint) askToPrint(tr("Objednávka ze stolu %s", table)) { printOrder(tableSale, lines) }
    }

    /** Declines a web order; the customer's page asks them to call. */
    /** Declines a web order; [reason] is shown to the customer on their order page (and sent on WhatsApp when [whatsapp]). */
    fun rejectWebOrder(w: cz.flos.core.WebOrderInbox, reason: String = "", whatsapp: Boolean = false) = viewModelScope.launch {
        val message = cz.flos.core.WebOrders.cleanReply(reason)
        runCatching { withContext(Dispatchers.IO) { boClient().ackWebOrder(w.id, false, message = message) } }
            .onSuccess {
                _webInbox.update { list -> list.filterNot { it.id == w.id } }
                val phone = w.order.customer?.phone.orEmpty()
                if (whatsapp && cz.flos.core.Notify.phoneDigits(phone) != null) {
                    val s = settings.value
                    sendMessage("whatsapp", phone, cz.flos.core.WebOrders.rejection(w.id, w.order, message, s.businessName, s.phone))
                }
            }
            .onFailure { _messages.tryEmit(tr("Odmítnutí se nepodařilo odeslat: %s", it.message ?: "")) }
    }

    // ---- Table reservations from the website (Pokročilé nastavení → Rezervace z webu) ----
    private val resSeen = java.util.Collections.synchronizedSet(mutableSetOf<Long>())
    private val resTaking = java.util.Collections.synchronizedSet(mutableSetOf<Long>())

    /** The rules the website's form follows, from this till's settings (published with the menu). */
    fun reservationRules(s: cz.flos.pos.data.AppSettings = settings.value): cz.flos.core.ReservationRules =
        cz.flos.core.WebReservations.cleanRules(cz.flos.core.ReservationRules(
            s.webResMaxGuests, s.webResDaysAhead, s.webResFrom, s.webResTo, s.webResNotice,
            s.webResClosedDays.split(',', ' ', ';').mapNotNull { it.trim().toIntOrNull() },
        ))

    private suspend fun pollWebReservations() {
        val list = runCatching { withContext(Dispatchers.IO) { boClient().webReservations() } }.getOrNull() ?: return
        val fresh = list.filter { resSeen.add(it.id) }
        if (fresh.isEmpty()) return
        newOrderRing()
        _resInbox.update { it + fresh }
    }

    /** The reservation as it is saved in Rezervace when confirmed. */
    fun webReservationEntity(w: cz.flos.core.WebReservationInbox, table: String): cz.flos.pos.data.ReservationEntity {
        val r = w.reservation
        return cz.flos.pos.data.ReservationEntity(
            name = r.name, phone = r.phone, guests = r.guests, at = cz.flos.core.WebReservations.startMillis(r) ?: System.currentTimeMillis(),
            tableName = table.trim().ifEmpty { null }, note = cz.flos.core.WebReservations.tillNote(w.id, r),
        )
    }

    /**
     * Confirms a web reservation: tells the back office first (another till may have answered it), then saves
     * it in Rezervace with the chosen [table], and opens WhatsApp with the confirmation when [whatsapp].
     */
    fun acceptWebReservation(w: cz.flos.core.WebReservationInbox, table: String, reply: String = "", whatsapp: Boolean = false) = viewModelScope.launch {
        if (!resTaking.add(w.id)) return@launch
        try {
            val message = cz.flos.core.WebOrders.cleanReply(reply)
            val taken = runCatching { withContext(Dispatchers.IO) { boClient().ackWebReservation(w.id, true, table.trim(), message) } }
            if (taken.isFailure) {
                _messages.tryEmit(tr("Rezervaci z webu se nepodařilo potvrdit: %s", taken.exceptionOrNull()?.message ?: ""))
                return@launch
            }
            _resInbox.update { list -> list.filterNot { it.id == w.id } }
            if (taken.getOrNull() != true) { _messages.tryEmit(tr("Rezervaci z webu už vyřídila jiná pokladna.")); return@launch }
            reservationDao.upsert(webReservationEntity(w, table).copy(createdAt = System.currentTimeMillis()))
            val r = w.reservation
            if (whatsapp && cz.flos.core.Notify.phoneDigits(r.phone) != null) {
                val s = settings.value
                sendMessage("whatsapp", r.phone, cz.flos.core.WebReservations.confirmation(w.id, r, table.trim(), s.businessName, s.phone, message))
            }
            _messages.tryEmit(tr("Rezervace z webu potvrzena: %s", r.name + ", " + cz.flos.core.WebReservations.whenText(r, false)))
        } finally { resTaking.remove(w.id) }
    }

    /** Declines a web reservation; [reason] is shown to the customer on the website (and sent on WhatsApp when [whatsapp]). */
    fun rejectWebReservation(w: cz.flos.core.WebReservationInbox, reason: String = "", whatsapp: Boolean = false) = viewModelScope.launch {
        val message = cz.flos.core.WebOrders.cleanReply(reason)
        runCatching { withContext(Dispatchers.IO) { boClient().ackWebReservation(w.id, false, message = message) } }
            .onSuccess {
                _resInbox.update { list -> list.filterNot { it.id == w.id } }
                val r = w.reservation
                if (whatsapp && cz.flos.core.Notify.phoneDigits(r.phone) != null) {
                    val s = settings.value
                    sendMessage("whatsapp", r.phone, cz.flos.core.WebReservations.rejection(w.id, r, message, s.businessName, s.phone))
                }
            }
            .onFailure { _messages.tryEmit(tr("Odmítnutí se nepodařilo odeslat: %s", it.message ?: "")) }
    }

    /** Loads the QR code link of every table from the back office (the menu must be published). */
    fun loadTableLinks() = viewModelScope.launch {
        val s = settings.value
        if (!s.paired) { _messages.tryEmit(tr("Nejdřív spárujte pokladnu s back office.")); return@launch }
        if (s.tableList.isEmpty()) { _messages.tryEmit(tr("Nejdřív zadejte stoly v Nastavení.")); return@launch }
        runCatching { withContext(Dispatchers.IO) { boClient(s).tableLinks(s.tableList) } }
            .onSuccess { _tableLinks.value = it }
            .onFailure { _messages.tryEmit(tr("Odkazy stolů se nepodařilo načíst: %s", it.message ?: "")) }
    }

    /** The address in a table's QR code: the Flos menu, or the restaurant's own website when it is set (tableMenuUrl). */
    fun tableQrLink(l: cz.flos.core.TableLink): String = cz.flos.core.TableOrders.websiteLink(settings.value.tableMenuUrl, l.path)

    /** Prints a QR code for every table on the receipt printer, to stand on the tables. */
    fun printTableQrs() {
        val links = _tableLinks.value
        if (links.isEmpty()) return
        val name = settings.value.businessName
        printBlocks(links.flatMap { cz.flos.core.MenuPage.poster(name, tableQrLink(it), tr("Objednejte zde"), it.table) }, tr("QR kódy stolů vytištěny"))
    }

    /** Prints the QR code of one table (long press on the table): loads its signed link from the back office first. */
    fun printTableQr(table: String) = viewModelScope.launch {
        val s = settings.value
        if (!s.paired) { _messages.tryEmit(tr("Nejdřív spárujte pokladnu s back office.")); return@launch }
        runCatching { withContext(Dispatchers.IO) { boClient(s).tableLinks(listOf(table)) } }
            .onSuccess { links ->
                val l = links.firstOrNull() ?: return@onSuccess
                printBlocks(cz.flos.core.MenuPage.poster(s.businessName, tableQrLink(l), tr("Objednejte zde"), l.table), tr("QR kód stolu %s vytištěn", l.table))
            }
            .onFailure { _messages.tryEmit(tr("Odkazy stolů se nepodařilo načíst: %s", it.message ?: "")) }
    }

    /** Loads an open order into the cart so items can be added or removed. */
    fun editOrder(sw: SaleWithItems) {
        setCartAside()
        cartBase = sw.toCart()
        _cart.value = sw.toCart()
        _editingOrder.value = sw.sale
        _pendingTable.value = null
        _customer.value = null
        _serviceType.value = sw.sale.serviceType
        _priceList.value = null
        sw.sale.customerId?.let { id -> viewModelScope.launch { _customer.value = customerDao.get(id) } }
    }

    /** Parked bills cancelled since [from], for T-Park (they stay there struck out). */
    fun cancelledParkedSince(from: Long) = salesDao.cancelledParkedSince(from)

    /** Cancels an unpaid order. It stays in history as cancelled; nothing is sent to EET. */
    fun cancelOrder(sw: SaleWithItems, reason: String) = viewModelScope.launch {
        if (!allow(cz.flos.core.Permission.CANCEL_ORDER)) return@launch
        if (!stillOpen(sw.sale.id)) return@launch
        voidOrder(sw, reason)
        _messages.tryEmit(if (sw.sale.isParked) tr("Účet %s zrušen", sw.sale.parkedLabel.orEmpty()) else tr("Objednávka č. %d zrušena", sw.sale.orderNumber ?: 0))
    }

    /** "Zrušit vše" on a parking: cancels every bill shown; each stays struck out in T-Park and in the history. */
    fun cancelOrders(bills: List<SaleWithItems>, reason: String) = viewModelScope.launch {
        if (!allow(cz.flos.core.Permission.CANCEL_ORDER)) return@launch
        val open = bills.filter { it.sale.isOpen && it.sale.id !in closing && salesDao.statusOf(it.sale.id) == SaleStatus.OPEN.name }
        open.forEach { voidOrder(it, reason) }
        _messages.tryEmit(tr("Zrušeno účtů: %d", open.size))
    }

    /**
     * "Smazat": erases parked bills that were never paid (waiting or cancelled) as if they had never been made. They have
     * no receipt and nothing went to EET. Anyone at the till may do it and nothing is recorded (the owner's decision).
     */
    fun deleteParked(bills: List<SaleWithItems>) = viewModelScope.launch {
        val gone = bills.filter { it.sale.isParked && it.sale.status != SaleStatus.PAID.name }
        gone.forEach { salesDao.eraseUnpaid(it.sale.id) }
        if (gone.any { it.sale.id == _editingOrder.value?.id }) clearCart()
        _messages.tryEmit(if (gone.size == 1) tr("Účet %s smazán", gone[0].sale.parkedLabel.orEmpty()) else tr("Smazáno účtů: %d", gone.size))
    }

    private suspend fun voidOrder(sw: SaleWithItems, reason: String) {
        audit(if (sw.sale.isParked) tr("Zrušen zaparkovaný účet %s (%s)", sw.sale.parkedLabel.orEmpty(), Money.format(sw.sale.total))
            else tr("Zrušena objednávka č. %d (%s)", sw.sale.orderNumber ?: 0, Money.format(sw.sale.total)), reason)
        val note = listOf(sw.sale.note, reason.trim().takeIf { it.isNotEmpty() }?.let { tr("Zrušeno: %s", it) })
            .filterNot { it.isNullOrBlank() }.joinToString(" · ")
        salesDao.update(sw.sale.copy(status = SaleStatus.VOID.name, note = note, createdAt = System.currentTimeMillis()))
        if (_editingOrder.value?.id == sw.sale.id) clearCart()
    }

    /** Sends one record now; on failure the background worker takes over. */
    private suspend fun sendToEet(r: EetRecordEntity): EetRecordEntity {
        _busy.value = tr("Odesílám tržbu do EET…")
        val after = try { eet.send(r.id) ?: r } finally { _busy.value = null }
        when (after.status) {
            EetStatus.PENDING -> {
                platform.scheduleEetRetry()
                _messages.tryEmit(tr("EET neodpověděla včas, tržba se odešle automaticky později."))
            }
            EetStatus.REJECTED -> _messages.tryEmit(tr("EET odmítla tržbu: %s", after.lastError))
            else -> {}
        }
        return after
    }

    private fun eetInfo(r: EetRecordEntity) = EetReceiptInfo(r.idJednotky, r.idPokl, r.pok, r.test)

    suspend fun receiptOf(sw: SaleWithItems, copy: Boolean = true): Receipt {
        val s = settings.value
        val created = LocalDateTime.ofInstant(Instant.ofEpochMilli(sw.sale.createdAt), ZoneId.systemDefault())
        val payment = sw.sale.paymentMethod ?: PaymentMethod.CASH
        val foreign = sw.sale.isForeign && payment == PaymentMethod.QR_TRANSFER
        val qr = if (sw.sale.isMixed) {
            // A mixed payment's QR code is for its QR part only.
            sw.sale.qrPart.takeIf { it > 0 }?.let { qrFor(it, sw.sale.variableSymbol, "${s.businessName} uctenka ${sw.sale.number}") }
        } else if (payment == PaymentMethod.QR_TRANSFER && !foreign) {
            qrFor(sw.sale.total + (if (sw.sale.awaitsTransfer) sw.sale.tip else 0), sw.sale.variableSymbol, "${s.businessName} uctenka ${sw.sale.number}")
        } else null
        val epc = if (foreign) s.eurIban?.let { iban ->
            cz.flos.core.EpcQr(s.businessName, iban, sw.sale.payAmount!!, "/VS/${sw.sale.variableSymbol} Uctenka ${sw.sale.number}", cz.flos.core.EpcQr.bicForIban(iban))
        } else null
        val record = eetDao.forSale(sw.sale.id).firstOrNull { !it.storno }
        if (!sw.sale.isPaid) {
            return Receipt((sw.sale.orderNumber ?: 0).toString(), created, sw.sale.cashier, sw.toCart(), PaymentMethod.CARD,
                note = sw.sale.note, kind = DocumentKind.ORDER)
        }
        val refundOf = sw.sale.refundOf?.let { salesDao.get(it)?.sale?.number }
        val note = listOfNotNull(sw.sale.serviceType, sw.sale.tableName?.let { tr("Stůl %s", it) }, sw.sale.note.takeIf { it.isNotBlank() }).joinToString(" · ")
        return Receipt(sw.sale.number, created, sw.sale.cashier, sw.toCart(), payment, sw.sale.cashGiven, qr.takeIf { refundOf == null }, copy,
            eet = record?.let(::eetInfo), note = note, epc = epc, eurRate = epc?.let { sw.sale.eurRate }, refundOf = refundOf,
            parts = if (sw.sale.isMixed) sw.sale.parts else emptyList(), tip = sw.sale.tip)
    }

    suspend fun receiptPreview(sw: SaleWithItems): String {
        val s = settings.value
        val blocks = ReceiptLayout(s.paperWidth.chars).layout(s.business, receiptOf(sw))
        return ReceiptLayout.toPlainText(blocks, s.paperWidth.chars)
    }

    suspend fun eetRecordsFor(sw: SaleWithItems): List<EetRecordEntity> = eetDao.forSale(sw.sale.id)

    fun reprint(sw: SaleWithItems) = viewModelScope.launch {
        val s = settings.value
        printBlocks(ReceiptLayout(s.paperWidth.chars).layout(s.business, receiptOf(sw)), tr("Kopie vytištěna"), key = salePrintKey(sw.sale.id))
    }

    /**
     * Cancels (storno) a sale. The original stays in history marked as cancelled; a storno
     * document with its own number and a negative amount is recorded in EET and printed.
     */
    fun cancelSale(sw: SaleWithItems, reason: String = "") = viewModelScope.launch {
        if (!allow(cz.flos.core.Permission.STORNO)) return@launch
        cancelNow(sw, reason)
    }

    /**
     * Whether a receipt can be cancelled as a whole: not when it already is, and not after some of its items were
     * returned (the money for them would go back twice). Says why when it cannot.
     */
    private suspend fun canCancel(id: Long): Boolean {
        val why = when {
            salesDao.get(id)?.sale?.cancelled != false -> tr("Účtenka už je stornovaná.")
            salesDao.refundsOf(id).isNotEmpty() -> tr("Z účtenky už byly vráceny položky. Vraťte i zbylé přes „Vrátit položky“, nebo nejdřív stornujte vratku.")
            else -> return true
        }
        _messages.tryEmit(why)
        return false
    }

    /** Cancels the receipt as it is stored now; false (nothing done) when it cannot be cancelled. */
    private suspend fun cancelNow(shown: SaleWithItems, reason: String): Boolean {
        if (!closing.add(shown.sale.id)) return false
        try {
            if (!canCancel(shown.sale.id)) return false
            cancelStored(salesDao.get(shown.sale.id) ?: return false, reason)
            return true
        } finally {
            closing.remove(shown.sale.id)
        }
    }

    private suspend fun cancelStored(sw: SaleWithItems, reason: String) {
        audit(tr("Storno účtenky %s (%s)", sw.sale.number, Money.format(sw.sale.received)), reason)
        val s = settings.value
        val now = LocalDateTime.now()
        val millis = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val stornoNumber = flos.settings.nextReceiptNumber(now.year)
        salesDao.update(sw.sale.copy(cancelled = true, stornoNumber = stornoNumber, cancelledAt = millis, uploaded = false))
        // A storno is recorded in EET only when the original sale was (not for invoices or sales before EET was switched on).
        // The storno reverses everything recorded for the sale, including a tip the business kept.
        val recorded = eetDao.forSale(sw.sale.id).filterNot { it.storno }
        val record = if (recorded.isNotEmpty()) eet.createRecord(sw.sale.id, stornoNumber, millis, -recorded.sumOf { it.amount }, storno = true) else null
        val sent = record?.let { sendToEet(it) }
        _messages.tryEmit(tr("Účtenka %s stornována dokladem %s", sw.sale.number, stornoNumber))
        if (s.autoPrint) {
            val doc = Receipt(stornoNumber, now, s.cashier, sw.toCart(), sw.sale.paymentMethod ?: PaymentMethod.CASH, null, null,
                eet = sent?.let(::eetInfo), stornoOf = sw.sale.number)
            askToPrint(tr("Storno doklad %s", stornoNumber)) { printBlocks(ReceiptLayout(s.paperWidth.chars).layout(s.business, doc), tr("Storno doklad vytištěn")) }
        }
    }

    // ---- Changing a past receipt ----

    /**
     * Whether changing the payment method of [sw] needs a storno and a new receipt: always when
     * the sale was recorded in EET (the tax administration keeps what was sent), or when the new
     * method would have to be recorded now. Otherwise the receipt is changed in place.
     */
    suspend fun paymentChangeNeedsNewReceipt(sw: SaleWithItems, method: PaymentMethod): Boolean =
        eetDao.forSale(sw.sale.id).any { !it.storno } || (settings.value.eetEnabled && method.eet && sw.sale.paymentMethod?.eet == false)

    /**
     * Changes how a paid receipt was paid (cash → QR and so on). The change is written to the
     * record with who, when and the old method; reports, shift totals and bank matching follow
     * the receipt. When the receipt is in EET it is cancelled (storno) and a new receipt with the
     * same items and the new method is made in one step.
     */
    fun changePayment(sw: SaleWithItems, method: PaymentMethod, reason: String, print: Boolean) = viewModelScope.launch {
        if (!allow(cz.flos.core.Permission.STORNO)) return@launch
        val old = sw.sale
        if (!old.isPaid || old.cancelled || old.isRefund) return@launch
        if (old.paymentMethod == method && !old.isMixed) return@launch
        val oldLabel = if (old.isMixed) old.parts.joinToString(" + ") { tr(it.method.label) + " " + Money.format(it.amount) }
            else tr(old.paymentMethod?.label ?: old.payment)
        val newReceipt = paymentChangeNeedsNewReceipt(sw, method)
        if (newReceipt && !canCancel(old.id)) return@launch
        logChange(tr("Účtenka %s: platba změněna z „%s“ na „%s“", old.number, oldLabel, tr(method.label)), reason)
        if (newReceipt) {
            if (!cancelNow(sw, reason.ifBlank { tr("Změna způsobu platby") })) return@launch
            pay(null, sw.toCart(), method, cashGiven = null, table = old.tableName, service = old.serviceType, print = print, kitchen = false, partOf = old,
                customer = old.customerId?.let { customerDao.get(it) }, tipGiven = old.tip)
            return@launch
        }
        val s = settings.value
        val transfer = method == PaymentMethod.QR_TRANSFER || method == PaymentMethod.BANK_TRANSFER
        val wasTransfer = old.transferStatus != null
        val received = if (method == PaymentMethod.CASH) Money.roundToCrowns(old.total) else old.total
        val vs = old.variableSymbol ?: variableSymbolOf(old.number)
        val changed = old.copy(
            payment = method.name, paymentParts = null, cashPart = 0,
            cashGiven = if (method == PaymentMethod.CASH) old.cashGiven else null,
            received = received,
            variableSymbol = if (transfer) vs else null,
            bankStatus = when {
                !transfer -> null
                wasTransfer -> old.bankStatus
                else -> TransferStatus.WAITING.name
            },
            bankPaid = if (transfer) old.bankPaid else 0,
            bankConfirmedAt = if (transfer) old.bankConfirmedAt else null,
            uploaded = false,
        )
        salesDao.update(changed)
        if (transfer && changed.bankStatus == TransferStatus.WAITING.name && s.bankSource != BankSource.OFF)
            viewModelScope.launch { runCatching { flos.bank.rematch() }.onSuccess { report(it, silent = true) } }
        _messages.tryEmit(tr("Účtenka %s: platba změněna na „%s“", old.number, tr(method.label)))
        if (print) reprint(SaleWithItems(changed, sw.items))
    }

    /** A change of a past receipt is always written down (who, when, what), not only with "Důvod storna" switched on. */
    private suspend fun logChange(what: String, reason: String) {
        val text = what + (reason.trim().takeIf { it.isNotEmpty() }?.let { "\n" + tr("Důvod: %s", it) } ?: "")
        noteDao.upsert(cz.flos.pos.data.NoteEntity(target = cz.flos.pos.data.NoteTarget.AUDIT.name, text = text,
            createdAt = System.currentTimeMillis(), author = settings.value.cashier))
    }

    /** Wrong items or prices on a paid receipt: storno now, then the same items go back to the cart to be sold again correctly. */
    fun correctItems(sw: SaleWithItems, reason: String, onDone: () -> Unit) = viewModelScope.launch {
        if (!allow(cz.flos.core.Permission.STORNO)) return@launch
        if (!canCancel(sw.sale.id)) return@launch
        logChange(tr("Účtenka %s: oprava položek (storno a nový doklad)", sw.sale.number), reason)
        if (cancelNow(sw, reason.ifBlank { tr("Oprava položek") })) onDone()
    }

    // ---- Refunds of single items ----

    /** How many of each line of [sw] can still be returned (lines already returned are subtracted). */
    suspend fun refundable(sw: SaleWithItems): List<Double> {
        val done = salesDao.refundsOf(sw.sale.id).flatMap { it.items }
        return sw.items.map { item ->
            val returned = done.filter { it.productId == item.productId && it.name == item.name && it.unitPrice == item.unitPrice }.sumOf { -it.quantity }
            Qty.norm(item.quantity - returned).coerceAtLeast(0.0)
        }
    }

    /**
     * Returns some items of a paid receipt ([quantities]: line index → quantity). A refund
     * document (vratka) with its own number and negative quantities is stored, recorded in EET
     * with a negative amount when the original was, and printed. The money goes back the same
     * way it was paid.
     */
    fun refund(sw: SaleWithItems, quantities: Map<Int, Double>, reason: String = "") = viewModelScope.launch {
        if (!allow(cz.flos.core.Permission.REFUND)) return@launch
        if (!sw.sale.isPaid || sw.sale.cancelled || sw.sale.isRefund) return@launch
        audit(tr("Vratka z účtenky %s", sw.sale.number) + ": " + quantities.entries.joinToString(", ") { (i, q) ->
            Qty.format(q) + "× " + (sw.items.getOrNull(i)?.name ?: "?") }, reason)
        val left = refundable(sw)
        val items = sw.items.mapIndexedNotNull { i, item ->
            val q = Qty.norm((quantities[i] ?: 0.0).coerceIn(0.0, left.getOrElse(i) { 0.0 }))
            if (q >= Qty.MIN) item.copy(id = 0, quantity = -q) else null
        }
        if (items.isEmpty()) return@launch
        val s = settings.value
        val payment = sw.sale.paymentMethod ?: PaymentMethod.CASH
        val cart = Cart(items.map { CartItem(it.productId, it.name, it.unitPrice, VatRate.fromPercent(it.vatPercent), it.quantity, it.discountPercent) },
            sw.sale.discountPercent)
        val now = LocalDateTime.now()
        val millis = nowMillis(now)
        val number = flos.settings.nextReceiptNumber(now.year)
        val received = if (payment == PaymentMethod.CASH) Money.roundToCrowns(cart.total) else cart.total
        val sale = SaleEntity(
            number = number, createdAt = millis, total = cart.total, payment = payment.name, cashier = s.cashier,
            discountPercent = sw.sale.discountPercent, received = received, refundOf = sw.sale.id, tableName = sw.sale.tableName,
            note = tr("Vratka k účtence %s", sw.sale.number),
        )
        val id = salesDao.insert(sale, items)
        val wasRecorded = eetDao.forSale(sw.sale.id).any { !it.storno }
        val record = if (wasRecorded && received != 0L) eet.createRecord(id, number, millis, received, storno = false) else null
        val sent = record?.let { sendToEet(it) }
        _messages.tryEmit(tr("Vratka %s: vraťte zákazníkovi %s", number, Money.format(-received)))
        if (payment == PaymentMethod.CASH && s.openDrawer) openDrawer()
        if (s.autoPrint) {
            val doc = Receipt(number, now, s.cashier, cart, payment, eet = sent?.let(::eetInfo), refundOf = sw.sale.number)
            askToPrint(tr("Vratka %s", number)) { printBlocks(ReceiptLayout(s.paperWidth.chars).layout(s.business, doc), tr("Vratka vytištěna")) }
        }
    }

    // ---- Statistics ----

    /** Statistics for the days [from]..[to] (inclusive), compared with the same number of days before. */
    /** Sales as the statistics need them, with product names and categories from the catalogue. */
    private suspend fun statSales(list: List<SaleWithItems>): List<cz.flos.core.StatSale> {
        val products = catalog.allProducts().associateBy { it.id }
        val categories = categories.value.associateBy { it.id }
        return list.map { sw ->
            cz.flos.core.StatSale(
                at = sw.sale.createdAt, received = sw.sale.received, tip = sw.sale.tip,
                payment = sw.sale.paymentMethod ?: PaymentMethod.CASH, cashier = sw.sale.cashier, cancelled = sw.sale.cancelled,
                refund = sw.sale.isRefund, number = sw.sale.number,
                parts = if (sw.sale.isMixed) sw.sale.parts else emptyList(), dayAt = sw.sale.dayAt, vat = sw.toCart().vatBreakdown(),
                items = sw.toCart().let { c -> c.items.zip(c.lineTotals) }.map { (item, amount) ->
                    val product = products[item.productId]
                    cz.flos.core.StatItem(
                        name = product?.name ?: item.name,
                        category = product?.categoryId?.let(categories::get)?.name ?: tr("Bez kategorie"),
                        quantity = item.quantity, total = amount,
                    )
                },
            )
        }
    }

    private fun startOf(d: LocalDate) = d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    suspend fun statistics(from: LocalDate, to: LocalDate): cz.flos.core.Statistics {
        val days = java.time.temporal.ChronoUnit.DAYS.between(from, to) + 1
        val current = salesDao.ofDays(startOf(from), startOf(to.plusDays(1)))
        val previous = salesDao.ofDays(startOf(from.minusDays(days)), startOf(from))
        return cz.flos.core.Statistics.of(statSales(current), from, to, ZoneId.systemDefault(), statSales(previous))
    }

    /** Receipt statistics: how many receipts, how big, when, and the largest ones. */
    suspend fun receiptStatistics(from: LocalDate, to: LocalDate): cz.flos.core.ReceiptStatistics {
        val list = salesDao.ofDays(startOf(from), startOf(to.plusDays(1)))
        return cz.flos.core.ReceiptStatistics.of(statSales(list), from, to, ZoneId.systemDefault())
    }

    /** Parked bills of a period: how many were paid (receipt + EET) and how many were cancelled. */
    data class ParkedStats(val paid: Int, val paidTotal: Long, val cancelled: Int, val cancelledTotal: Long)

    /** Per parking (QR, cash): bills of the period that were paid and that were cancelled. */
    suspend fun parkedStatistics(from: LocalDate, to: LocalDate): Map<cz.flos.core.ParkedBills.Kind, ParkedStats> {
        val list = salesDao.parkedBetween(startOf(from), startOf(to.plusDays(1)))
        return cz.flos.core.ParkedBills.Kind.entries.associateWith { kind ->
            val own = list.filter { it.parkingKind == kind }
            val paid = own.filter { it.isPaid && !it.cancelled }
            val cancelled = own.filter { it.saleStatus == SaleStatus.VOID }
            ParkedStats(paid.size, paid.sumOf { it.total }, cancelled.size, cancelled.sumOf { it.total })
        }
    }

    /**
     * Parked bills still waiting for payment, per parking, that were parked in [from, to): shown on the closing
     * reports so they can be checked, but not part of the takings (they have no receipt yet). Both parkings
     * are always listed, also with 0, so the report always shows the two lines.
     */
    fun parkedWaiting(from: Long, to: Long?): List<cz.flos.core.ParkedLine> =
        cz.flos.core.ParkedBills.Kind.entries.map { kind ->
            val own = parkedBills.value.filter { sw ->
                val at = sw.sale.openedAt ?: sw.sale.createdAt
                sw.sale.parkingKind == kind && at >= from && (to == null || at < to)
            }
            // Parkoviště QR counts in the totals (its money comes to the bank); Parkoviště Hotově is only shown.
            cz.flos.core.ParkedLine(kind.title, own.size, own.sumOf { s -> s.sale.total }, counted = kind == cz.flos.core.ParkedBills.Kind.QR)
        }

    /** The categories counted as pizza: chosen in the settings, else those whose name says pizza. */
    fun pizzaCategoryNames(names: List<String> = categories.value.map { it.name }): Set<String> {
        val chosen = settings.value.pizzaCategories.split('|').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        return chosen.ifEmpty { names.filter { cz.flos.core.PizzaCount.looksLikePizza(it) }.toSet() }
    }

    /** Pizzas on these bills (cancelled ones left out); a half counts 0.5. */
    suspend fun pizzaQty(sales: List<SaleWithItems>): Double = withContext(Dispatchers.IO) {
        val names = pizzaCategoryNames()
        val cats = categories.value.filter { it.name in names }.map { it.id }.toSet()
        if (cats.isEmpty()) return@withContext 0.0
        val pizza = catalog.allProducts().filter { it.categoryId in cats }.map { it.id }.toSet()
        cz.flos.core.Qty.norm(sales.filter { !it.sale.cancelled }.sumOf { sw -> sw.toCart().items.filter { it.productId in pizza }.sumOf { it.quantity } })
    }

    // ---- EET ----
    fun retryEetNow() = viewModelScope.launch {
        _busy.value = tr("Odesílám čekající tržby do EET…")
        val left = try { eet.sendPending() } finally { _busy.value = null }
        _messages.tryEmit(if (left == 0) tr("Všechny tržby jsou odeslané") else tr("Stále čeká %d tržeb, zkusím to znovu automaticky", left))
        if (left > 0) platform.scheduleEetRetry()
    }

    fun requeueEet(r: EetRecordEntity) = viewModelScope.launch {
        eet.requeue(r)
        eet.send(r.id)
    }

    fun testEet() = viewModelScope.launch {
        _busy.value = tr("Ověřuji spojení s EET…")
        val text = try { eet.testConnection() } finally { _busy.value = null }
        _messages.tryEmit(text)
    }

    fun importCertificate(bytes: ByteArray, password: String) = viewModelScope.launch {
        val result = runCatching { eet.importCertificate(bytes, password) }
        result.onSuccess { cert ->
            updateSettings { it.copy(eetCertPassword = password, eetEic = it.eetEic.ifBlank { cert.eic ?: "" }) }
            _messages.tryEmit(tr("Certifikát nahrán (%s, platí do %s)", cert.eic, java.text.DateFormat.getDateInstance().format(cert.validUntil)))
        }.onFailure { _messages.tryEmit(it.message ?: tr("Certifikát se nepodařilo nahrát")) }
    }

    // ---- Reports ----
    /**
     * The day close. Each bill belongs to the day it was opened (a parked bill or an order paid on a later day stays on
     * its own day), so the QR part of a day matches what the bank got for that day. Money that came today for bills of
     * earlier days is shown on its own line, not counted. Unpaid Parkoviště QR bills of the day are counted in
     * "Celkem za den", Parkoviště Hotově only shown.
     */
    suspend fun dailyReport(date: LocalDate): DailyReport {
        val zone = ZoneId.systemDefault()
        val from = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        // Everything opened, paid, cancelled or confirmed by the bank that day, and every open bill, read at one moment
        // from the database: a bill paid just now is never both a receipt and a waiting bill.
        val touched = salesDao.openOrderList() + salesDao.touching(from, to) + salesDao.cancelledBetween(from, to) +
            bankDao.confirmedBetween(from, to).map { SaleWithItems(it, emptyList()) }
        // The paid state of a bill wins over the open one, the full one over the one without items.
        val bills = books(touched.sortedByDescending { (if (it.sale.isPaid) 2 else 0) + if (it.items.isNotEmpty()) 1 else 0 })
        val waitingAll = bankDao.waitingSales()
        val dueBefore = System.currentTimeMillis() - settings.value.transferDueDays * 86_400_000L
        val owed = cz.flos.core.TransferSummary(
            openCount = waitingAll.size,
            open = waitingAll.sumOf { it.transferMissing },
            overdueCount = waitingAll.count { it.createdAt < dueBefore },
            overdue = waitingAll.filter { it.createdAt < dueBefore }.sumOf { it.transferMissing },
        )
        return cz.flos.core.Books.day(date, from, to, bills, owed).copy(
            shifts = shiftSpans().filter { it.from < to && (it.to ?: Long.MAX_VALUE) >= from }.sortedBy { it.from }.map { sp ->
                fun t(ms: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone)
                cz.flos.core.DayShift(t(sp.from), sp.to?.let(::t), sp.counted, sp.expected)
            },
        )
    }

    /** Opens the e-mail app with a report as plain text, ready to send. */
    fun emailReport(subject: String, blocks: List<ReceiptBlock>) {
        val text = cz.flos.core.ReceiptLayout.toPlainText(blocks, 48)
        fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8").replace("+", "%20")
        if (!platform.openUrl("mailto:?subject=" + enc(subject) + "&body=" + enc(text))) _messages.tryEmit(tr("E-mail se nepodařilo otevřít"))
    }

    fun emailReport(report: DailyReport) {
        val s = settings.value
        emailReport("Denní uzávěrka ${report.date.dayOfMonth}.${report.date.monthValue}.${report.date.year}", report.layout(s.business, 48))
    }

    fun emailShiftReport(r: cz.flos.core.ShiftReport) =
        emailReport("Přehled prodeje " + r.from.toLocalDate(), r.layout(settings.value.business, 48))

    fun printReport(report: DailyReport) {
        val s = settings.value
        printBlocks(report.layout(s.business, s.paperWidth.chars), tr("Uzávěrka vytištěna"))
    }

    fun testPrint() {
        val s = settings.value
        val blocks = buildList {
            add(ReceiptBlock.Line(s.businessName, Align.CENTER, bold = true, large = true))
            add(ReceiptBlock.Line(tr("Zkušební tisk Flos"), Align.CENTER))
            add(ReceiptBlock.Line("Příliš žluťoučký kůň úpěl ďábelské ódy"))
            add(ReceiptBlock.Separator)
            qrFor(10000, "1", tr("Test Flos"))?.let { add(ReceiptBlock.Qr(it.toSpayd())) }
            add(ReceiptBlock.Feed(3))
        }
        printBlocks(blocks, tr("Zkušební tisk odeslán"))
    }

    /**
     * A print that would start by itself (after a payment, a saved order, an accepted web order…): with
     * "Před každým tiskem se zeptat" on, it waits for the person's answer; [onSkip] runs when they say no
     * (e.g. the cash drawer still opens). Prints started with a print button go straight to the printer.
     */
    private fun askToPrint(label: String, onSkip: () -> Unit = {}, onBack: (() -> Unit)? = null, job: () -> Unit) {
        if (!settings.value.askBeforePrint) { job(); return }
        synchronized(pendingPrints) { pendingPrints += PendingPrint(label, job, onSkip, onBack); showPending() }
    }

    private fun showPending() {
        _printQuestion.value = pendingPrints.map { it.label }
        _printBack.value = pendingPrints.any { it.back != null }
    }

    /** "Zpět": nothing prints and the bill just parked opens in the cart again. Other documents keep waiting for their answer. */
    fun printGoBack() {
        val last = synchronized(pendingPrints) {
            pendingPrints.lastOrNull { it.back != null }?.also { pendingPrints -= it; showPending() }
        } ?: return
        last.back?.invoke()
    }

    fun answerPrint(print: Boolean) {
        val jobs = synchronized(pendingPrints) { pendingPrints.toList().also { pendingPrints.clear(); showPending() } }
        jobs.forEach { if (print) it.job() else it.skip() }
    }

    /** Opens the Bluetooth link to the main printer early, when a screen that prints is opened. */
    fun warmUpPrinter() {
        val s = settings.value
        if (printer.isConfigured(s)) platform.warmUpPrinter(s.printerType, s.printerAddress)
    }

    /** What the main printer is printing now: one key per document ("sale:12", "order:5", "prebill"); a button shows it as busy. */
    private val _printing = MutableStateFlow<Set<String>>(emptySet())
    val printing: StateFlow<Set<String>> = _printing.asStateFlow()

    /**
     * Prints on the main printer. The same document (same [key], or the same content without a key) is not
     * sent again while it is still printing: a second tap on a slow printer used to print it twice. Once it
     * is done it can be printed again.
     */
    private fun printBlocks(blocks: List<ReceiptBlock>, okMessage: String, drawer: Boolean = false, key: String? = null) {
        val s = settings.value
        val bytes = EscPosEncoder(s.paperWidth, s.charset, nativeQr = s.printerNativeQr).encode(blocks, openDrawer = drawer)
        val id = key ?: ("job:" + bytes.contentHashCode())
        while (true) {
            val now = _printing.value
            if (id in now) { _messages.tryEmit(tr("Tisk už probíhá…")); return }
            if (_printing.compareAndSet(now, now + id)) break
        }
        viewModelScope.launch {
            try {
                runCatching { printer.print(s, bytes) }
                    .onSuccess { _messages.tryEmit(okMessage) }
                    .onFailure { _messages.tryEmit(tr("Tisk se nezdařil: %s", it.message)) }
            } finally { _printing.update { it - id } }
        }
    }

    fun notify(text: String) { _messages.tryEmit(text) }

    /** Opens the cash drawer connected to the receipt printer. */
    fun openDrawer() {
        val s = settings.value
        viewModelScope.launch {
            val bytes = EscPosEncoder(s.paperWidth, s.charset).encode(emptyList(), cut = false, openDrawer = true)
            runCatching { printer.print(s, bytes) }
                .onFailure { _messages.tryEmit(tr("Tisk se nezdařil: %s", it.message)) }
        }
    }

    // ---- Cash drawer and shifts ----
    /**
     * One shift. [from] is when it was opened; [parkedFrom] is the previous shift's close, and everything after it belongs
     * to this shift (money that came while the cash box was closed too). Null = a calendar period, not a shift.
     */
    data class ShiftSpan(val from: Long, val to: Long?, val counted: Long? = null, val expected: Long? = null, val cashier: String = "", val parkedFrom: Long? = null)

    /** All shifts, newest first, for "Uzávěrky směn". One runs only after someone opened the cash box. */
    suspend fun shiftSpans(): List<ShiftSpan> = withContext(Dispatchers.IO) {
        val closes = cashDao.allCloses()
        cz.flos.core.Books.spans(closes.map { it.at }, cashDao.openings()) { a, b -> salesDao.firstPaid(a, b) }.map { sp ->
            val c = sp.close?.let { closes[it] }
            ShiftSpan(sp.from, sp.to, c?.amount, c?.expected, c?.cashier.orEmpty(), parkedFrom = sp.countFrom - 1)
        }.reversed()
    }

    /** The closing report of one shift, or of a calendar period: by document type, payment method, items and category. */
    suspend fun shiftReport(span: ShiftSpan): cz.flos.core.ShiftReport = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        val to = span.to ?: System.currentTimeMillis()
        val from = span.parkedFrom?.plus(1) ?: span.from
        // Open bills are read first and paid ones win, so a bill paid at this very moment is in the report exactly once.
        val open = salesDao.openOrderList()
        val bills = books(salesDao.touching(from, to + 1) + open)
        fun time(t: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(t), zone)
        // Cash in / out of the period, and the cash box opening (change money) and closing (counted).
        val moves = cashDao.between(from, to + 1)
        val cashMoves = moves.filter { it.cashKind != CashKind.CLOSE }
            .map { cz.flos.core.ShiftCashMove(time(it.at), it.cashKind.label, if (it.cashKind == CashKind.OUT) -it.amount else it.amount, it.note) }
        val floats = moves.filter { it.cashKind == CashKind.FLOAT }
        val float = if (span.parkedFrom != null) floats.takeIf { it.isNotEmpty() }?.sumOf { it.amount } else floats.firstOrNull()?.amount
        val close = moves.lastOrNull { it.cashKind == CashKind.CLOSE }
        val cash = cz.flos.core.ShiftCash(time(floats.firstOrNull()?.at ?: span.from), float, close?.let { time(it.at) }, close?.amount, close?.expected)
        if (span.parkedFrom != null) cz.flos.core.Books.shift(time(span.from), span.to?.let(::time), from, to, bills, cashMoves, cash)
        else cz.flos.core.Books.period(time(span.from), span.to?.let(::time), from, to, bills, cashMoves, cash)
    }

    /** Bills as the closing calculation (core Books) needs them; cancelled orders without a receipt are left out. */
    private suspend fun books(list: List<SaleWithItems>): List<cz.flos.core.BookBill> = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        val all = catalog.allProducts().associateBy { it.id }
        val cats = catalog.allCategories().associateBy { it.id }
        val pizza = pizzaCategoryNames(cats.values.map { it.name })
        list.distinctBy { it.sale.id }.filter { it.sale.saleStatus != SaleStatus.VOID }.map { sw ->
            val s = sw.sale
            val cart = sw.toCart()
            fun category(productId: Long) = all[productId]?.categoryId?.let { cats[it]?.name }.orEmpty()
            val cash = s.isPaid && !s.isMixed && (s.paymentMethod ?: PaymentMethod.CASH) == PaymentMethod.CASH
            cz.flos.core.BookBill(
                id = s.id,
                sale = cz.flos.core.ShiftSale(
                    total = if (s.isPaid) s.received else s.total, payment = s.paymentMethod ?: PaymentMethod.CASH,
                    parts = if (s.isMixed) s.parts else emptyList(), cancelled = s.cancelled,
                    at = LocalDateTime.ofInstant(Instant.ofEpochMilli(s.createdAt), zone), refund = s.isRefund,
                    cashier = s.cashier, service = s.serviceType.orEmpty(),
                    items = cart.items.zip(cart.lineTotals).map { (i, amount) -> cz.flos.core.ShiftItem(i.name, i.quantity, amount, i.vatRate, category(i.productId)) },
                ),
                openedAt = s.dayAt, paidAt = if (s.isPaid) s.createdAt else null, cancelledAt = s.cancelledAt,
                parking = if (s.isParked || s.isParkedPart) s.parkingKind else null, part = s.isParkedPart, tip = s.tip,
                cash = if (s.isMixed) s.cashPart else if (cash) s.received else 0L, cashTip = if (cash) s.tip else 0L,
                vat = cart.vatBreakdown(), pizzas = Qty.norm(cart.items.filter { category(it.productId) in pizza }.sumOf { it.quantity }),
                bank = if (s.isPaid && s.transferStatus != null) cz.flos.core.BookBank(s.transferDue, s.transferMissing,
                    s.transferStatus == TransferStatus.CONFIRMED, s.bankConfirmedAt) else null,
            )
        }
    }

    fun printShiftReport(r: cz.flos.core.ShiftReport) {
        val s = settings.value
        printBlocks(r.layout(s.business, s.paperWidth.chars), tr("Uzávěrka vytištěna"))
    }

    /** "Otevřít směnu": the change money put in the drawer at the start. */
    fun openShift(float: Long) = cashMovement(CashKind.FLOAT, float, tr("Otevření směny"))

    // ---- Staff rota (Rozpis směn) ----
    val schedule: StateFlow<cz.flos.core.StaffSchedule> = settings.map { cz.flos.core.StaffSchedule.parse(it.staffScheduleJson) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, cz.flos.core.StaffSchedule.parse(settings.value.staffScheduleJson))

    private fun saveSchedule(next: cz.flos.core.StaffSchedule) =
        updateSettings { it.copy(staffScheduleJson = cz.flos.core.StaffSchedule.encode(next.pruned(LocalDate.now()))) }

    fun setStaffShift(day: LocalDate, staff: String, from: String, to: String, note: String = "") {
        if (!allow(cz.flos.core.Permission.SETTINGS)) return
        saveSchedule(schedule.value.set(day, staff, from, to, note, System.currentTimeMillis()))
    }

    fun markScheduleShared(monday: LocalDate) = saveSchedule(schedule.value.markShared(monday, System.currentTimeMillis()))

    /** People on the rota: everyone who serves plus names already used in the rota. */
    fun rotaNames(): List<String> = (waiterNames() + schedule.value.shifts.map { it.staff }).filter { it.isNotBlank() }.distinct()

    fun cashMovement(kind: CashKind, amount: Long, note: String) = viewModelScope.launch {
        if (!allow(cz.flos.core.Permission.CASH_MOVES)) return@launch
        // A shift can be opened with an empty drawer; the other moves need an amount.
        if (amount < 0 || amount == 0L && kind != CashKind.FLOAT) return@launch
        // Two quick taps on "Otevřít" open one shift only.
        if (kind == CashKind.FLOAT) openLock.withLock { if (readCashState().isOpen) return@launch else insertMove(kind, amount, note) }
        else insertMove(kind, amount, note)
        if (settings.value.openDrawer) openDrawer()
        _messages.tryEmit(tr("%s: %s", tr(kind.label), Money.format(amount)))
    }

    private val openLock = kotlinx.coroutines.sync.Mutex()

    private suspend fun insertMove(kind: CashKind, amount: Long, note: String) {
        cashDao.insert(CashMovementEntity(at = System.currentTimeMillis(), kind = kind.name, amount = amount, note = note.trim(),
            cashier = settings.value.cashier))
    }

    /** The cash box read straight from the database, so a sale paid a moment ago is always in it. */
    private suspend fun readCashState(): CashState {
        val close = cashDao.closes(1).first().firstOrNull()
        val since = close?.at ?: 0L
        return CashState.of(close, cashDao.since(since).first(), salesDao.cashReceivedSince(since).first(), salesDao.cashRefundedSince(since).first())
    }

    /**
     * Closes the shift: stores the counted cash next to the expected amount and prints a shift report. The cash box then
     * stays closed until someone opens it; [leaveFloat] is only remembered and offered as the change money of that opening.
     */
    fun closeShift(counted: Long, leaveFloat: Long) = viewModelScope.launch {
        if (!allow(cz.flos.core.Permission.CLOSE_SHIFT)) return@launch
        val s = settings.value
        val state = readCashState()
        val now = System.currentTimeMillis()
        // The shift that ends now, from its start (or the last close) to now.
        val running = shiftSpans().firstOrNull { it.to == null }
        val shiftSummary = shiftReport(ShiftSpan(running?.from ?: salesDao.firstPaid(state.since + 1, now) ?: now, now, parkedFrom = state.since))
        cashDao.insert(CashMovementEntity(at = now, kind = CashKind.CLOSE.name, amount = counted, cashier = s.cashier, expected = state.expected,
            note = if (leaveFloat > 0) CashMovementEntity.LEFT + leaveFloat else ""))
        val zone = ZoneId.systemDefault()
        val fmt = java.time.format.DateTimeFormatter.ofPattern("d.M.yyyy HH:mm")
        val layout = ReceiptLayout(s.paperWidth.chars)
        fun row(label: String, amount: Long) = ReceiptBlock.Line(layout.twoCol(label, Money.format(amount)))
        val blocks = buildList {
            add(ReceiptBlock.Line(s.businessName, Align.CENTER, bold = true))
            add(ReceiptBlock.Line("UZAVŘENÍ SMĚNY", Align.CENTER, bold = true, large = true))
            if (state.since > 0) add(ReceiptBlock.Line("Od: " + fmt.format(Instant.ofEpochMilli(state.since).atZone(zone))))
            add(ReceiptBlock.Line("Do: " + fmt.format(Instant.ofEpochMilli(now).atZone(zone))))
            if (s.cashier.isNotBlank()) add(ReceiptBlock.Line("Pokladník: ${s.cashier}"))
            add(ReceiptBlock.Separator)
            add(row("Počáteční stav", state.float))
            add(row("Hotovostní tržby", state.sales))
            add(row("Storna v hotovosti", -state.refunds))
            add(row("Vklady", state.cashIn))
            add(row("Výběry", -state.cashOut))
            add(ReceiptBlock.Separator)
            add(row("Očekáváno", state.expected))
            add(row("Spočítáno", counted))
            add(row("Rozdíl", counted - state.expected))
            if (leaveFloat > 0) add(row("Ponecháno na další směnu", leaveFloat))
            // What the shift sold: payment methods (QR too), both parkings, items with their pieces, categories.
            addAll(shiftSummary.closeBlocks(layout))
            // Bills parked before this shift and still unpaid, as the close showed them before (for checking only).
            val allParked = parkedWaiting(0, null)
            if (allParked.sumOf { it.count } != shiftSummary.parked.sumOf { it.count }) {
                add(ReceiptBlock.Separator)
                add(ReceiptBlock.Line("Na parkovištích celkem (všechny dny)", bold = true))
                allParked.forEach { add(ReceiptBlock.Line(layout.twoCol("${it.title} (${it.count})", Money.format(it.total)))) }
            }
            add(ReceiptBlock.Feed(3))
        }
        askToPrint(tr("Uzávěrka směny"), onSkip = { _messages.tryEmit(tr("Směna uzavřena")) }) { printBlocks(blocks, tr("Směna uzavřena")) }
    }

    /** Looks up a product by its barcode and adds it to the cart. Returns false when no product has that code. */
    suspend fun addByBarcode(code: String): Boolean {
        salesDao.productByBarcode(code.trim())?.let { addToCart(it); return true }
        // A label from the shop scale: product code + weight or price inside the EAN.
        val label = cz.flos.core.ScaleBarcode.parse(code, settings.value.scale) ?: return false
        val p = cz.flos.core.ScaleBarcode.pluCandidates(label).firstNotNullOfOrNull { salesDao.productByBarcode(it) } ?: return false
        val (unit, auto) = priced(p)
        val qty = cz.flos.core.ScaleBarcode.quantity(label, p.price)
        if (qty < Qty.MIN) return false
        _cart.update { it.add(p.id, p.name, unit, p.vatRate, qty, auto) }
        return true
    }

    // ---- Catalogue ----
    // Every change made here is marked, so the back office gets it with the next sync (the later change wins).
    private fun ProductEntity.edited() = copy(dirty = true, updatedAt = System.currentTimeMillis())
    private fun CategoryEntity.edited() = copy(dirty = true, updatedAt = System.currentTimeMillis())

    fun saveProduct(p: ProductEntity) = viewModelScope.launch { if (allow(cz.flos.core.Permission.PRODUCTS)) catalog.upsertProduct(p.edited()) }
    fun deleteProduct(p: ProductEntity) = viewModelScope.launch {
        if (!allow(cz.flos.core.Permission.PRODUCTS)) return@launch
        val current = catalog.allProducts().firstOrNull { it.id == p.id } ?: p
        catalog.upsertProduct(current.copy(active = false).edited())
    }
    fun saveCategory(c: CategoryEntity) = viewModelScope.launch { if (allow(cz.flos.core.Permission.PRODUCTS)) catalog.upsertCategory(c.edited()) }

    // ---- Website customers who agreed to offers ----
    suspend fun webCustomers(sort: String): Result<List<cz.flos.core.backoffice.BoWebCustomer>> =
        withContext(Dispatchers.IO) { runCatching { boClient().webCustomers(sort) } }

    suspend fun deleteWebCustomer(id: Long): Boolean {
        if (!allow(cz.flos.core.Permission.SETTINGS)) return false
        return withContext(Dispatchers.IO) { runCatching { boClient().deleteWebCustomer(id) }.getOrDefault(false) }
    }

    /** The category chips in a new order (dragged on the sale screen); kept and sent to the back office as the sort order. */
    fun reorderCategories(ordered: List<CategoryEntity>) = viewModelScope.launch {
        if (!allow(cz.flos.core.Permission.PRODUCTS)) return@launch
        ordered.forEachIndexed { i, c -> if (c.sortOrder != i) catalog.upsertCategory(c.copy(sortOrder = i).edited()) }
    }
    fun deleteCategory(c: CategoryEntity) = viewModelScope.launch {
        if (!allow(cz.flos.core.Permission.PRODUCTS)) return@launch
        catalog.clearCategory(c.id)
        catalog.deleteCategory(c.id)
        c.remoteId?.let { id -> flos.settings.update { s -> s.copy(boDeletedCategories = (s.boDeletedCategories.split(',').filter { it.isNotBlank() } + id.toString()).joinToString(",")) } }
    }

    /** What is going on at this till, for the back office to show (Pokročilé nastavení → Přehled pokladny v back office). */
    // Reads the database directly: this runs from init, before the properties further down exist.
    private suspend fun tillSnapshot(): cz.flos.core.backoffice.BoTillSnapshot {
        val max = cz.flos.core.backoffice.BoTillSnapshot.MAX_LIST
        val cash = readCashState()
        val moves = cashDao.since(cash.since).first()
        return cz.flos.core.backoffice.BoTillSnapshot(
            takenAt = System.currentTimeMillis(),
            openOrders = salesDao.openOrders().first().take(max).map { o ->
                cz.flos.core.backoffice.BoOpenOrder(o.sale.orderNumber, o.sale.tableName,
                    // A parked bill has no order number: its P number goes first in the note.
                    o.sale.parkedLabel?.let { p -> listOf("Zaparkovaný účet $p", o.sale.note).filter { it.isNotBlank() }.joinToString(" · ") } ?: o.sale.note,
                    o.sale.openedAt ?: o.sale.createdAt, o.toCart().total,
                    o.sale.cashier, o.sale.serviceType, o.sale.kitchenReadyAt != null,
                    o.items.map { cz.flos.core.backoffice.BoOrderLine(it.name, it.quantity, it.unitPrice, it.discountPercent) })
            },
            cash = cz.flos.core.backoffice.BoCashState(cash.since, cash.float, cash.sales, cash.refunds, cash.cashIn, cash.cashOut, cash.expected),
            shiftCloses = cashDao.closes(30).first().map { cz.flos.core.backoffice.BoShiftClose(it.at, it.amount, it.expected, it.cashier) },
            cashMoves = moves.takeLast(max).map { cz.flos.core.backoffice.BoCashMove(it.at, it.kind, it.amount, it.note, it.cashier) },
            customers = customerDao.all().first().take(cz.flos.core.backoffice.BoTillSnapshot.MAX_CUSTOMERS).map {
                cz.flos.core.backoffice.BoCustomer(it.name, it.phone, it.email, it.points, it.discountPercent, it.birthday, it.note, it.cardCode)
            },
            reservations = flos.database.reservations().from(System.currentTimeMillis() - 86_400_000L).first().take(max).map {
                cz.flos.core.backoffice.BoReservation(it.at, it.name, it.phone, it.guests, it.minutes, it.tableName, it.note, it.status)
            },
            documents = flos.database.documents().all().first().take(max).map {
                cz.flos.core.backoffice.BoDocument(it.kind, it.number, it.createdAt, it.customerName, it.total, it.status, it.dueDay, it.note)
            },
            audit = flos.database.notes().of(cz.flos.pos.data.NoteTarget.AUDIT.name, null).first().take(max).map { cz.flos.core.backoffice.BoAuditEntry(it.createdAt, it.text, it.author) },
            eetWaiting = eetDao.open().first().size,
        )
    }

    /** The photo of a product from the back office, when it is downloaded. */
    fun productImage(ref: String?): ByteArray? = flos.backOffice.imageBytes(ref)

    /** Marks everything made on this till before it was paired, so it is sent to the back office once. */
    fun uploadLocalCatalog() = viewModelScope.launch {
        if (!allow(cz.flos.core.Permission.PRODUCTS)) return@launch
        val now = System.currentTimeMillis()
        catalog.markLocalCategoriesForUpload(now)
        catalog.markLocalProductsForUpload(now)
        syncBackOffice(silent = false)
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) = flos.settings.update(transform)

    // ---- Quotations, pro forma invoices, customer orders ----
    private val documentDao = flos.database.documents()
    val documents = documentDao.all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Saves the cart as a quotation, pro forma invoice or customer order and empties the cart.
     * Nothing is stored as a sale and nothing goes to EET.
     */
    fun saveDocument(kind: DocumentKind, note: String, due: LocalDate?, print: Boolean) {
        val cart = _cart.value
        if (cart.isEmpty() || !allow(cz.flos.core.Permission.DOCUMENTS)) return
        val customer = _customer.value
        clearCart()
        viewModelScope.launch {
            val now = LocalDateTime.now()
            val number = cz.flos.core.DocumentNumbers.next(kind, now.year, documentDao.numbers(kind.name))
            val doc = cz.flos.pos.data.DocumentEntity(
                kind = kind.name, number = number, createdAt = nowMillis(now), customerId = customer?.id, customerName = customer?.name.orEmpty(),
                items = cz.flos.core.CartText.encode(cart), total = cart.total, note = note.trim(), dueDay = due?.toEpochDay(), cashier = settings.value.cashier,
            )
            val id = documentDao.upsert(doc)
            _messages.tryEmit(tr("Doklad %s uložen", number))
            if (print) printDocument(doc.copy(id = id))
        }
    }

    fun documentReceipt(d: cz.flos.pos.data.DocumentEntity): Receipt {
        val s = settings.value
        val created = LocalDateTime.ofInstant(Instant.ofEpochMilli(d.createdAt), ZoneId.systemDefault())
        val qr = if (d.docKind == DocumentKind.PROFORMA) qrFor(d.total, cz.flos.core.DocumentNumbers.variableSymbol(d.number), "${s.businessName} ${d.number}") else null
        val note = listOf(d.customerName.takeIf { it.isNotBlank() }?.let { "Zákazník: $it" }, d.note.takeIf { it.isNotBlank() }).filterNotNull().joinToString(" · ")
        return Receipt(d.number, created, d.cashier, d.cart(), PaymentMethod.QR_TRANSFER, qr = qr, note = note, kind = d.docKind, validUntil = d.due)
    }

    fun documentPreview(d: cz.flos.pos.data.DocumentEntity): String {
        val s = settings.value
        return ReceiptLayout.toPlainText(ReceiptLayout(s.paperWidth.chars).layout(s.business, documentReceipt(d)), s.paperWidth.chars)
    }

    fun printDocument(d: cz.flos.pos.data.DocumentEntity) {
        val s = settings.value
        printBlocks(ReceiptLayout(s.paperWidth.chars).layout(s.business, documentReceipt(d)), tr("Doklad %s vytištěn", d.number))
    }

    /** Puts the document's items into the cart to be sold, and marks the document as done. */
    fun sellDocument(d: cz.flos.pos.data.DocumentEntity) {
        setCartAside()
        clearCart()
        _cart.value = d.cart()
        d.customerId?.let { id -> viewModelScope.launch { _customer.value = customerDao.get(id) } }
        viewModelScope.launch { documentDao.setStatus(d.id, cz.flos.pos.data.DocStatus.DONE.name) }
        _messages.tryEmit(tr("Položky dokladu %s jsou v košíku", d.number))
    }

    /** Puts the items into the cart without closing the document (to make a new version). */
    fun copyDocument(d: cz.flos.pos.data.DocumentEntity) {
        setCartAside()
        clearCart()
        _cart.value = d.cart()
        d.customerId?.let { id -> viewModelScope.launch { _customer.value = customerDao.get(id) } }
        _messages.tryEmit(tr("Položky dokladu %s jsou v košíku", d.number))
    }

    fun setDocumentStatus(d: cz.flos.pos.data.DocumentEntity, status: cz.flos.pos.data.DocStatus) =
        viewModelScope.launch { documentDao.setStatus(d.id, status.name) }

    fun deleteDocument(d: cz.flos.pos.data.DocumentEntity) = viewModelScope.launch { documentDao.delete(d.id) }

    // ---- Table reservations ----
    private val reservationDao = flos.database.reservations()
    /** Reservations from yesterday on. */
    val reservations = reservationDao.from(nowMillis(LocalDate.now().minusDays(1).atStartOfDay()))
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun saveReservation(r: cz.flos.pos.data.ReservationEntity) = viewModelScope.launch {
        reservationDao.upsert(if (r.createdAt == 0L) r.copy(createdAt = System.currentTimeMillis()) else r)
        _messages.tryEmit(tr("Rezervace %s uložena", r.name))
    }

    fun setReservationStatus(r: cz.flos.pos.data.ReservationEntity, status: cz.flos.pos.data.BookingStatus) =
        viewModelScope.launch { reservationDao.setStatus(r.id, status.name) }

    fun deleteReservation(r: cz.flos.pos.data.ReservationEntity) = viewModelScope.launch { reservationDao.delete(r.id) }

    /** Other reservations of the same table at the same time. */
    fun reservationClashes(r: cz.flos.pos.data.ReservationEntity): List<cz.flos.pos.data.ReservationEntity> {
        val all = reservations.value
        val ids = cz.flos.core.Bookings.conflicts(r.booking().copy(active = true), all.map { it.booking() }).map { it.id }.toSet()
        return all.filter { it.id in ids }
    }

    /** Guests arrived: the reservation is marked seated and a new bill starts for its table. */
    fun seatReservation(r: cz.flos.pos.data.ReservationEntity): Boolean {
        setReservationStatus(r, cz.flos.pos.data.BookingStatus.SEATED)
        val table = r.tableName ?: return false
        val open = openOrders.value.firstOrNull { it.sale.tableName == table }
        if (open != null) editOrder(open) else startTable(table)
        return true
    }

    // ---- Products: Excel import/export, bulk edit, labels ----
    /** All products (also hidden ones) as table rows, for Excel. */
    suspend fun productTable(): List<List<Any?>> {
        val cats = categories.value.associate { it.id to it.name }
        return cz.flos.core.ProductSheet.export(catalog.allProducts().sortedBy { it.name.lowercase() }.map { it.toRow(cats) })
    }

    private fun ProductEntity.toRow(cats: Map<Long, String>) = cz.flos.core.ProductRow(
        name, price, vatPercent, categoryId?.let { cats[it] }.orEmpty(), barcode.orEmpty(), active, options.orEmpty(), prices.orEmpty(),
    )

    suspend fun exportProducts(xlsx: Boolean): ByteArray {
        val table = productTable()
        return if (xlsx) cz.flos.core.Xlsx.write("Produkty", table) else cz.flos.core.Csv.write(table)
    }

    /** What importing [bytes] (xlsx or csv) would do; nothing is changed yet. */
    suspend fun previewImport(bytes: ByteArray): Pair<cz.flos.core.ImportPlan<Long>, List<String>> {
        val sheet = runCatching { cz.flos.core.ProductSheet.parse(cz.flos.core.Spreadsheet.read(bytes)) }
            .getOrElse { cz.flos.core.SheetResult(emptyList(), listOf(tr("Soubor se nepodařilo přečíst: %s", it.message ?: ""))) }
        val cats = categories.value.associate { it.id to it.name }
        val plan = cz.flos.core.ProductSheet.plan(catalog.allProducts().map { it.id to it.toRow(cats) }, sheet.rows)
        return plan to sheet.errors
    }

    /** Adds the new products and updates the changed ones; icons, order and back office links stay. */
    fun applyImport(plan: cz.flos.core.ImportPlan<Long>) = viewModelScope.launch {
        if (!allow(cz.flos.core.Permission.PRODUCTS)) return@launch
        val cats = categories.value.associateBy { cz.flos.core.Pricing.key(it.name) }.toMutableMap()
        suspend fun categoryId(name: String): Long? {
            if (name.isBlank()) return null
            cats[cz.flos.core.Pricing.key(name)]?.let { return it.id }
            val c = CategoryEntity(name = name.trim(), sortOrder = cats.size).edited()
            val id = catalog.upsertCategory(c)
            cats[cz.flos.core.Pricing.key(name)] = c.copy(id = id)
            return id
        }
        val existing = catalog.allProducts().associateBy { it.id }
        plan.added.forEach { r ->
            catalog.upsertProduct(ProductEntity(name = r.name, price = r.price, vatPercent = r.vatPercent, categoryId = categoryId(r.category), active = r.active,
                barcode = r.barcode.ifBlank { null }, options = r.options.ifBlank { null }, prices = r.prices.ifBlank { null }).edited())
        }
        plan.changed.forEach { (id, r) ->
            val p = existing[id] ?: return@forEach
            catalog.upsertProduct(p.copy(name = r.name, price = r.price, vatPercent = r.vatPercent, categoryId = categoryId(r.category), active = r.active,
                barcode = r.barcode.ifBlank { null }, options = r.options.ifBlank { null }, prices = r.prices.ifBlank { null }).edited())
        }
        _messages.tryEmit(tr("Import hotový: %d nových, %d změněných", plan.added.size, plan.changed.size))
    }

    /** All products, also the hidden ones, for bulk edit. */
    suspend fun allProducts(): List<ProductEntity> = catalog.allProducts()

    /** Applies [change] to the products with [ids]. */
    fun bulkEdit(ids: Set<Long>, label: String, change: (ProductEntity) -> ProductEntity) = viewModelScope.launch {
        if (!allow(cz.flos.core.Permission.PRODUCTS)) return@launch
        val list = catalog.allProducts().filter { it.id in ids }
        list.forEach { catalog.upsertProduct(change(it).edited()) }
        _messages.tryEmit(tr("%s: upraveno %d produktů", label, list.size))
    }

    /** Prints price labels on the receipt printer. */
    fun printLabels(products: List<ProductEntity>, copies: Int, unitNote: String, withShop: Boolean) {
        val s = settings.value
        val blocks = products.flatMap { p ->
            cz.flos.core.Labels.layout(cz.flos.core.PriceLabel(p.name, p.price, p.barcode, unitNote.trim(), if (withShop) s.businessName else ""), copies)
        }
        if (blocks.isNotEmpty()) printBlocks(blocks, tr("Vytištěno štítků: %d", products.size * copies.coerceIn(1, 100)))
    }

    // ---- Notes and documents ----
    private val noteDao = flos.database.notes()
    private val attachmentsDir get() = java.io.File(platform.dataDir, "attachments").apply { mkdirs() }

    fun notes(target: cz.flos.pos.data.NoteTarget, id: Long?): Flow<List<cz.flos.pos.data.NoteEntity>> = noteDao.of(target.name, id)
    val allNotes = noteDao.all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Storno, refunds and cancelled orders with who, when and why (Pokročilé nastavení → Důvod storna a záznam). */
    val auditLog = noteDao.of(cz.flos.pos.data.NoteTarget.AUDIT.name, null).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private suspend fun audit(what: String, reason: String) {
        if (!settings.value.on(cz.flos.pos.data.AdvFeature.STORNO_REASON)) return
        val text = what + (reason.trim().takeIf { it.isNotEmpty() }?.let { "\n" + tr("Důvod: %s", it) } ?: "")
        noteDao.upsert(cz.flos.pos.data.NoteEntity(target = cz.flos.pos.data.NoteTarget.AUDIT.name, text = text,
            createdAt = System.currentTimeMillis(), author = settings.value.cashier))
    }

    /** Saves a note; [file] is an attached document with the name to show. */
    fun addNote(target: cz.flos.pos.data.NoteTarget, id: Long?, text: String, file: Pair<String, ByteArray>?) = viewModelScope.launch {
        val stored = file?.let { (title, bytes) ->
            val name = "${System.currentTimeMillis()}-" + title.filter { it.isLetterOrDigit() || it in "._-" }.ifBlank { "soubor" }.take(60)
            val saved = runCatching { withContext(Dispatchers.IO) { java.io.File(attachmentsDir, name).writeBytes(bytes) } }.isSuccess
            if (!saved) { _messages.tryEmit(tr("Dokument se nepodařilo uložit")); return@launch }
            name
        }
        noteDao.upsert(cz.flos.pos.data.NoteEntity(target = target.name, targetId = id, text = text.trim(), createdAt = System.currentTimeMillis(),
            author = settings.value.cashier, fileName = stored, fileTitle = file?.first))
    }

    fun deleteNote(n: cz.flos.pos.data.NoteEntity) = viewModelScope.launch {
        n.fileName?.let { withContext(Dispatchers.IO) { java.io.File(attachmentsDir, it).delete() } }
        noteDao.delete(n.id)
    }

    suspend fun attachment(n: cz.flos.pos.data.NoteEntity): ByteArray? =
        n.fileName?.let { withContext(Dispatchers.IO) { java.io.File(attachmentsDir, it).takeIf { f -> f.exists() }?.readBytes() } }

    // ---- Messages to customers ----
    private fun baseValues(): Map<String, String> {
        val s = settings.value
        return mapOf("provozovna" to s.businessName, "telefon" to s.phone)
    }

    fun reservationMessage(r: cz.flos.pos.data.ReservationEntity, reminder: Boolean): String {
        val s = settings.value
        val at = r.start
        return cz.flos.core.Notify.fill(if (reminder) s.msgReminder else s.msgReservation, baseValues() + mapOf(
            "jmeno" to r.name, "datum" to at.toLocalDate().format(java.time.format.DateTimeFormatter.ofPattern("d.M.yyyy")),
            "cas" to at.format(java.time.format.DateTimeFormatter.ofPattern("H:mm")), "hoste" to r.guests.toString(), "stul" to r.tableName.orEmpty(),
        ))
    }

    /** Text for a quotation / pro forma / customer order; a ready customer order gets the "ready for pick-up" text. */
    fun documentMessage(d: cz.flos.pos.data.DocumentEntity, ready: Boolean = false): String {
        val s = settings.value
        val account = s.iban?.let { cz.flos.core.CzechBankAccount.fromIban(it)?.toString() ?: it }.orEmpty()
        val title = kindLabelCs(d.docKind) + " " + d.number
        return cz.flos.core.Notify.fill(if (ready) s.msgOrderReady else s.msgDocument, baseValues() + mapOf(
            "jmeno" to d.customerName, "cislo" to if (ready) d.number else title, "castka" to Money.format(d.total),
            "ucet" to account, "vs" to cz.flos.core.DocumentNumbers.variableSymbol(d.number),
            "datum" to d.due?.format(java.time.format.DateTimeFormatter.ofPattern("d.M.yyyy")).orEmpty(),
        ))
    }

    private fun kindLabelCs(k: DocumentKind) = when (k) {
        DocumentKind.QUOTE -> "cenovou nabídku"
        DocumentKind.PROFORMA -> "zálohovou fakturu"
        DocumentKind.SALES_ORDER -> "objednávku"
        else -> "doklad"
    }

    suspend fun customerContact(id: Long?): cz.flos.pos.data.CustomerEntity? = id?.let { customerDao.get(it) }

    /**
     * Opens WhatsApp, SMS or e-mail with [text] ready to send. Returns false when there is no valid
     * number or address, or no app can open it (the caller then offers to copy the text).
     */
    fun sendMessage(channel: String, contact: String, text: String, subject: String = settings.value.businessName): Boolean {
        val url = when (channel) {
            "whatsapp" -> cz.flos.core.Notify.whatsapp(contact, text)
            "sms" -> cz.flos.core.Notify.sms(contact, text)
            else -> cz.flos.core.Notify.email(contact, subject, text)
        }
        if (url == null) { _messages.tryEmit(tr("Chybí platné telefonní číslo nebo e-mail")); return false }
        return platform.openUrl(url)
    }

    // ---- QR menu ----
    fun menuData(): cz.flos.core.MenuData {
        val s = settings.value
        val prods = products.value.filter { it.active }
        val byCat = prods.groupBy { it.categoryId }
        val cats = categories.value.map { c -> cz.flos.core.MenuCategory(c.name, byCat[c.id].orEmpty().map { it.menuItem() }) } +
            listOfNotNull(byCat[null]?.let { cz.flos.core.MenuCategory("Ostatní", it.map { p -> p.menuItem() }) })
        return cz.flos.core.MenuData(s.businessName, listOf(s.address1, s.address2).filter { it.isNotBlank() }.joinToString(", "),
            s.business.contacts, s.openingHours, cats, s.menuNote, ordering = s.on(cz.flos.pos.data.AdvFeature.QR_ORDERING),
            webOrdering = s.on(cz.flos.pos.data.AdvFeature.WEB_ORDERING),
            reservations = if (s.on(cz.flos.pos.data.AdvFeature.WEB_RESERVATIONS)) reservationRules(s) else null,
            deliveryFee = s.webDeliveryFee.coerceIn(0, 1000).toLong(), minOrder = s.webMinOrder.coerceIn(0, 100_000).toLong(),
            deliveryArea = s.webDeliveryArea.trim())
    }

    private fun ProductEntity.menuItem(): cz.flos.core.MenuItem {
        val note = options.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" · ")
        // With QR ordering on, guests can order the product: its id and the variants and extras the till offers.
        val photo = image.orEmpty()
        if (!settings.value.on(cz.flos.pos.data.AdvFeature.QR_ORDERING) || openPrice) return cz.flos.core.MenuItem(name, price, note, image = photo)
        return cz.flos.core.MenuItem(name, price, note, id = id, options = cz.flos.core.ProductOptions.format(optionGroupsFor(this)), image = photo)
    }

    /** The menu as a file for the owner's own web: without the photos, which live on the back office. */
    fun menuHtml(): ByteArray = menuData().let { d ->
        d.copy(categories = d.categories.map { c -> c.copy(items = c.items.map { it.copy(image = "") }) })
    }.let { cz.flos.core.MenuPage.html(it).toByteArray(Charsets.UTF_8) }

    /** Publishes the menu on the back office; the link is kept in Settings. */
    fun publishMenu() = viewModelScope.launch {
        val s = settings.value
        if (!s.paired) { _messages.tryEmit(tr("Pro zveřejnění spárujte pokladnu s back office, nebo menu uložte a nahrajte na svůj web.")); return@launch }
        _busy.value = tr("Zveřejňuji menu…")
        try {
            runCatching { withContext(Dispatchers.IO) { cz.flos.core.backoffice.BackOfficeClient(s.boUrl, s.boToken).publishMenu(menuData()) } }
                .onSuccess { url -> flos.settings.update { it.copy(menuUrl = url) }; _messages.tryEmit(tr("Menu je zveřejněné: %s", url)) }
                .onFailure { _messages.tryEmit(tr("Zveřejnění se nezdařilo: %s", it.message ?: it.javaClass.simpleName)) }
        } finally { _busy.value = null }
    }

    fun printMenuPoster(copies: Int) {
        val s = settings.value
        if (s.menuUrl.isBlank()) return
        printBlocks((1..copies.coerceIn(1, 50)).flatMap { cz.flos.core.MenuPage.poster(s.businessName, s.menuUrl) }, tr("QR menu vytištěno"))
    }

    // ---- Waiters ----
    /** Everyone who can serve: back office staff, names from Settings, and whoever has open bills. */
    fun waiterNames(): List<String> {
        val s = settings.value
        val staff = cz.flos.core.backoffice.BackOfficeClient.staffFromJson(s.boStaff).map { it.name }
        return cz.flos.core.Waiters.names(staff + listOf(s.cashier), s.waiters, openOrders.value.map { it.sale.cashier })
    }

    fun setWaiterAway(name: String, away: Boolean) = flos.settings.update { it.copy(waitersAway = cz.flos.core.Waiters.setAway(it.waitersAway, name, away)) }

    /** Gives an open bill to another waiter. */
    fun handOver(sw: SaleWithItems, to: String) = viewModelScope.launch {
        salesDao.update(sw.sale.copy(cashier = to))
        _messages.tryEmit(tr("Účet předán: %s", to))
    }

    /** Gives all open bills of [from] to [to], e.g. when a waiter ends their shift. */
    fun handOverAll(from: String, to: String) = viewModelScope.launch {
        val bills = openOrders.value.filter { it.sale.cashier == from }
        bills.forEach { salesDao.update(it.sale.copy(cashier = to)) }
        _messages.tryEmit(tr("%d účtů předáno: %s", bills.size, to))
    }

    private suspend fun seedDemoData() {
        val drinks = catalog.upsertCategory(CategoryEntity(name = "Nápoje", color = 0xFF6C5CE7L, sortOrder = 0, icon = "cafe"))
        val food = catalog.upsertCategory(CategoryEntity(name = "Jídlo", color = 0xFFFF6B5AL, sortOrder = 1, icon = "meal"))
        val bakery = catalog.upsertCategory(CategoryEntity(name = "Pečivo", color = 0xFFF7B731L, sortOrder = 2, icon = "bakery"))
        listOf(
            ProductEntity(name = "Espresso", price = 5900, vatPercent = 12, categoryId = drinks, icon = "coffee"),
            ProductEntity(name = "Cappuccino", price = 7500, vatPercent = 12, categoryId = drinks, icon = "cafe"),
            ProductEntity(name = "Čaj", price = 5500, vatPercent = 12, categoryId = drinks, icon = "tea"),
            ProductEntity(name = "Pivo 0,5 l", price = 5900, vatPercent = 21, categoryId = drinks, icon = "beer"),
            ProductEntity(name = "Pizza Margherita", price = 18900, vatPercent = 12, categoryId = food, icon = "pizza"),
            ProductEntity(name = "Burger", price = 21900, vatPercent = 12, categoryId = food, icon = "burger"),
            ProductEntity(name = "Croissant", price = 4500, vatPercent = 12, categoryId = bakery, icon = "bakery"),
            ProductEntity(name = "Dort", price = 8900, vatPercent = 12, categoryId = bakery, icon = "cake"),
        ).forEach { catalog.upsertProduct(it) }
    }
}

/** Keys of documents being printed (see [PosViewModel.printing]). */
const val PRE_BILL_KEY = "prebill"
fun salePrintKey(id: Long) = "sale:$id"
fun orderPrintKey(id: Long) = "order:$id"
