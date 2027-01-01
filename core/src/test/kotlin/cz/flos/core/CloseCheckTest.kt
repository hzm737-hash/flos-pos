package cz.flos.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** Bills that cross a day or a shift: every crown is counted once and the drawer can be explained. */
class CloseCheckTest {
    // Day 1 = 0..99, day 2 = 100..199.
    private val receipts = listOf(
        CashReceipt(openedAt = 10, paidAt = 10, cash = 100_00, tip = 5_00),
        CashReceipt(openedAt = 20, paidAt = 120, cash = 200_00),                     // parked on day 1, paid on day 2
        CashReceipt(openedAt = 30, paidAt = 30, cancelledAt = 130, cash = 50_00),    // cancelled the day after
        CashReceipt(openedAt = 40, paidAt = 40, cancelledAt = 45, cash = 70_00),     // cancelled the same day
        CashReceipt(openedAt = 110, paidAt = 110, cash = 300_00),
    )

    @Test fun cashOfTheDayExplainsTheDrawer() {
        val one = DayCash.of(receipts, 0, 100)
        assertEquals(300_00L, one.report)
        assertEquals(200_00L, one.later)
        assertEquals(155_00L, one.received) // 100 + 5 tip + 50 that was still valid that evening
        val two = DayCash.of(receipts, 100, 200)
        assertEquals(300_00L, two.report)
        assertEquals(200_00L, two.older)
        assertEquals(-50_00L, two.stornos)
        assertEquals(450_00L, two.received)
        // The rows shown always add up to the result.
        for (d in listOf(one, two)) assertEquals(d.received, d.rows().sumOf { it.second })
        // Both days together: exactly the valid cash and tips.
        assertEquals(605_00L, one.received + two.received)
    }

    @Test fun parkedQrIsCountedOnceOverTwoShifts() {
        val qr = ParkedMoney(openedAt = 50, paidAt = 150, kind = ParkedBills.Kind.QR, total = 1000_00)
        val cash = ParkedMoney(openedAt = 60, paidAt = 160, kind = ParkedBills.Kind.CASH, total = 400_00)
        val bills = listOf(qr, cash)
        fun shift(from: Long, to: Long): ShiftReport {
            val paid = bills.filter { it.paidAt!! in from..to }
            val before = bills.filter { it.countedBefore(from, to) }
            return ShiftReport.of(LocalDateTime.now(), LocalDateTime.now(), paid.map { ShiftSale(it.total, PaymentMethod.CASH) }).copy(
                parked = ParkedMoney.waiting(bills, from, to),
                countedBefore = ShiftReport.Row(ShiftReport.COUNTED_BEFORE, before.size.toDouble(), before.sumOf { it.total }))
        }
        val first = shift(1, 100)
        val second = shift(101, 200)
        assertEquals(1000_00L, first.grandTotal)
        assertEquals(1400_00L, second.total)
        assertEquals(400_00L, second.grandTotal)
        assertEquals(1400_00L, first.grandTotal + second.grandTotal)
        val text = ReceiptLayout.toPlainText(second.closeBlocks(ReceiptLayout(48)), 48)
        assertTrue(text, text.contains("započteno v dřívější směně"))
    }

    @Test fun splitPartOfAParkedBillAddsMoneyNotABill() {
        val line = ParkedMoney.waiting(listOf(
            ParkedMoney(50, null, ParkedBills.Kind.QR, 600_00),
            ParkedMoney(50, 150, ParkedBills.Kind.QR, 400_00, part = true)), 1, 100).first()
        assertEquals(1, line.count)
        assertEquals(1000_00L, line.total)
    }

    @Test fun dayCloseShowsDrawerCheckAndOpenOrders() {
        val r = DailyReport.of(LocalDate.of(2026, 12, 30), emptyList())
            .copy(cash = DayCash.of(receipts, 100, 200), openOrders = ParkedLine("Nezaplacené objednávky", 2, 500_00))
        val text = ReceiptLayout.toPlainText(r.layout(BusinessInfo(name = "Test"), 48), 48)
        assertTrue(text, text.contains("Přišlo v hotovosti"))
        assertTrue(text, text.contains("Nezaplacené objednávky (2)"))
        assertEquals(0L, r.dayTotal) // open orders are in no total
        assertTrue(r.csv(), r.csv().contains("Přišlo v hotovosti;450,00"))
    }
}
