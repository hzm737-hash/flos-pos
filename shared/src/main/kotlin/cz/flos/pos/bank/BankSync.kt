package cz.flos.pos.bank

import cz.flos.core.bank.BankEmailParser
import cz.flos.core.bank.CsobBc
import cz.flos.core.bank.CsobCertificate
import cz.flos.core.bank.ExpectedPayment
import cz.flos.core.bank.FioApi
import cz.flos.core.bank.ImapAccount
import cz.flos.core.bank.ImapClient
import cz.flos.core.bank.IncomingPayment
import cz.flos.core.bank.MatchResult
import cz.flos.core.bank.Mime
import cz.flos.core.bank.PaymentMatcher
import cz.flos.core.bank.StatementParser
import cz.flos.pos.data.AppSettings
import cz.flos.pos.data.BankDao
import cz.flos.pos.data.BankPaymentEntity
import cz.flos.pos.data.BankPaymentStatus
import cz.flos.pos.data.BankSource
import cz.flos.pos.data.SaleEntity
import cz.flos.pos.data.SalesDao
import cz.flos.pos.data.SettingsStore
import cz.flos.pos.data.TransferStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What one check of the bank found. */
data class BankCheck(
    val newPayments: Int,
    val confirmed: List<SaleEntity>,
    val underpaid: List<SaleEntity>,
    val unmatched: Int,
    /** Tips found in this check: sale → tip amount added. */
    val tips: List<Pair<SaleEntity, Long>>,
    /**
     * Open delivery / pick-up orders whose QR payment (VS = WEB number on the ticket) arrived: the till
     * now closes each with a receipt and EET, with the amount paid.
     */
    val paidOrders: List<Pair<cz.flos.pos.data.SaleWithItems, Long>> = emptyList(),
    /** The bank is still preparing a file with payments: worth asking again in a minute. */
    val pending: Boolean = false,
    /** Files from the bank that could not be downloaded or read in this check. */
    val unreadable: Int = 0,
)

/**
 * Reads new payments from the bank (notification e-mails or statements from any Czech bank, the Fio API, or a statement file), matches them to
 * receipts paid by QR code / transfer by variable symbol and amount, and records what the
 * customer sent above the receipt total as a tip.
 */
private val STATEMENT_FILES = setOf("gpc", "abo", "xml", "zip", "txt")

