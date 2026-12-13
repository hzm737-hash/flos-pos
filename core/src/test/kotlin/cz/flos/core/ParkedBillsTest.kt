package cz.flos.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParkedBillsTest {
    @Test fun labelAndVariableSymbol() {
        assertEquals("P-0007", ParkedBills.label(7))
        assertEquals("P-12345", ParkedBills.label(12345))
        assertEquals("2026900007", ParkedBills.variableSymbol(2026, 7))
        assertEquals(10, ParkedBills.variableSymbol(2026, 99_999).length)
        assertEquals("2026800012", ParkedBills.paymentSymbol(2026, 12))
        assertEquals("Q-0007", ParkedBills.label(ParkedBills.Kind.QR, 7))
        assertEquals("C-0012", ParkedBills.label(ParkedBills.Kind.CASH, 12))
        assertEquals("2026900007", ParkedBills.variableSymbol(ParkedBills.Kind.QR, 2026, 7))
        assertEquals("2026700012", ParkedBills.variableSymbol(ParkedBills.Kind.CASH, 2026, 12))
        assertEquals(ParkedBills.Kind.QR, ParkedBills.Kind.of(null))
        assertEquals(ParkedBills.Kind.CASH, ParkedBills.Kind.of("CASH"))
        assertEquals(10, ParkedBills.paymentSymbol(2026, 123_456).length)
    }

    @Test fun parseTypedNumber() {
        assertEquals(7, ParkedBills.parse("P-0007"))
        assertEquals(7, ParkedBills.parse("p7"))
        assertEquals(12, ParkedBills.parse(" 12 "))
        assertNull(ParkedBills.parse("P-"))
    }

    @Test fun preBillShowsParkedNumber() {
        val cart = Cart().add(1, "Margherita", 15000, VatRate.REDUCED)
        val r = Receipt("P-0007", java.time.LocalDateTime.of(2026, 12, 5, 18, 0), "", cart, PaymentMethod.CARD, kind = DocumentKind.PRE_BILL)
        val text = ReceiptLayout.toPlainText(ReceiptLayout(32).layout(BusinessInfo(name = "Test"), r), 32)
        assertTrue(text.contains("PŘEDBĚŽNÝ ÚČET P-0007"))
    }
}

class DailyReportCsvTest {
    @Test fun dayCloseCsvHasPaymentsAndBothParkings() {
        val r = DailyReport(
            date = java.time.LocalDate.of(2026, 12, 8), receiptCount = 3, cancelledCount = 0, total = 45_000,
            byPayment = mapOf(PaymentMethod.CASH to 30_000L, PaymentMethod.entries.last() to 15_000L), byVat = emptyList(),
            parked = listOf(ParkedLine("Parkoviště QR", 2, 64_000), ParkedLine("Parkoviště Hotově", 0, 0)),
        )
        val csv = r.csv()
        assertTrue(csv.startsWith("Denní uzávěrka;8.12.2026\r\n"))
        assertTrue(csv, csv.contains("TRŽBA CELKEM;450,00\r\n"))
        assertTrue(csv, csv.contains("Parkoviště QR;2;640,00;ne\r\n"))
        assertTrue(csv, csv.contains("Parkoviště Hotově;0;0,00;ne\r\n"))
    }
}

class DayCloseTotalsTest {
    @Test fun parkedQrCountsInTheDayParkedCashOnlyShown() {
        val r = DailyReport(
            date = java.time.LocalDate.of(2026, 12, 13), receiptCount = 2, cancelledCount = 0, total = 50_000,
            byPayment = mapOf(PaymentMethod.CASH to 50_000L), byVat = emptyList(),
            parked = listOf(ParkedLine("Parkoviště QR", 1, 30_000, counted = true), ParkedLine("Parkoviště Hotově", 2, 40_000)),
            items = listOf(ShiftReport.ItemRow("Margherita", 3.0, 0.0, VatRate.REDUCED, 50_000)),
            olderPaidCount = 1, olderPaid = 25_000,
        )
        assertEquals(80_000L, r.dayTotal)
        val text = ReceiptLayout.toPlainText(r.layout(BusinessInfo(name = "Test"), 40), 40)
        assertTrue(text, text.contains("CELKEM ZA DEN"))
        assertTrue(text, text.contains("3 ks"))
        assertTrue(text, text.contains("Doplaceno dnes za starší účty"))
        val csv = r.csv()
        assertTrue(csv, csv.contains("CELKEM ZA DEN;800,00\r\n"))
        assertTrue(csv, csv.contains("Parkoviště QR;1;300,00;ano\r\n"))
    }
}
