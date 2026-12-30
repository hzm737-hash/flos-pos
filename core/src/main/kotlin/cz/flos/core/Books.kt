package cz.flos.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** The bank side of a QR / transfer receipt: what should come, what is still missing, when it was confirmed. */
data class BookBank(val due: Long, val missing: Long, val confirmed: Boolean, val confirmedAt: Long? = null)

/** One bill as the closing reports see it, paid or still open. Times in epoch milliseconds, amounts in haléře. */
data class BookBill(
    val id: Long,
    /** The bill: for a paid one its receipt ([ShiftSale.total] = received), for an open one its total. */
    val sale: ShiftSale,
    /** When it was opened; a bill paid at once has [openedAt] = [paidAt]. */
    val openedAt: Long,
    /** Null = still open: no receipt, nothing in EET. */
    val paidAt: Long?,
    val cancelledAt: Long? = null,
    val parking: ParkedBills.Kind? = null,
    /** One guest's part of a split parked bill. */
    val part: Boolean = false,
    val tip: Long = 0,
    /** Cash that went to the drawer (the cash part of a mixed payment), and the tip in cash on top. */
    val cash: Long = 0,
    val cashTip: Long = 0,
    val vat: List<VatLine> = emptyList(),
    val pizzas: Double = 0.0,
    val bank: BookBank? = null,
) {
    val valid: Boolean get() = !sale.cancelled

    internal fun parked(): ParkedMoney? = parking?.let { ParkedMoney(openedAt, paidAt, it, sale.total, part) }
}

/**
 * All closing numbers of the till in one place: the day close, the shift close and the reports of a period are counted
 * here from the same bills, so they cannot say different things about the same money.
 *
 * - A day (and any calendar period) has the bills opened on it, also when they were paid later.
 * - A shift has the receipts made while it ran, because that is the money in the drawer. Parkoviště QR bills an earlier
 *   close already counted as waiting are taken off its grand total, so all shifts together count every bill once.
 */
object Books {
    const val OPEN_ORDERS = "Nezaplacené objednávky"

    private fun items(sales: List<ShiftSale>): ShiftReport = LocalDateTime.MIN.let { ShiftReport.of(it, it, sales) }

    private fun pizzas(bills: List<BookBill>) = Qty.norm(bills.filter { it.valid }.sumOf { it.pizzas })

    private fun openLine(bills: List<BookBill>) = ParkedLine(OPEN_ORDERS, bills.size, bills.sumOf { it.sale.total })

    /**
     * The day close of [date]. [bills] = every paid bill opened, paid, cancelled or confirmed by the bank in [from, to),
     * and every open one. [stillOwed] carries what the bank still owes from any day.
     */
    fun day(date: LocalDate, from: Long, to: Long, bills: List<BookBill>, stillOwed: TransferSummary = TransferSummary()): DailyReport {
        val range = from until to
        val paid = bills.filter { it.paidAt != null }
        val day = paid.filter { it.openedAt in range }
        val open = bills.filter { it.paidAt == null && it.openedAt in range }
        val parked = open.filter { it.parking != null }
        val lateBank = paid.filter { it.valid && it.openedAt < from && it.bank?.confirmed == true && (it.bank.confirmedAt ?: 0L) in range }
        val older = (paid.filter { it.valid && it.openedAt < from && it.paidAt!! in range } + lateBank).distinctBy { it.id }
        val banked = day.filter { it.valid }.mapNotNull { it.bank }
        val transfers = stillOwed.copy(
            // Money that came: also the first part of a payment that is still short.
            confirmedCount = banked.count { it.confirmed }, confirmed = banked.sumOf { it.due - it.missing },
            waitingCount = banked.count { !it.confirmed }, waiting = banked.sumOf { it.missing },
            lateCount = lateBank.size, late = lateBank.sumOf { it.bank!!.due },
        )
        val sold = items(day.map { it.sale })
        return DailyReport.of(date, day.map { SaleSummary(it.sale.total, it.sale.payment, it.vat, it.sale.cancelled, it.tip, it.sale.parts) }).copy(
            transfers = transfers.takeIf { it.isNotEmpty },
            parked = ParkedMoney.waiting(parked.mapNotNull { it.parked() }, from, to - 1),
            items = sold.items, byCategory = sold.byCategory, parkedItems = items(parked.map { it.sale }).items,
            pizzas = pizzaCount(day, parked),
            olderPaidCount = older.size, olderPaid = older.sumOf { it.sale.total },
            cash = DayCash.of(paid.map { CashReceipt(it.openedAt, it.paidAt!!, it.cancelledAt.takeIf { _ -> it.sale.cancelled }, it.cash, it.cashTip) }, from, to),
            openOrders = openLine(open.filter { it.parking == null }),
        )
    }

