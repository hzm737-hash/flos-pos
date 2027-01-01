package cz.flos.core

import cz.flos.core.bank.ExpectedPayment
import cz.flos.core.bank.IncomingPayment
import cz.flos.core.bank.MatchResult
import cz.flos.core.bank.PaymentMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random

/**
 * Works a whole month as a cashier: counter sales, tables, both parkings, split and mixed bills, tips, discounts, refunds,
 * stornos, deposits, short, doubled and unlabelled bank payments, several shifts a day and sales with the cash box closed.
 * The money is written down independently (a plain ledger) and every report of the till must agree with it.
 */
class MonthSimulationTest {
    private val zone = ZoneId.of("Europe/Prague")
    private val first = LocalDate.of(2026, 12, 1)
    private val days = 31
    private companion object { /** Different months to work through; raise it for a longer check (40 takes about 4 minutes). */ const val MONTHS = 6 }
    private fun ms(d: LocalDate, h: Int = 0, m: Int = 0) = d.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
    private fun t(at: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(at), zone)

    /** A bill on the till, changed as things happen to it. */
    private class Bill(
        val id: Long, val cart: Cart, val openedAt: Long, val parking: ParkedBills.Kind?, val vs: String, val refund: Boolean = false, val part: Boolean = false,
    ) {
        var paidAt: Long? = null
        var cancelledAt: Long? = null
        var void = false
        var method = PaymentMethod.CASH
        var parts = emptyList<PaymentPart>()
        var tip = 0L
        var bankPaid = 0L
        var confirmedAt: Long? = null
        val received get() = if (paidAt != null && method == PaymentMethod.CASH && parts.isEmpty()) Money.roundToCrowns(cart.total) else cart.total
        val qrDue get() = if (parts.isNotEmpty()) parts.filter { it.method == PaymentMethod.QR_TRANSFER }.sumOf { it.amount } else if (method == PaymentMethod.QR_TRANSFER && !refund) received else 0L
        val cash get() = if (parts.isNotEmpty()) parts.filter { it.method == PaymentMethod.CASH }.sumOf { it.amount } else if (method == PaymentMethod.CASH) received else 0L
        val pizzas get() = cart.items.filter { it.name.startsWith("Pizza") }.sumOf { it.quantity }

        fun book(): BookBill {
            val paid = paidAt != null
            val sale = ShiftSale(if (paid) received else cart.total, method, parts, cancelledAt != null,
                cart.items.zip(cart.lineTotals).map { (i, a) -> ShiftItem(i.name, i.quantity, a, i.vatRate, if (i.name.startsWith("Pizza")) "Pizza" else "Ostatní") }, refund = refund)
            return BookBill(id, sale, openedAt, paidAt, cancelledAt, parking, part, tip, if (paid) cash else 0, if (paid && method == PaymentMethod.CASH && parts.isEmpty()) tip else 0,
                cart.vatBreakdown(), pizzas, if (paid && qrDue != 0L) BookBank(qrDue, (qrDue - bankPaid).coerceAtLeast(0), confirmedAt != null, confirmedAt) else null)
        }
    }

    private data class Drawer(val at: Long, val amount: Long)

    private class Month(val bills: List<Bill>, val closes: List<Long>, val opens: List<Long>, val expectedAtClose: List<Long>, val ledger: List<Drawer>,
        val printed: List<ShiftReport>, val unmatched: Long, val sent: Long, val tipsBank: Long, val lost: Int)

