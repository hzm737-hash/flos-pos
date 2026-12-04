package cz.flos.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KitchenTicketTest {
    @Test fun ticketBigNoPricesGrouped() {
        val p = PrinterProfile("k1", "Kuchyně", categories = listOf("Pizza"))
        assertTrue(p.takes("pizza")); assertFalse(p.takes("Nápoje"))
        val text = ReceiptLayout.toPlainText(KitchenTicket.layout(p, "Obj. 12", listOf(
            TicketLine("25. Tutta Fresca · bez cibule", 2.0, "Pizza", 28000),
            TicketLine("½ 3. Diavola + ½ 1. Margherita", 1.0, "Pizza", 18000),
            TicketLine("Tiramisu", -1.0, "Dezerty", change = "STORNO"),
        ), table = "4", waiter = "Eva", time = "18:30"), 32)
        assertTrue(text, "2x Tutta Fresca" in text)
        assertTrue(text, "! bez cibule" in text)
        assertTrue(text, "PŮL NA PŮL" in text && "½ Diavola" in text)
        assertTrue(text, "STORNO 1x" in text && "Tiramisu" in text)
        assertTrue(text, "STŮL 4" in text && "— DEZERTY —" in text)
        assertFalse(text, "280,00" in text)
        val list = listOf(p, PrinterProfile("b", "Bar", role = PrinterProfile.BAR))
        assertEquals(list, PrinterProfile.parse(PrinterProfile.encode(list)))
    }
}
