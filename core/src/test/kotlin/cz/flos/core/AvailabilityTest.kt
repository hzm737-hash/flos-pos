package cz.flos.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AvailabilityTest {
    private val now = 1_765_000_000_000L

    @Test fun menuNumberAndName() {
        assertEquals(25, Availability.number("25. Tutta Fresca"))
        assertEquals("Tutta Fresca", Availability.withoutNumber("25. Tutta Fresca"))
        assertEquals("Margherita", Availability.withoutNumber("Margherita"))
        assertEquals("burrata", Availability.key(" Burráta "))
        assertEquals("tutta fresca", Availability.key("25. Tutta Fresca"))
    }

    @Test fun todayComesBackAtMidnight() {
        var s = Availability.setProduct(SoldOut(), 7, "17. Prosciutto", off = true, today = true, now = now)
        assertTrue(s.productOff(7, now))
        assertEquals(17, s.items.single().number)
        val midnight = Availability.endOfToday(now)
        assertFalse(s.productOff(7, midnight))
        s = Availability.setProduct(s, 7, "17. Prosciutto", off = false, today = false, now = now)
        assertTrue(s.items.isEmpty())
    }

    @Test fun webOrderWithSoldOutDishAndExtra() {
        var s = Availability.setProduct(SoldOut(), 7, "17. Prosciutto", off = true, today = false, now = now)
        s = Availability.setExtra(s, "Burrata", off = true, today = false, now = now)
        val order = WebOrder(WebOrders.DELIVERY, listOf(
            WebOrderLine(3, "Margherita", qty = 1, extras = listOf(WebExtra("burrata", 60))),
            WebOrderLine(9, "Diavola", half = 17, halfName = "Prosciutto", qty = 1),
        ))
        assertEquals(listOf("burrata", "Prosciutto"), Availability.soldOutIn(order, s, now))
        val ok = WebOrder(WebOrders.PICKUP, listOf(WebOrderLine(3, "Margherita", qty = 2)))
        assertTrue(Availability.soldOutIn(ok, s, now).isEmpty())
    }

    @Test fun tableOrderAndMenuPage() {
        val s = Availability.setExtra(Availability.setProduct(SoldOut(), 2, "Tiramisu", true, false, now), "Burrata", true, false, now)
        val menu = MenuData("Pizza", categories = listOf(MenuCategory("Pizza", listOf(
            MenuItem("Margherita", 15000, id = 1, options = "Přísady*: Burrata +60, Šunka +40"),
            MenuItem("Tiramisu", 9000, id = 2),
        ))), ordering = true)
        val guest = GuestOrder("4", "k", listOf(GuestOrderLine(1, 1, listOf(listOf(0))), GuestOrderLine(2, 1)))
        assertEquals(listOf("Burrata", "Tiramisu"), Availability.soldOutIn(guest, menu, s, now))
        val shown = Availability.applyTo(menu, s, now)
        assertTrue(shown.categories[0].items[1].soldOut)
        assertFalse(shown.categories[0].items[0].soldOut)
        val html = MenuPage.html(shown, "4", "k", "slug")
        assertTrue(html.contains("Vyprodáno"))
        assertTrue(html.contains("\"x\":true"))
    }
}
