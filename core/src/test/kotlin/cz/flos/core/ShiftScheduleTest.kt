package cz.flos.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class ShiftScheduleTest {
    @Test fun shiftReportSections() {
        val sales = listOf(
            ShiftSale(28000, PaymentMethod.CASH, items = listOf(ShiftItem("25. Tutta Fresca", 2.0, 28000, VatRate.REDUCED, "Pizza"))),
            ShiftSale(20000, PaymentMethod.CASH, parts = listOf(PaymentPart(PaymentMethod.CASH, 5000), PaymentPart(PaymentMethod.QR_TRANSFER, 15000)),
                items = listOf(ShiftItem("Cola", 0.5, 20000, VatRate.STANDARD, "Nápoje"))),
            ShiftSale(14000, PaymentMethod.CASH, cancelled = true, items = listOf(ShiftItem("25. Tutta Fresca", 1.0, 14000, VatRate.REDUCED, "Pizza"))),
            ShiftSale(10000, PaymentMethod.INVOICE, items = listOf(ShiftItem("Catering", 1.0, 10000, VatRate.REDUCED))),
        )
        val r = ShiftReport.of(LocalDateTime.of(2026, 12, 4, 10, 0), null, sales)
        assertEquals(58000, r.total)
        assertEquals(33000L, r.byPayment.first { it.label == PaymentMethod.CASH.label }.total)
        assertEquals(15000L, r.byPayment.first { it.label == PaymentMethod.QR_TRANSFER.label }.total)
        val tutta = r.items.first { it.name == "Tutta Fresca" }
        assertEquals(2.0, tutta.qty, 0.0); assertEquals(1.0, tutta.storno, 0.0)
        assertEquals(listOf("Účtenka (CZK)", "Faktura (CZK)"), r.byDocument.map { it.label })
        assertTrue(r.byCategory.any { it.label == "Bez kategorie" })
        val text = ReceiptLayout.toPlainText(r.layout(BusinessInfo("Fresca"), 32), 32)
        assertTrue(text, "UZÁVĚRKA SMĚNY" in text && "storno 1" in text)
    }

    @Test fun scheduleEditAndChanges() {
        val mon = StaffSchedule.monday(LocalDate.of(2026, 12, 9))
        assertEquals(LocalDate.of(2026, 12, 7), mon)
        var s = StaffSchedule().set(mon, "Eva", "10:00", "18:00", now = 1).set(mon.plusDays(1), "Jan", "16:00", "22:00", now = 2)
        assertEquals(2, s.week(mon).size)
        s = s.markShared(mon, 3)
        assertTrue(s.changedSinceShared(mon).isEmpty())
        s = s.set(mon, "Eva", "11:00", "18:00", now = 4).set(mon.plusDays(1), "Jan", "", "", now = 5)
        assertEquals(setOf(mon.toString() to "Eva", mon.plusDays(1).toString() to "Jan"), s.changedSinceShared(mon))
        assertEquals(s, StaffSchedule.parse(StaffSchedule.encode(s)))
        assertEquals("09:30", StaffSchedule.time("9.30")); assertEquals(null, StaffSchedule.time("25:00"))
        assertTrue(StaffSchedule.text(s, mon, "Rozpis").contains("Po 7.12.: Eva 11:00–18:00"))
    }
}
