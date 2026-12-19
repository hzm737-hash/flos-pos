package cz.flos.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PizzaCountTest {
    @Test fun pizzaCategoriesByName() {
        assertTrue(PizzaCount.looksLikePizza("Pizza"))
        assertTrue(PizzaCount.looksLikePizza("Focaccia pizza"))
        assertTrue(PizzaCount.looksLikePizza("Základ mozzarella Fior di latte"))
        assertFalse(PizzaCount.looksLikePizza("Přísady"))
        assertFalse(PizzaCount.looksLikePizza("Doprava"))
    }

    @Test fun totalAndPrintedLines() {
        val p = PizzaCount(sold = 30.5, parkedQr = 1.0, parkedCash = 20.0)
        assertEquals(51.5, p.total, 0.0)
        val r = DailyReport.of(LocalDate.of(2026, 12, 19), emptyList()).copy(pizzas = p)
        val text = ReceiptLayout.toPlainText(r.layout(BusinessInfo(name = "Test"), 40), 40)
        assertTrue(text, text.contains("PIZZY CELKEM"))
        assertTrue(text, text.contains("Parkoviště Hotově – čeká"))
        assertTrue(r.csv().contains("Pizzy celkem"))
    }
}
