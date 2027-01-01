package cz.flos.core

import cz.flos.core.bank.BankPollPolicy
import cz.flos.core.bank.CsobBc
import cz.flos.core.bank.IncomingPayment
import cz.flos.core.bank.MatchResult
import cz.flos.core.bank.PaymentMatcher
import cz.flos.core.bank.ExpectedPayment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class TenChangesTest {
    private fun cart(vararg items: Triple<String, Long, Int>) = items.fold(Cart()) { c, (n, p, v) -> c.add(n.hashCode().toLong(), n, p, VatRate.fromPercent(v), 1.0, 0) }

    @Test fun waitingBillKeepsTheBankAskedOften() {
        val now = 1_000_000_000L
        assertEquals(5 * 60_000L, BankPollPolicy.intervalMs(BankPollPolicy.Source.CSOB, now, null, now - 20 * 3_600_000L))
        assertEquals(60_000L, BankPollPolicy.intervalMs(BankPollPolicy.Source.CSOB, now, null, null, filePending = true))
        assertEquals("2026-12-01T00:00:00+01:00", CsobBc.earlier("2026-12-01T00:00:00+01:00", "2026-12-02T00:00:00+01:00"))
        assertEquals("2026-12-02T00:00:00+01:00", CsobBc.earlier("nonsense", "2026-12-02T00:00:00+01:00"))
    }

    @Test fun qrWithTipFindsItsReceipt() {
        val waiting = listOf(ExpectedPayment(1, "2026800001", 20000, createdAt = 1), ExpectedPayment(2, "2026800002", 20000, createdAt = 2, tip = 3000))
        val r = PaymentMatcher.match(IncomingPayment("a", 23000), waiting) { false }
        assertTrue(r.toString(), r is MatchResult.Paid && r.saleId == 2L)
    }

    @Test fun tipIsOutsideTheTotalAndTheChange() {
        val r = Receipt("2027-000001", LocalDateTime.of(2027, 1, 2, 12, 0), "Eva", cart(Triple("Pizza", 18050L, 12)), PaymentMethod.CASH, cashGiven = 30000, tip = 2000)
        assertEquals(18050L, r.total)
        assertEquals(30000L - r.cashDue - 2000, r.change)
        assertTrue(ReceiptLayout(32).layout(BusinessInfo("Firma"), r).any { it is ReceiptBlock.Line && it.text.startsWith("Spropitné") })
    }

    @Test fun unfinishedOrderComesBackAsItWas() {
        val base = cart(Triple("Pizza", 20000L, 12))
        val mine = base.add(7, "Pivo", 5000, VatRate.fromPercent(21), 2.0, 0)
        val a = AsideCart(1, 1, CartText.encode(mine), table = "5", orderId = 9, base = CartText.encode(base))
        assertEquals(listOf(a), AsideCarts.parse(AsideCarts.encode(listOf(a))))
        assertEquals(mine.total, a.resume(base).total)
        assertEquals(10000L, a.resume(null).total) // the bill was paid meanwhile: only what was added
        val grown = base.add(8, "Voda", 3000, VatRate.fromPercent(12), 1.0, 0)
        assertEquals(grown.total + 10000, a.resume(grown).total)
        assertEquals(emptyList<AsideCart>(), AsideCarts.parse("broken"))
    }

    @Test fun vatTableAndPaymentsHaveTheSameTotal() {
        val day = LocalDate.of(2026, 12, 31); val zone = ZoneId.of("Europe/Prague")
        val noon = day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        fun sale(c: Cart, m: PaymentMethod, at: Long = noon, day: Long = at, received: Long = c.total, refund: Boolean = false) =
            StatSale(at, received, 0, m, "Eva", false, emptyList(), refund, dayAt = day, vat = c.vatBreakdown())
        val food = cart(Triple("Pizza", 18050L, 12)); val beer = cart(Triple("Pivo", 5900L, 21))
        val s = Statistics.of(listOf(sale(food, PaymentMethod.CASH, received = 18100), sale(beer, PaymentMethod.CARD),
            sale(beer, PaymentMethod.QR_TRANSFER, at = noon + 86_400_000L, day = noon)), day, day, zone)
        assertEquals(listOf(21, 12), s.byVat.map { it.rate.percent })
        assertEquals(50L, s.rounding)
        assertEquals(s.revenue, s.byVat.sumOf { it.base + it.vat } + s.rounding)
        assertEquals(s.revenue, s.byPayment.sumOf { it.amount })
        assertEquals(1 to 5900L, s.paidLater to s.paidLaterAmount)
        val html = AccountantPage.html(BusinessInfo("A & B s.r.o.", ico = "05186617", vatPayer = true), "Hlavní", day, day, s, day)
        assertTrue(html, html.contains("A &amp; B s.r.o.") && html.contains("IČO: 05186617") && html.contains("Základ daně") && html.contains("31. 12. 2026"))
        assertFalse(html.contains("A & B"))
    }
}