    private fun work(seed: Int): Month {
        val r = Random(seed)
        val bills = mutableListOf<Bill>()
        val drawer = mutableListOf<Drawer>()
        val closes = mutableListOf<Long>(); val opens = mutableListOf<Long>(); val expected = mutableListOf<Long>()
        val printed = mutableListOf<ShiftReport>()
        // Money on its way to the bank: when it arrives, and what it says.
        val coming = mutableListOf<IncomingPayment>()
        var unmatched = 0L; var sent = 0L; var tipsBank = 0L; var id = 0L; var inBox = 0L; var last = 0L; var isOpen = false; var opened = 0
        val menu = listOf(Triple("Pizza Margherita", 16900L, VatRate.REDUCED), Triple("Pizza Salami", 18950L, VatRate.REDUCED),
            Triple("Pizza půl na půl", 17925L, VatRate.REDUCED), Triple("Kofola", 4500L, VatRate.STANDARD), Triple("Gelato", 5933L, VatRate.REDUCED), Triple("Rozvoz", 5000L, VatRate.STANDARD))

        fun cart(): Cart {
            var c = Cart()
            repeat(r.nextInt(1, 5)) { val (n, p, v) = menu.random(r); c = c.add(menu.indexOfFirst { it.first == n }.toLong() + 1, n, p, v, if (r.nextInt(12) == 0) 0.5 else r.nextInt(1, 4).toDouble()) }
            return if (r.nextInt(6) == 0) c.copy(discountPercent = listOf(5, 10, 15).random(r)) else c
        }
        fun new(c: Cart, at: Long, parking: ParkedBills.Kind? = null, refund: Boolean = false, part: Boolean = false) =
            Bill(++id, c, at, parking, "2026" + id.toString().padStart(6, '0'), refund, part).also { bills += it }
        fun cashIn(at: Long, a: Long) { if (a != 0L) { drawer += Drawer(at, a); inBox += a } }
        fun send(b: Bill, amount: Long, at: Long, vs: String? = b.vs) { sent += amount; coming += IncomingPayment("t:${coming.size}:$at", amount, vs, at) }
        fun pay(b: Bill, method: PaymentMethod, at: Long, parts: List<PaymentPart> = emptyList()) {
            check(b.paidAt == null && !b.void)
            b.method = method; b.parts = parts; b.paidAt = at
            if (method == PaymentMethod.CASH && parts.isEmpty() && !b.refund && r.nextInt(5) == 0) b.tip = r.nextInt(1, 5) * 1000L
            cashIn(at, b.cash + if (parts.isEmpty() && method == PaymentMethod.CASH) b.tip else 0)
            if (b.qrDue > 0 && r.nextInt(25) != 0) when (r.nextInt(12)) {
                0 -> { send(b, b.qrDue - 1000, at + 60_000); if (r.nextBoolean()) send(b, 1000, at + 90_000_000L) } // short, the rest a day later or never
                1 -> send(b, b.qrDue + 2000, at + 120_000)       // a tip
                2 -> send(b, b.qrDue, at + 180_000, vs = null)   // no variable symbol
                3 -> send(b, b.qrDue, at + 100_000_000L)         // more than a day later
                else -> send(b, b.qrDue, at + 90_000)
            }
        }
        fun bank(now: Long) {
            val due = coming.filter { it.at!! <= now }; coming.removeAll(due)
            for (p in due.sortedBy { it.at }) {
                val open = bills.firstOrNull { it.paidAt == null && !it.void && it.vs == p.variableSymbol }
                if (open != null && p.amount >= open.cart.total) { // the bank closes a parked bill
                    open.method = PaymentMethod.QR_TRANSFER; open.paidAt = now; open.bankPaid = p.amount; open.confirmedAt = now
                    open.tip = p.amount - open.cart.total; tipsBank += open.tip
                    continue
                }
                val waiting = bills.filter { it.paidAt != null && it.cancelledAt == null && it.confirmedAt == null && it.qrDue > 0 }
                val res = PaymentMatcher.match(p, waiting.map { ExpectedPayment(it.id, it.vs, it.qrDue, it.bankPaid, createdAt = it.paidAt!!) }) { vs -> bills.any { it.vs == vs } }
                when (res) {
                    is MatchResult.Paid -> bills.first { it.id == res.saleId }.let { it.bankPaid = res.paid; it.tip += res.tip; tipsBank += res.tip; it.confirmedAt = now }
                    is MatchResult.Underpaid -> bills.first { it.id == res.saleId }.bankPaid = res.paid
                    MatchResult.NoMatch -> unmatched += p.amount
                }
            }
        }
        fun open(at: Long) { opens += at; isOpen = true; opened++; val f = r.nextInt(0, 4) * 50_000L; drawer += Drawer(at, f); inBox += f }
        fun close(at: Long) {
            closes += at; expected += inBox; inBox = 0; isOpen = false
            val from = last + 1
            printed += Books.shift(t(opens.last()), t(at), from, at, bills.filter { !it.void }.map { it.book() })
            last = at
        }

        for (d in 0 until days) {
            val day = first.plusDays(d.toLong())
            var now = ms(day, 9, 30)
            val end = ms(day, 23, 40)
            // Some mornings the first sales come before anyone opens the cash box.
            val openAt = ms(day, 10, r.nextInt(0, 60))
            val secondClose = if (r.nextInt(3) == 0) ms(day, 16) else null
            while (now < end) {
                now += r.nextLong(60_000, 9 * 60_000)
                if (now >= end) break
                bank(now)
                if (!isOpen && now > openAt && (secondClose == null || now < secondClose || now > secondClose + 1_800_000)) open(now++)
                if (secondClose != null && isOpen && now > secondClose && now < secondClose + 1_800_000) { close(now++); }
                when (r.nextInt(100)) {
                    in 0..34 -> pay(new(cart(), now), listOf(PaymentMethod.CASH, PaymentMethod.CASH, PaymentMethod.CARD, PaymentMethod.QR_TRANSFER).random(r), now)
                    in 35..41 -> { // mixed cash + QR
                        val b = new(cart(), now); val c = (b.cart.total / 200) * 100
                        pay(b, PaymentMethod.CASH, now, listOf(PaymentPart(PaymentMethod.CASH, c), PaymentPart(PaymentMethod.QR_TRANSFER, b.cart.total - c)))
                    }
                    in 42..60 -> { val b = new(cart(), now, ParkedBills.Kind.QR); if (r.nextInt(6) != 0) send(b, b.cart.total + (if (r.nextInt(8) == 0) 500 else 0), now + r.nextLong(600_000, 150_000_000)) }
                    in 61..70 -> new(cart(), now, ParkedBills.Kind.CASH)
                    in 71..76 -> new(cart(), now) // a table or a delivery, paid later
                    in 77..90 -> bills.filter { it.paidAt == null && !it.void && (it.parking != ParkedBills.Kind.QR || r.nextInt(5) == 0) }.randomOrNull(r)?.let { b ->
                        pay(b, if (b.parking == ParkedBills.Kind.QR) PaymentMethod.CARD else PaymentMethod.CASH, now)
                    }
                    in 91..93 -> bills.filter { it.paidAt != null && it.cancelledAt == null && !it.refund && bills.none { x -> x.refund && x.vs == it.vs } && now - it.paidAt!! < 200_000_000 }.randomOrNull(r)?.let { b ->
                        b.cancelledAt = now; cashIn(now, -(b.cash + if (b.parts.isEmpty() && b.method == PaymentMethod.CASH) b.tip else 0))
                    }
                    in 94..95 -> bills.filter { it.paidAt != null && it.cancelledAt == null && !it.refund && it.parts.isEmpty() }.randomOrNull(r)?.let { b ->
                        val i = b.cart.items.first()
                        pay(new(Cart(listOf(i.copy(quantity = -minOf(1.0, i.quantity))), b.cart.discountPercent), now, refund = true), b.method, now)
                    }
                    96 -> bills.filter { it.paidAt == null && !it.void }.randomOrNull(r)?.let { it.void = true }
                    97 -> if (isOpen) { drawer += Drawer(now, -20_000); inBox -= 20_000 }
                    else -> if (isOpen) { drawer += Drawer(now, 10_000); inBox += 10_000 }
                }
            }
            if (!isOpen) open(end - 1)
            close(end)
            // The bank confirms something in the night, with the cash box closed.
            if (r.nextInt(3) == 0) bank(end + 600_000)
        }
        return Month(bills, closes, opens, expected, drawer, printed, unmatched, sent - coming.sumOf { it.amount }, tipsBank, opened)
    }