class BankSync(
    private val settings: SettingsStore,
    private val bank: BankDao,
    private val sales: SalesDao,
) {
    private val lock = Mutex()
    private var lastFioCall = 0L
    private var lastCsobCall = 0L
    /** ČSOB blocks the contract for a while after too many calls (error 1101); no calls until then. */
    private var csobBlockedUntil = 0L
    /** Times of the recent ČSOB calls: the bank allows 30 in 20 minutes. */
    private val csobCalls = ArrayDeque<Long>()

    private fun csobAllowed(now: Long): Boolean = synchronized(csobCalls) {
        while (csobCalls.isNotEmpty() && now - csobCalls.first() >= cz.flos.core.bank.BankPollPolicy.CSOB_WINDOW_MS) csobCalls.removeFirst()
        cz.flos.core.bank.BankPollPolicy.csobMayCall(now, csobCalls.toList())
    }

    private fun noteCsobCall(at: Long) = synchronized(csobCalls) { csobCalls.addLast(at) }

    suspend fun check(): BankCheck = lock.withLock {
        val s = settings.state.value
        readPosition = null
        pendingFiles = false
        unreadableFiles = 0
        val incoming = withContext(Dispatchers.IO) {
            when (s.bankSource) {
                BankSource.OFF -> emptyList()
                BankSource.EMAIL -> readMailbox(s)
                // Several tokens (CZK and EUR account) can be given, separated by commas.
                BankSource.FIO -> {
                    val wait = FioApi.MIN_INTERVAL_MS - (System.currentTimeMillis() - lastFioCall)
                    if (wait > 0) emptyList()
                    else fioTokens(s).flatMap { FioApi.fetchNew(it) }.also { lastFioCall = System.currentTimeMillis() }
                }
                BankSource.CSOB -> readCsob(s)
            }
        }
        process(incoming).also {
            // Only now, with the payments stored: after an error the same e-mails or files are read again.
            readPosition?.invoke()
        }.copy(pending = pendingFiles, unreadable = unreadableFiles)
    }

    private var pendingFiles = false
    private var unreadableFiles = 0
    /** ČSOB files already read and stored since the app started; each check looks back three days and skips these. */
    private val csobFilesRead = mutableSetOf<String>()

    /** Remembers how far the bank was read; run once the payments read are stored. */
    private var readPosition: (() -> Unit)? = null

    /**
     * New avíza (and statements) from ČSOB Business Connector since the last complete check, and always the
     * last three days again: a file the bank finished late may carry an earlier time than that check. The
     * position moves on only when every file was read, so nothing is lost after an error or while the
     * bank is still preparing a file; a payment read twice is skipped by its id.
     */
    private fun readCsob(s: AppSettings): List<IncomingPayment> {
        val now = System.currentTimeMillis()
        if (now < csobBlockedUntil || now - lastCsobCall < cz.flos.core.bank.BankPollPolicy.CSOB_FAST_MS || !csobAllowed(now)) return emptyList()
        val contract = csobContract(s)
        val client = csobClient()
        lastCsobCall = now
        noteCsobCall(now)
        val lookBack = CsobBc.startTimestamp()
        val since = settings.csobPosition(contract)?.let { CsobBc.earlier(it, lookBack) } ?: lookBack
        val list = try {
            client.list(contract, since, appGuid = settings.csobAppGuid())
        } catch (e: CsobBc.BcException) {
            if (e.code == "1101") csobBlockedUntil = now + CsobBc.BLOCKED_PAUSE_MS
            throw e
        }
        var complete = true
        val payments = mutableListOf<IncomingPayment>()
        val read = mutableListOf<String>()
        for (f in list.files) {
            val key = "${f.filename}|${f.created}|${f.size}"
            when {
                f.status == "D" && f.url != null -> if (key !in csobFilesRead) runCatching { CsobBc.read(f, client.download(f.url!!)) }
                    .onSuccess { found -> read += key; if (found == null) unreadableFiles++ else payments += found }
                    .onFailure { complete = false; unreadableFiles++ }
                f.status == "R" -> { complete = false; pendingFiles = true }
                else -> {} // F: the bank could not prepare the file; it will not come.
            }
        }
        readPosition = {
            csobFilesRead += read
            if (complete && list.queryTimestamp.isNotBlank()) settings.saveCsobPosition(contract, list.queryTimestamp)
        }
        return payments
    }

    private fun csobContract(s: AppSettings) = s.csobContract.filter(Char::isDigit)
        .ifEmpty { throw IllegalStateException("Vyplňte číslo smlouvy ČSOB CEB") }

    private fun csobClient(): CsobBc.Client {
        val key = settings.csobKey()
        val cert = settings.csobCert()
        if (key == null || cert == null) throw IllegalStateException(
            if (settings.csobPendingKey() != null) "Nahrajte certifikát stažený z CEB (Nastavení → Business Connector)"
            else "Chybí certifikát pro ČSOB Business Connector – vytvořte žádost v nastavení",
        )
        return CsobBc.Client(CsobCertificate.keyStore(key, cert), CsobCertificate.STORE_PASSWORD)
    }

    /**
     * Imports a statement file downloaded from internet banking (GPC/ABO or CAMT.053 XML, also
     * zipped), so Flos works with any Czech bank even without e-mail or API access.
     */
    suspend fun importStatement(bytes: ByteArray): BankCheck = lock.withLock {
        val incoming = withContext(Dispatchers.Default) { StatementParser.parse(bytes) }
        if (incoming.isEmpty() && StatementParser.detect(bytes) == null && !isZip(bytes))
            throw IllegalArgumentException("Soubor není výpis ve formátu GPC/ABO ani CAMT.053 (XML)")
        process(incoming)
    }

    private fun isZip(b: ByteArray) = b.size > 2 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()

    /**
     * A customer may pay the QR code on the screen before the receipt is made: that payment came in
     * unmatched. Tried again against the receipts now waiting (no bank call). Returns what it confirmed.
     */
    suspend fun rematch(): BankCheck = lock.withLock { rematchLocked() }

    private suspend fun rematchLocked(): BankCheck {
        val confirmed = mutableListOf<SaleEntity>()
        val underpaid = mutableListOf<SaleEntity>()
        val tips = mutableListOf<Pair<SaleEntity, Long>>()
        val paidOrders = mutableListOf<Pair<cz.flos.pos.data.SaleWithItems, Long>>()
        // Paired before, but the bill is still open (the app was closed or failed in between): closed now.
        for (e in bank.matchedWithOpenBill()) {
            val order = sales.get(e.saleId ?: continue) ?: continue
            if (order.sale.isOpen && e.currency.equals("CZK", true) && e.amount >= order.sale.total && paidOrders.none { it.first.sale.id == order.sale.id })
                paidOrders += order to e.amount
        }
        val since = System.currentTimeMillis() - 24 * 3_600_000L
        for (e in bank.unmatchedSince(since)) {
            val p = IncomingPayment(e.sourceId, e.amount, variableSymbol = e.variableSymbol, at = e.bookedAt, counterAccount = e.counterAccount,
                counterName = e.counterName, message = e.message, currency = e.currency)
            // Afterwards only by the variable symbol: an amount alone could belong to anything that came in meanwhile.
            val vs = PaymentMatcher.variableSymbolOf(p) ?: continue
            // A web order's QR code paid before the order reached the till (or before it was accepted).
            val order = openOrderPaidBy(p, vs)
            if (order != null && paidOrders.none { it.first.sale.id == order.sale.id }) {
                bank.update(e.copy(saleId = order.sale.id, status = BankPaymentStatus.MATCHED.name))
                paidOrders += order to p.amount
                continue
            }
            val waiting = bank.waitingSales().filter { it.createdAt >= e.readAt - 6 * 3_600_000L && PaymentMatcher.normalizeVs(it.variableSymbol) == vs }
            if (waiting.isEmpty()) continue
            val r = PaymentMatcher.match(p, waiting.map { it.expected() })
            if (r == MatchResult.NoMatch) continue
            val sale = waiting.first { it.id == r.saleId }
            val (updated, tipAdded) = apply(sale, r)
            bank.update(e.copy(saleId = sale.id, status = BankPaymentStatus.MATCHED.name))
            if (updated.transferStatus == TransferStatus.CONFIRMED) confirmed += updated else underpaid += updated
            if (tipAdded > 0) tips += updated to tipAdded
        }
        return BankCheck(0, confirmed, underpaid, 0, tips, paidOrders)
    }

    /**
     * An open delivery / pick-up order with this WEB number as its QR symbol, or a parked bill with this symbol
     * on its pre-bill, paid in full.
     */
    private suspend fun openOrderPaidBy(p: IncomingPayment, vs: String) = sales.openOrderList().firstOrNull { o ->
        val symbols = if (o.sale.isParked) listOf(o.sale.variableSymbol)
        else listOf(o.sale.variableSymbol, cz.flos.core.WebOrders.variableSymbol(o.sale.note))
        symbols.any { it?.let(PaymentMatcher::normalizeVs) == vs } && p.currency.equals("CZK", true) && p.amount >= o.sale.total
    }

    /**
     * The bill this symbol belongs to, also when it no longer waits for money: a receipt or bill with this QR symbol,
     * or a web order of the last 30 days with this WEB number. Its payment is never given to another receipt.
     */
    private suspend fun ownerOf(vs: String): SaleEntity? =
        sales.bySymbol(vs) ?: sales.webOrder(vs, System.currentTimeMillis() - 30 * 86_400_000L)

    private suspend fun process(incoming: List<IncomingPayment>): BankCheck {
        val again = rematchLocked()
        var added = 0
        var unmatched = 0
        val confirmed = again.confirmed.toMutableList()
        val underpaid = again.underpaid.toMutableList()
        val tips = again.tips.toMutableList()
        val paidOrders = again.paidOrders.toMutableList()
        for (read in incoming) {
            var p = read
            if (reportedElsewhere(p)) continue
            var id = bank.insert(p.toEntity())
            if (id < 0) {
                // Read before, or another payment for which the bank used the same reference again.
                val before = bank.bySource(p.sourceId)
                if (before == null || !isOther(before, p)) continue
                p = p.copy(sourceId = "${p.sourceId}|${p.amount}|${PaymentMatcher.normalizeVs(p.variableSymbol).orEmpty()}")
                id = bank.insert(p.toEntity())
                if (id < 0) continue
            }
            added++
            // A web order not closed yet, paid with the QR code on its ticket (driver still on the way).
            val vs = PaymentMatcher.variableSymbolOf(p)
            val order = vs?.let { openOrderPaidBy(p, it) }
            if (order != null && paidOrders.none { it.first.sale.id == order.sale.id }) {
                bank.update(p.toEntity().copy(id = id, saleId = order.sale.id, status = BankPaymentStatus.MATCHED.name))
                paidOrders += order to p.amount
                continue
            }
            val waiting = bank.waitingSales()
            val owner = vs?.let { ownerOf(it) }
            when (val r = PaymentMatcher.match(p, waiting.map { it.expected() }) { owner != null }) {
                // Money for a known bill that no longer waits (closed by hand, already paid): kept with that bill,
                // so it shows which bill it was, and never confirms another receipt with the same amount. A bill still
                // open (too little came for it) or cancelled: nobody has that money accounted for, so it stays
                // among the unmatched payments and the staff are told.
                MatchResult.NoMatch -> if (owner != null && owner.isPaid && !owner.cancelled && waiting.none { PaymentMatcher.normalizeVs(it.variableSymbol) == vs })
                    bank.update(p.toEntity().copy(id = id, saleId = owner.id, status = BankPaymentStatus.MATCHED.name))
                else unmatched++
                else -> {
                    val sale = waiting.first { it.id == r.saleId }
                    val (updated, tipAdded) = apply(sale, r)
                    bank.update(p.toEntity().copy(id = id, saleId = sale.id, status = BankPaymentStatus.MATCHED.name))
                    if (updated.transferStatus == TransferStatus.CONFIRMED) confirmed += updated else underpaid += updated
                    if (tipAdded > 0) tips += updated to tipAdded
                }
            }
        }
        return BankCheck(added, confirmed, underpaid, unmatched, tips, paidOrders)
    }

    /** Same id, but certainly a different payment: another amount, or another variable symbol. */
    private fun isOther(a: BankPaymentEntity, b: IncomingPayment): Boolean {
        if (a.amount != b.amount) return true
        val x = PaymentMatcher.normalizeVs(a.variableSymbol); val y = PaymentMatcher.normalizeVs(b.variableSymbol)
        return x != null && y != null && x != y
    }

    /**
     * The same payment can reach Flos twice: as a notification e-mail and again in the daily
     * statement (or from the Fio API). Same amount, currency and VS within three days from a
     * different kind of source is taken as the same payment.
     */
    private suspend fun reportedElsewhere(p: IncomingPayment): Boolean {
        val kind = p.sourceId.substringBefore(':')
        val at = p.at ?: System.currentTimeMillis()
        val day = 86_400_000L
        val vs = PaymentMatcher.variableSymbolOf(p)
        return bank.similar(p.amount, p.currency, at - 3 * day, at + 3 * day).any { other ->
            other.sourceId.substringBefore(':') != kind && other.sourceId != p.sourceId &&
                PaymentMatcher.normalizeVs(other.variableSymbol) == vs
        }
    }

    /** A person assigns a payment to a receipt by hand. Returns the updated sale and the tip it added. */
    suspend fun assign(payment: BankPaymentEntity, sale: SaleEntity): Pair<SaleEntity, Long> = lock.withLock {
        val expected = sale.expected()
        val value = PaymentMatcher.valueIn(IncomingPayment(payment.sourceId, payment.amount, currency = payment.currency), expected) ?: payment.amount
        val r = PaymentMatcher.settle(expected, value)
        val result = apply(sale, r)
        bank.update(payment.copy(saleId = sale.id, status = BankPaymentStatus.MATCHED.name))
        result
    }

    /** Hides every payment without a bill read more than [days] days ago. Nothing is deleted. Returns how many. */
    suspend fun ignoreOlderThan(days: Int): Int = lock.withLock { bank.ignoreOlder(System.currentTimeMillis() - days * 86_400_000L) }

    suspend fun ignore(payment: BankPaymentEntity) = bank.update(payment.copy(status = BankPaymentStatus.IGNORED.name))

    /** Confirms a receipt by hand (the money is seen in internet banking); [amount] above the total is a tip. */
    suspend fun confirmManually(sale: SaleEntity, amount: Long): Pair<SaleEntity, Long> = lock.withLock {
        apply(sale, PaymentMatcher.settle(sale.copy(bankPaid = 0).expected(), amount))
    }

    private suspend fun apply(sale: SaleEntity, r: MatchResult): Pair<SaleEntity, Long> {
        val updated = when (r) {
            // A tip from abroad comes in euro; the till keeps tips in crowns at the receipt's rate.
            is MatchResult.Paid -> sale.copy(
                bankStatus = TransferStatus.CONFIRMED.name, bankPaid = r.paid, tip = sale.toCzk(r.tip), bankConfirmedAt = System.currentTimeMillis(),
            )
            is MatchResult.Underpaid -> sale.copy(bankStatus = TransferStatus.UNDERPAID.name, bankPaid = r.paid)
            MatchResult.NoMatch -> sale
        }
        sales.update(updated.copy(uploaded = false))
        return updated to (updated.tip - sale.tip).coerceAtLeast(0)
    }

    private fun fioTokens(s: AppSettings) = s.fioToken.split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        .ifEmpty { throw IllegalStateException("Chybí token Fio API") }

    private fun SaleEntity.expected() =
        if (isForeign) ExpectedPayment(id, variableSymbol, payAmount!!, bankPaid, payCurrency!!, eurRate, createdAt = createdAt)
        else ExpectedPayment(id, variableSymbol, transferDue, bankPaid, createdAt = createdAt, tip = tip)

    private fun IncomingPayment.toEntity() = BankPaymentEntity(
        sourceId = sourceId, readAt = System.currentTimeMillis(), bookedAt = at, amount = amount, variableSymbol = variableSymbol,
        counterAccount = counterAccount, counterName = counterName,
        message = listOfNotNull(message, originalAmount?.let { "(${cz.flos.core.Money.format(it, originalCurrency ?: "")})" }).joinToString(" ").ifBlank { null },
        currency = currency,
    )

    private fun readMailbox(s: AppSettings): List<IncomingPayment> {
        require(s.imapHost.isNotBlank() && s.imapUser.isNotBlank()) { "Vyplňte poštovní server a uživatele" }
        val account = "${s.imapUser}@${s.imapHost}/${s.imapFolder}"
        val (validity, lastUid) = settings.imapPosition(account)
        val client = ImapClient(ImapAccount(s.imapHost.trim(), s.imapPort, s.imapUser.trim(), s.imapPassword, s.imapFolder.ifBlank { "INBOX" }))
        // A different UIDVALIDITY means the old UIDs do not apply; start again from recent days.
        var mails = client.fetchNew(lastUid)
        if (validity != 0L && client.uidValidity != validity && lastUid > 0) mails = client.fetchNew(0)
        val maxUid = mails.maxOfOrNull { it.uid } ?: if (client.uidValidity == validity) lastUid else 0
        val validityNow = client.uidValidity
        readPosition = { settings.saveImapPosition(account, validityNow, maxUid) }
        return mails.flatMap { m -> paymentsInMail("imap:${client.uidValidity}:${m.uid}", m.raw) }
    }

    /**
     * A bank e-mail is either a notification about one payment (read from its text) or a daily
     * statement sent as an attachment (GPC/ABO or CAMT.053, as most Czech banks can send).
     */
    private fun paymentsInMail(sourceId: String, raw: ByteArray): List<IncomingPayment> {
        val fromFiles = Mime.attachments(raw)
            .filter { a -> a.name.substringAfterLast('.').lowercase() in STATEMENT_FILES }
            .flatMap { a -> runCatching { StatementParser.parse(a.bytes) }.getOrDefault(emptyList()) }
        if (fromFiles.isNotEmpty()) return fromFiles
        val msg = Mime.parse(raw)
        return listOfNotNull(BankEmailParser.parse(sourceId, msg.subject, msg.text))
    }

    /** Checks the connection without storing anything; returns a short description for the settings screen. */
    suspend fun test(s: AppSettings): String = withContext(Dispatchers.IO) {
        when (s.bankSource) {
            BankSource.OFF -> "Vypnuto"
            BankSource.EMAIL -> {
                val client = ImapClient(ImapAccount(s.imapHost.trim(), s.imapPort, s.imapUser.trim(), s.imapPassword, s.imapFolder.ifBlank { "INBOX" }))
                val mails = client.fetchNew(0, firstRunDays = 7, max = 30)
                val payments = mails.sumOf { m -> paymentsInMail("t", m.raw).size }
                "OK: ${mails.size} e-mailů za 7 dní, z toho $payments příchozích plateb"
            }
            BankSource.FIO -> {
                val wait = FioApi.MIN_INTERVAL_MS - (System.currentTimeMillis() - lastFioCall)
                if (wait > 0) kotlinx.coroutines.delay(wait)
                val list = fioTokens(s).flatMap { FioApi.fetchPeriod(it) }.also { lastFioCall = System.currentTimeMillis() }
                "OK: ${list.size} příchozích plateb za 7 dní"
            }
            BankSource.CSOB -> {
                val now = System.currentTimeMillis()
                if (now < csobBlockedUntil) throw IllegalStateException(CsobBc.faultMessage("1101", null))
                val wait = cz.flos.core.bank.BankPollPolicy.CSOB_FAST_MS - (now - lastCsobCall)
                if (wait > 0) kotlinx.coroutines.delay(wait)
                if (!csobAllowed(System.currentTimeMillis())) throw IllegalStateException("ČSOB: limit 30 dotazů za 20 minut je skoro vyčerpán, zkuste to za pár minut")
                val client = csobClient()
                lastCsobCall = System.currentTimeMillis()
                noteCsobCall(lastCsobCall)
                // A look back without moving the position, so the regular check still gets everything.
                val list = try {
                    client.list(csobContract(s), CsobBc.startTimestamp(7), appGuid = settings.csobAppGuid())
                } catch (e: CsobBc.BcException) {
                    if (e.code == "1101") csobBlockedUntil = System.currentTimeMillis() + CsobBc.BLOCKED_PAUSE_MS
                    throw e
                }
                val advices = list.files.count { it.type == "AVIZO" }
                val statements = list.files.count { it.type == "VYPIS" }
                val payments = list.files.filter { it.status == "D" && it.url != null }.take(10)
                    .sumOf { f -> runCatching { CsobBc.paymentsIn(f, client.download(f.url!!)).size }.getOrDefault(0) }
                if (list.files.isEmpty()) "OK: spojení funguje, ale za 7 dní banka nepřipravila žádné avízo ani výpis. Zapněte v CEB → Nastavení → Business Connector stahování avíz pro váš účet."
                else "OK: za 7 dní $advices avíz a $statements výpisů, v nich $payments příchozích plateb"
            }
        }
    }
}
