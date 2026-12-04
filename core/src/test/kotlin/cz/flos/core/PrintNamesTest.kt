package cz.flos.core

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrintNamesTest {
    @Test fun numbersLeftOut() {
        assertEquals("Tutta Fresca", PrintNames.clean("25. Tutta Fresca"))
        assertEquals("½ Diavola + ½ Margherita + Rukola (½ Margherita)", PrintNames.clean("½ 3. Diavola + ½ 1. Margherita + Rukola (½ 1. Margherita)"))
        assertEquals("Coca-Cola 0,5 l", PrintNames.clean("Coca-Cola 0,5 l"))
        assertEquals("2024", PrintNames.clean("2024"))
    }

    @Test fun halfHalfParsed() {
        val l = WebOrderLine(3, "Diavola", half = 1, halfName = "Margherita", qty = 1, note = "bez cibule",
            extras = listOf(WebExtra("Burrata", 60), WebExtra("Rukola", 20, half = 2), WebExtra("Chilli", 10, half = 1)))
        val h = PrintNames.halfHalf(WebOrders.lineName(l))!!
        assertEquals("Diavola", h.first); assertEquals("Margherita", h.second)
        assertEquals(listOf("Chilli"), h.firstExtras); assertEquals(listOf("Rukola"), h.secondExtras)
        assertEquals(listOf("Burrata"), h.wholeExtras); assertEquals("bez cibule", h.note)
        assertNull(PrintNames.halfHalf("Margherita"))
        assertNull(PrintNames.halfHalf("½ porce Margherita"))
    }

    @Test fun receiptPrintsOneBlockPerPizza() {
        val name = WebOrders.lineName(WebOrderLine(3, "3. Diavola", half = 1, halfName = "1. Margherita", qty = 1,
            extras = listOf(WebExtra("Rukola", 20, half = 2))), "3. Diavola", "1. Margherita")
        val cart = Cart().add(1, name, 18000, VatRate.REDUCED).add(2, "25. Tutta Fresca", 20000, VatRate.REDUCED, 2.0)
        val biz = BusinessInfo("Pizza", vatPayer = true, style = ReceiptStyle(modern = true, stripNumbers = true, tillName = "Hlavní"))
        val r = Receipt("2026-000123", LocalDateTime.of(2026, 12, 4, 13, 45), "Eva", cart, PaymentMethod.CASH, copy = true)
        val text = ReceiptLayout.toPlainText(ReceiptLayout(32).layout(biz, r), 32)
        assertTrue(text, "PIZZA PŮL NA PŮL" in text)
        assertTrue(text, "  ½ Diavola" in text && "  ½ Margherita" in text && "    + Rukola" in text)
        assertTrue(text, "Tutta Fresca" in text && "25." !in text)
        assertTrue(text, "2 ks x 200,00" in text)
        assertTrue(text, "KOPIE" in text && "Účtenka č. 2026-000123" in text && "Hlavní" in text)
        assertTrue(text, "Číslo: 2026-000123" in text) // never cut
        assertTrue(text, "Celkem bez DPH" in text)
        assertFalse("PIZZA PŮL NA PŮL\n" in ReceiptLayout.toPlainText(ReceiptLayout(32).layout(BusinessInfo("P"), r.copy(cart = Cart().add(1, "Cola", 100, VatRate.STANDARD))), 32))
    }

    @Test fun twoHalfPizzasHaveOneGapBetween() {
        val a = WebOrders.lineName(WebOrderLine(3, "Diavola", half = 1, halfName = "Margherita", qty = 1), "Diavola", "Margherita")
        val b = WebOrders.lineName(WebOrderLine(4, "Funghi", half = 1, halfName = "Tonno", qty = 1), "Funghi", "Tonno")
        val r = Receipt("2026-000124", LocalDateTime.of(2026, 12, 4, 13, 45), "", Cart().add(1, a, 18000, VatRate.REDUCED).add(2, b, 19000, VatRate.REDUCED),
            PaymentMethod.CASH)
        val text = ReceiptLayout.toPlainText(ReceiptLayout(32).layout(BusinessInfo("P", style = ReceiptStyle(modern = true)), r), 32)
        assertEquals(text, 2, Regex("PIZZA PŮL NA PŮL").findAll(text).count())
        assertFalse(text, Regex("""½ Margherita\s*\n\s*\n\s*\n""").containsMatchIn(text))
    }

    @Test fun kitchenLines() {
        val k = PrintNames.kitchenLines("½ 3. Diavola + ½ 1. Margherita", 32)
        assertEquals(listOf("PŮL NA PŮL", "  ½ Diavola", "  ½ Margherita"), k)
    }
}
