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