    private fun pizzaCount(sold: List<BookBill>, parked: List<BookBill>, before: List<BookBill> = emptyList()) = PizzaCount(
        sold = pizzas(sold),
        parkedQr = pizzas(parked.filter { it.parking == ParkedBills.Kind.QR }),
        parkedCash = pizzas(parked.filter { it.parking == ParkedBills.Kind.CASH }),
        countedBefore = pizzas(before),
    )

    /** One shift, [from]..[to] (both included), where [from] follows the previous close; [shownFrom] is when it was opened. */
    fun shift(
        shownFrom: LocalDateTime, shownTo: LocalDateTime?, from: Long, to: Long, bills: List<BookBill>,
        cashMoves: List<ShiftCashMove> = emptyList(), cash: ShiftCash? = null,
    ): ShiftReport {
        val sales = bills.filter { it.paidAt != null && it.paidAt in from..to }
        // As it was when the shift closed: a bill paid later still waited then, so a report opened later says the same as the printed one.
        val waited = bills.filter { it.valid && it.openedAt in from..to && (it.paidAt == null || it.paidAt > to) }
        val parked = waited.filter { it.parking != null }
        val before = sales.filter { it.valid && it.parked()?.countedBefore(from, to) == true }
        val pizzaBefore = sales.filter { it.parking != null && it.openedAt < from }
        return ShiftReport.of(shownFrom, shownTo, sales.map { it.sale }, cashMoves, cash).copy(
            parked = ParkedMoney.waiting(parked.mapNotNull { it.parked() }, from, to),
            parkedItems = items(parked.map { it.sale }).items,
            pizzas = pizzaCount(sales - pizzaBefore.toSet(), parked, pizzaBefore),
            countedBefore = ShiftReport.Row(ShiftReport.COUNTED_BEFORE, before.size.toDouble(), before.sumOf { it.sale.total }),
            openOrders = openLine(waited.filter { it.parking == null }),
        )
    }

    /** Any calendar period (a day, a week, a month), counted like the day close: its days add up to exactly this. */
    fun period(
        shownFrom: LocalDateTime, shownTo: LocalDateTime?, from: Long, to: Long, bills: List<BookBill>,
        cashMoves: List<ShiftCashMove> = emptyList(), cash: ShiftCash? = null,
    ): ShiftReport {
        val own = bills.filter { it.openedAt in from..to }
        val sales = own.filter { it.paidAt != null }
        val open = own.filter { it.paidAt == null }
        val parked = open.filter { it.parking != null }
        return ShiftReport.of(shownFrom, shownTo, sales.map { it.sale }, cashMoves, cash).copy(
            parked = ParkedMoney.waiting(parked.mapNotNull { it.parked() }, from, to),
            parkedItems = items(parked.map { it.sale }).items,
            pizzas = pizzaCount(sales, parked),
            openOrders = openLine(open.filter { it.parking == null }),
        )
    }

    /** A shift: [from] = when it was opened (shown), [countFrom] = right after the previous close; [to] null = running. */
    data class Span(val from: Long, val to: Long?, val countFrom: Long, val close: Int? = null)

    /**
     * The shifts, oldest first. A shift runs only after someone opened the cash box ([opens]); closing never starts the
     * next one. Money that came while the box was closed belongs to the next shift, so nothing falls between two shifts.
     */
    inline fun spans(closes: List<Long>, opens: List<Long>, firstSale: (Long, Long) -> Long?): List<Span> {
        val out = mutableListOf<Span>()
        var prev = 0L
        closes.forEachIndexed { i, at ->
            val start = opens.firstOrNull { it > prev && it < at } ?: firstSale(prev + 1, at) ?: (prev + 1)
            out += Span(start, at, prev + 1, i)
            prev = at
        }
        opens.firstOrNull { it > prev }?.let { out += Span(it, null, prev + 1) }
        return out
    }

    /** The day (in [zone]) a moment belongs to. */
    fun dayOf(at: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
}