    @Test fun everyReportAgreesWithTheLedger() {
        var bills = 0
        for (seed in 1..MONTHS) {
            val m = work(seed)
            val books = m.bills.filter { !it.void }.map { it.book() }
            bills += books.size
            val valid = books.filter { it.valid }
            val paid = valid.filter { it.paidAt != null }
            val start = ms(first); val end = ms(first.plusDays(days.toLong()))
            val ctx = "seed $seed"

            // --- Shifts: one per opening, nothing falls between them, the drawer is right to the haléř.
            val spans = Books.spans(m.closes, m.opens) { a, b -> books.mapNotNull { it.paidAt }.filter { it in a..b }.minOrNull() }
            assertEquals(ctx, m.closes.size, spans.size)
            assertEquals("$ctx: closing must not open", m.lost, spans.size)
            val shifts = spans.map { Books.shift(t(it.from), t(it.to!!), it.countFrom, it.to!!, books) }
            val lastClose = m.closes.last()
            assertEquals("$ctx shift receipts", paid.filter { it.paidAt!! <= lastClose }.sumOf { it.sale.total }, shifts.sumOf { it.total })
            spans.forEachIndexed { i, s ->
                val cash = books.filter { it.paidAt != null && it.paidAt!! in s.countFrom..s.to!! }.sumOf { it.cash + it.cashTip } -
                    books.filter { (it.cancelledAt ?: 0) in s.countFrom..s.to!! }.sumOf { it.cash + it.cashTip }
                val moves = m.ledger.filter { it.at in s.countFrom..s.to!! }.sumOf { it.amount }
                assertEquals("$ctx drawer of shift $i", moves, m.expectedAtClose[i])
                assertTrue("$ctx cash of shift $i", cash != 0L || moves >= 0)
            }
            // Every parked QR bill once over all shifts: receipts + what waits at the end, whatever shift paid it.
            val waitingQr = valid.filter { it.parking == ParkedBills.Kind.QR && it.paidAt.let { p -> p == null || p > lastClose } && it.openedAt <= lastClose }.sumOf { it.sale.total }
            assertEquals("$ctx all shifts", paid.filter { it.paidAt!! <= lastClose }.sumOf { it.sale.total } + waitingQr, shifts.sumOf { it.grandTotal })
            assertEquals("$ctx shift pizzas", Qty.norm(valid.filter { it.parking != null || (it.paidAt ?: Long.MAX_VALUE) <= lastClose }.sumOf { it.pizzas }), Qty.norm(shifts.sumOf { it.pizzas!!.total }), 0.001)

            // --- Days: the days add up to the month, and each day equals Přehledy, Statistiky and Historie.
            val reports = (0 until days).map { d ->
                val date = first.plusDays(d.toLong()); val a = ms(date); val b = ms(date.plusDays(1))
                val r = Books.day(date, a, b, books)
                val p = Books.period(t(a), t(b - 1), a, b - 1, books)
                assertEquals("$ctx $date Přehledy", r.dayTotal, p.grandTotal)
                assertEquals("$ctx $date Přehledy receipts", r.total, p.total)
                assertEquals("$ctx $date pizzas", r.pizzas!!.total, p.pizzas!!.total, 0.001)
                assertEquals("$ctx $date parkings", r.parked, p.parked)
                // The ledger: what the parking screen shows for that day, line by line.
                ParkedBills.Kind.entries.forEach { k ->
                    val own = valid.filter { it.paidAt == null && it.parking == k && it.openedAt in a until b }
                    val line = r.parked.first { it.title == k.title }
                    assertEquals("$ctx $date $k", own.size to own.sumOf { it.sale.total }, line.count to line.total)
                }
                val stat = Statistics.of(books.filter { it.paidAt != null && it.openedAt in a until b }.map(::stat), date, date, zone)
                assertEquals("$ctx $date Statistiky", r.total, stat.revenue)
                assertEquals("$ctx $date payments", r.byPayment.filter { it.value != 0L }.mapKeys { it.key.label }, stat.byPayment.filter { it.amount != 0L }.associate { it.label to it.amount })
                assertEquals("$ctx $date payments sum", r.total, r.byPayment.values.sum())
                // Items and categories say the same as the receipts, up to the rounding of cash receipts to crowns.
                assertEquals("$ctx $date items = categories", r.items.sumOf { it.total }, r.byCategory.sumOf { it.total })
                assertTrue("$ctx $date items", kotlin.math.abs(r.items.sumOf { it.total } - r.total) <= 50L * (r.receiptCount + 1))
                // QR of the day: came + still missing = the QR lines of the receipts.
                val qr = paid.filter { it.openedAt in a until b && it.bank != null }.sumOf { it.bank!!.due }
                assertEquals("$ctx $date bank", qr, (r.transfers?.confirmed ?: 0) + (r.transfers?.waiting ?: 0))
                // The drawer explained: day close cash → cash that really came that day.
                val came = books.filter { it.paidAt != null && it.paidAt!! in a until b }.sumOf { it.cash + it.cashTip } -
                    books.filter { it.cancelledAt != null && it.cancelledAt!! in a until b }.sumOf { it.cash + it.cashTip }
                assertEquals("$ctx $date drawer", came, r.cash!!.received)
                assertEquals("$ctx $date cash line", r.byPayment[PaymentMethod.CASH] ?: 0L, r.cash!!.report)
                r
            }
            assertEquals("$ctx month receipts", paid.filter { it.openedAt in start until end }.sumOf { it.sale.total }, reports.sumOf { it.total })
            assertEquals("$ctx month period", reports.sumOf { it.dayTotal }, Books.period(t(start), t(end - 1), start, end - 1, books).grandTotal)
            // Days and shifts tell the same story about the whole month.
            val after = paid.filter { it.paidAt!! > lastClose && it.parking != ParkedBills.Kind.QR }.sumOf { it.sale.total }
            assertEquals("$ctx days = shifts", reports.sumOf { it.dayTotal }, shifts.sumOf { it.grandTotal } + after)

            // --- Bank: everything that arrived is on a receipt or in "Nepřiřazené platby", nothing vanished.
            val onBills = m.bills.sumOf { it.bankPaid }
            assertEquals("$ctx bank money", m.sent, onBills + m.unmatched)
        }
        println("Simulated $bills bills in $MONTHS months")
        assertTrue(bills > 3_000 * MONTHS)
    }

