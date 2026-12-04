package cz.flos.core

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** One sold line, reduced to what the shift report needs. [gross] in haléře after discounts. */
data class ShiftItem(val name: String, val qty: Double, val gross: Long, val vat: VatRate, val category: String = "")

/** A finished sale of the shift. */
data class ShiftSale(
    val total: Long,
    val payment: PaymentMethod,
    val parts: List<PaymentPart> = emptyList(),
    val cancelled: Boolean = false,
    val items: List<ShiftItem> = emptyList(),
)

/**
 * The closing report of one shift (Uzávěrka podle směny): sales by document type, by payment method,
 * the items sold (cancelled pieces counted apart), and by category. Amounts in haléře.
 */
data class ShiftReport(
    val from: LocalDateTime,
    val to: LocalDateTime?,
    val byDocument: List<Row>,
    val byPayment: List<Row>,
    val items: List<ItemRow>,
    val byCategory: List<Row>,
    val total: Long,
) {
    data class Row(val label: String, val count: Double, val total: Long)
    data class ItemRow(val name: String, val qty: Double, val storno: Double, val vat: VatRate, val total: Long)

    companion object {
        fun of(from: LocalDateTime, to: LocalDateTime?, sales: List<ShiftSale>): ShiftReport {
            val live = sales.filter { !it.cancelled }
            val docs = live.groupBy { if (it.payment == PaymentMethod.INVOICE) "Faktura" else "Účtenka" }
                .map { (k, v) -> Row("$k (CZK)", v.size.toDouble(), v.sumOf { it.total }) }.sortedByDescending { it.total }
            val pay = mutableMapOf<PaymentMethod, Pair<Int, Long>>()
            for (s in live) {
                val parts = s.parts.ifEmpty { listOf(PaymentPart(s.payment, s.total)) }
                for (p in parts) { val (c, t) = pay[p.method] ?: (0 to 0L); pay[p.method] = (c + 1) to (t + p.amount) }
            }
            val byPay = pay.entries.map { (m, v) -> Row(m.label, v.first.toDouble(), v.second) }.sortedByDescending { it.total }
            val key = { i: ShiftItem -> PrintNames.clean(LineNote.split(i.name).first) to i.vat }
            val sold = live.flatMap { it.items }.groupBy(key)
            val storno = sales.filter { it.cancelled }.flatMap { it.items }.groupBy(key)
            val items = (sold.keys + storno.keys).map { k ->
                val l = sold[k].orEmpty()
                ItemRow(k.first, Qty.norm(l.sumOf { it.qty }), Qty.norm(storno[k].orEmpty().sumOf { it.qty }), k.second, l.sumOf { it.gross })
            }.sortedWith(compareByDescending<ItemRow> { it.qty }.thenBy { it.name })
            val cats = live.flatMap { it.items }.groupBy { it.category.ifBlank { "Bez kategorie" } }
                .map { (k, v) -> Row(k, Qty.norm(v.sumOf { it.qty }), v.sumOf { it.gross }) }.sortedByDescending { it.total }
            return ShiftReport(from, to, docs, byPay, items, cats, live.sumOf { it.total })
        }
    }

    /** The report on paper, in the same sections as on the screen. */
    fun layout(business: BusinessInfo, width: Int): List<ReceiptBlock> {
        val l = ReceiptLayout(width)
        val fmt = DateTimeFormatter.ofPattern("d.M.yyyy HH:mm")
        fun section(title: String, rows: List<Row>, count: Boolean = true) = buildList {
            add(ReceiptBlock.Separator)
            add(ReceiptBlock.Line(title, bold = true))
            rows.forEach { r -> add(ReceiptBlock.Line(l.twoCol(r.label + if (count) " (" + Qty.format(r.count) + ")" else "", Money.format(r.total)))) }
        }
        return buildList {
            add(ReceiptBlock.Line(business.name, Align.CENTER, bold = true))
            add(ReceiptBlock.Line("UZÁVĚRKA SMĚNY", Align.CENTER, bold = true, large = true))
            add(ReceiptBlock.Line("Od: " + from.format(fmt)))
            add(ReceiptBlock.Line("Do: " + (to?.format(fmt) ?: "otevřená")))
            addAll(section("Podle typu dokladu", byDocument))
            addAll(section("Podle způsobu platby", byPayment))
            add(ReceiptBlock.Separator)
            add(ReceiptBlock.Line("Prodané položky", bold = true))
            items.forEach { i ->
                ReceiptLayout.wrap(i.name, width).forEach { add(ReceiptBlock.Line(it)) }
                add(ReceiptBlock.Line(l.twoCol("  " + Qty.format(i.qty) + " ks" + (if (i.storno > 0) ", storno " + Qty.format(i.storno) else "") + "  " + i.vat.label, Money.format(i.total, ""))))
            }
            addAll(section("Podle kategorie", byCategory))
            add(ReceiptBlock.Separator)
            add(ReceiptBlock.Line(l.twoCol("CELKEM", Money.format(total)), bold = true))
            add(ReceiptBlock.Feed(3))
        }
    }
}
