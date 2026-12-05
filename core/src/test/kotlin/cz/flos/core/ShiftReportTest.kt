package cz.flos.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class ShiftReportTest {
    private val day = LocalDateTime.of(2026, 12, 5, 0, 0)

    @Test
    fun hoursVatStornoRefundsAndCash() {
        val r = ShiftReport.of(day.withHour(10), day.withHour(22), listOf(
            ShiftSale(24000, PaymentMethod.CASH, at = day.withHour(12).withMinute(30), cashier = "Eva",
                items = listOf(ShiftItem("Margherita", 1.0, 22400, VatRate.REDUCED), ShiftItem("Voda", 1.0, 1600, VatRate.STANDARD))),
            ShiftSale(11200, PaymentMethod.CARD, at = day.withHour(18), cashier = "Eva", items = listOf(ShiftItem("Margherita", 0.5, 11200, VatRate.REDUCED))),
            ShiftSale(-11200, PaymentMethod.CARD, at = day.withHour(19), refund = true, items = listOf(ShiftItem("Margherita", -0.5, -11200, VatRate.REDUCED))),
            ShiftSale(5000, PaymentMethod.CASH, at = day.withHour(13), cancelled = true, items = listOf(ShiftItem("Pivo", 1.0, 5000, VatRate.STANDARD))),
        ), cashMoves = listOf(ShiftCashMove(day.withHour(11), "Výběr", -10000, "mléko")),
            cash = ShiftCash(day.withHour(10), 200000, day.withHour(22), 214000, 214000))

        assertEquals(24000L, r.byHour[12])
        assertEquals(11200L, r.byHour[18])
        assertEquals(-11200L, r.byHour[19])
        assertEquals(0L, r.byHour[13]) // cancelled sale is not counted
        assertEquals(24000L, r.total)
        assertEquals(2, r.receipts)
        assertEquals(1.0, r.cancelled.count, 0.0)
        assertEquals(5000L, r.cancelled.total)
        assertEquals(-11200L, r.refunds.total)
        assertEquals(17600L, r.average) // (24000 + 11200) / 2
        val reduced = r.vat.first { it.rate == VatRate.REDUCED }
        assertEquals(22400L, reduced.gross)
        assertEquals(20000L, reduced.base)
        assertEquals(listOf("Eva"), r.byCashier.map { it.label })
    }

    @Test
    fun csvKeepsFormulasAsText() {
        val r = ShiftReport.of(day, null, listOf(ShiftSale(1000, PaymentMethod.CASH, at = day.withHour(9),
            items = listOf(ShiftItem("=HYPERLINK(\"x\")", 1.0, 1000, VatRate.STANDARD)))),
            cashMoves = listOf(ShiftCashMove(day, "Výběr", -500, "-oprava")))
        val csv = r.csv()
        assertTrue(csv, csv.contains("\"'=HYPERLINK(\"\"x\"\")\""))
        assertTrue(csv, csv.contains("'-oprava"))
        assertTrue(csv, csv.contains(";-5,00;"))
    }
}