    /** The printed close of a shift and the same shift opened weeks later say the same, unless a bill was cancelled since. */
    @Test fun aShiftReadLaterEqualsThePrintedOne() {
        for (seed in 1..4) {
            val m = work(seed)
            val books = m.bills.filter { !it.void && it.cancelledAt == null }.map { it.book() }
            val gone = m.bills.filter { it.void || it.cancelledAt != null }.map { it.openedAt to (it.paidAt ?: Long.MAX_VALUE) }
            val spans = Books.spans(m.closes, m.opens) { _, _ -> null }
            spans.forEachIndexed { i, s ->
                if (gone.any { (o, p) -> o in s.countFrom..s.to!! || p in s.countFrom..s.to!! }) return@forEachIndexed
                val later = Books.shift(t(s.from), t(s.to!!), s.countFrom, s.to!!, books)
                assertEquals("seed $seed shift $i", m.printed[i].grandTotal, later.grandTotal)
                assertEquals("seed $seed shift $i", m.printed[i].pizzas!!.total, later.pizzas!!.total, 0.001)
            }
        }
    }

    @Test fun closingNeverOpensTheNextShift() {
        val spans = Books.spans(listOf(100L), listOf(10L)) { _, _ -> null }
        assertEquals(listOf(Books.Span(10, 100, 1, 0)), spans)
        // Sales after the close do not start a shift; the next opening counts them.
        assertEquals(Books.Span(200, null, 101), Books.spans(listOf(100L), listOf(10L, 200L)) { _, _ -> 150L }.last())
    }

    private fun stat(b: BookBill) = StatSale(b.paidAt!!, b.sale.total, b.tip, b.sale.payment, "", !b.valid, emptyList(), b.sale.refund, parts = b.sale.parts, dayAt = b.openedAt)
}
