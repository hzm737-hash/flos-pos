package cz.flos.core

import org.junit.Assert.assertEquals
import org.junit.Test

class CartTest {
    @Test fun addsAndMergesSameProduct() {
        val c = Cart().add(1, "Káva", 6500, VatRate.REDUCED).add(1, "Káva", 6500, VatRate.REDUCED)
        assertEquals(1, c.items.size)
        assertEquals(2.0, c.itemCount, 1e-9)
        assertEquals(13000L, c.total)
    }

    @Test fun vatBreakdownMatchesTotalWithDiscount() {
        val c = Cart()
            .add(1, "Káva", 6500, VatRate.REDUCED, 3.0)
            .add(2, "Dort", 8900, VatRate.REDUCED)
            .add(3, "Pivo", 5900, VatRate.STANDARD, 2.0)
            .setDiscount(10)
        val vat = c.vatBreakdown()
        assertEquals(c.total, vat.sumOf { it.gross })
        vat.forEach { assertEquals(it.gross, it.base + it.vat) }
    }

    @Test fun lineTotalsAddUpToTheTotal() {
        val c = Cart()
            .add(1, "Káva", 3333, VatRate.REDUCED)
            .add(2, "Dort", 3333, VatRate.REDUCED)
            .add(3, "Pivo", 5901, VatRate.STANDARD)
            .setLineDiscount(2, 7).setDiscount(15)
        assertEquals(c.total, c.lineTotals.sum())
        assertEquals(3, c.lineTotals.size)
        // A refund (negative pieces) adds up too; without a discount nothing changes.
        val back = c.copy(items = c.items.map { it.copy(quantity = -it.quantity) })
        assertEquals(back.total, back.lineTotals.sum())
        assertEquals(listOf(3333L, 3333L, 5488L), c.copy(discountPercent = 0).lineTotals)
        assertEquals(listOf(0L, 0L, 0L), c.copy(discountPercent = 100).lineTotals)
    }

    @Test fun withoutKeepsOnlyWhatWasAdded() {
        val bill = Cart().add(1, "Pizza", 20000, VatRate.REDUCED, 2.0).add(2, "Cola", 5000, VatRate.STANDARD)
        assertEquals(true, bill.without(bill).isEmpty())
        val more = bill.add(1, "Pizza", 20000, VatRate.REDUCED).add(3, "Pivo", 6000, VatRate.STANDARD)
        val rest = more.without(bill)
        assertEquals(listOf("Pizza" to 1.0, "Pivo" to 1.0), rest.items.map { it.name to it.quantity })
        // The same dish on two lines is taken out only as many times as it was paid.
        val twice = Cart(bill.items + bill.items)
        assertEquals(bill.total, twice.without(bill).total)
    }

    @Test fun vatSplit() {
        val v = Vat.split(12100, VatRate.STANDARD)
        assertEquals(10000L, v.base)
        assertEquals(2100L, v.vat)
    }
}
