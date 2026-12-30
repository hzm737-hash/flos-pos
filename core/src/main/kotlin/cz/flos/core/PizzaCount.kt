package cz.flos.core

/**
 * How many pizzas were made: on the paid receipts and on the bills still waiting in each parking.
 * Only items of the pizza categories count (delivery, extras, drinks, gelato are left out); a half counts 0.5.
 */
data class PizzaCount(val sold: Double = 0.0, val parkedQr: Double = 0.0, val parkedCash: Double = 0.0,
    /** Paid now, but an earlier shift already counted them while the bill was parked: shown, not in [total]. */
    val countedBefore: Double = 0.0) {
    val total: Double get() = Qty.norm(sold + parkedQr + parkedCash)
    val isEmpty: Boolean get() = sold == 0.0 && parkedQr == 0.0 && parkedCash == 0.0

    /** "Pizzy" block for the printed close: the total, then each part. */
    fun blocks(l: ReceiptLayout, soldLabel: String = "Zaplacené účtenky"): List<ReceiptBlock> = buildList {
        add(ReceiptBlock.Separator)
        add(ReceiptBlock.Line(l.twoCol("PIZZY CELKEM", Qty.format(total) + " ks"), bold = true))
        add(ReceiptBlock.Line(l.twoCol("  $soldLabel", Qty.format(sold) + " ks")))
        add(ReceiptBlock.Line(l.twoCol("  Parkoviště QR – čeká", Qty.format(parkedQr) + " ks")))
        add(ReceiptBlock.Line(l.twoCol("  Parkoviště Hotově – čeká", Qty.format(parkedCash) + " ks")))
        if (countedBefore != 0.0) add(ReceiptBlock.Line(l.twoCol("  Z dřívější směny – nezapočteno", Qty.format(countedBefore) + " ks")))
    }

    /** The same as rows for the Excel export. */
    fun rows(soldLabel: String = "Zaplacené účtenky"): List<Pair<String, String>> = listOf(
        "Pizzy celkem" to Qty.format(total),
        soldLabel to Qty.format(sold),
        "Parkoviště QR – čeká" to Qty.format(parkedQr),
        "Parkoviště Hotově – čeká" to Qty.format(parkedCash),
    ) + if (countedBefore != 0.0) listOf("Z dřívější směny – nezapočteno" to Qty.format(countedBefore)) else emptyList()

    companion object {
        /** A category counts as pizza when its name says so (Pizza, Focaccia pizza, Základ mozzarella…). */
        fun looksLikePizza(category: String): Boolean {
            val n = category.lowercase()
            return "pizz" in n || "focaccia" in n || "mozzarella" in n
        }
    }
}
