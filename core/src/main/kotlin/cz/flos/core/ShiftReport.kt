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
    /** When the sale was paid (the hours chart); null = unknown. */
    val at: LocalDateTime? = null,
    /** A refund of an earlier receipt (its total is below zero). */
    val refund: Boolean = false,
    val cashier: String = "",
    /** Service type: Na místě, S sebou, Rozvoz… */
    val service: String = "",
)

/** Money put into or taken out of the drawer during the shift ([kind] = Vklad, Výběr, Počáteční stav). */
data class ShiftCashMove(val at: LocalDateTime, val kind: String, val amount: Long, val note: String = "")

/** Opening and closing of the cash box: change money at the start, cash counted at the end. */
data class ShiftCash(val openedAt: LocalDateTime?, val float: Long?, val closedAt: LocalDateTime?, val counted: Long?, val expected: Long?)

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
    /** Sales per hour of the day, 24 values (hour 0 to 23). */
    val byHour: List<Long> = List(24) { 0L },
    /** VAT recapitulation: base, VAT and total per rate. */
    val vat: List<VatLine> = emptyList(),
    val receipts: Int = 0,
    val cancelled: Row = Row("Storno", 0.0, 0),
    val refunds: Row = Row("Refundace", 0.0, 0),
    val byCashier: List<Row> = emptyList(),
    val byService: List<Row> = emptyList(),
    val cashMoves: List<ShiftCashMove> = emptyList(),
    val cash: ShiftCash? = null,
    /** Parked bills still unpaid: Parkoviště QR is counted in [grandTotal], Parkoviště Hotově only shown. Not part of [total]. */
    val parked: List<ParkedLine> = emptyList(),
    /** Items on the parked bills of the period still waiting for payment. */
    val parkedItems: List<ItemRow> = emptyList(),
    /** Pizzas made in the period: paid receipts and the period's bills still waiting in each parking. */
    val pizzas: PizzaCount? = null,
    /** Receipts of the period for Parkoviště QR bills an earlier close already counted as waiting: not counted again in [grandTotal]. */
    val countedBefore: Row = Row(COUNTED_BEFORE, 0.0, 0),
    /** Orders and tables with no receipt yet: only shown, in no total. */
    val openOrders: ParkedLine? = null,
) {
    /**
     * The receipts plus the unpaid Parkoviště QR bills of the period, less what an earlier close counted already. So the
     * totals of all shifts together have every bill exactly once.
     */
    val grandTotal: Long get() = total - countedBefore.total + parked.countedTotal()

    /**
     * The short summary printed under the cash count when a shift is closed: payment methods (QR included),
     * both parkings, the items sold with their pieces and the categories.
     */
    fun closeBlocks(l: ReceiptLayout): List<ReceiptBlock> = buildList {
        add(ReceiptBlock.Separator)
        add(ReceiptBlock.Line("Podle způsobu platby", bold = true))
        byPayment.forEach { r -> add(ReceiptBlock.Line(l.twoCol(r.label + " (" + Qty.format(r.count) + ")", Money.format(r.total)))) }
        add(ReceiptBlock.Line(l.twoCol("TRŽBA SMĚNY", Money.format(total)), bold = true))
        parked.filter { it.counted && it.count > 0 }.forEach { add(ReceiptBlock.Line(l.twoCol("+ ${it.title} – čeká (${it.count})", Money.format(it.total)))) }
        if (countedBefore.count > 0) add(ReceiptBlock.Line(l.twoCol("− ${countedBefore.label} (${Qty.format(countedBefore.count)})", Money.format(-countedBefore.total))))
        if (grandTotal != total) add(ReceiptBlock.Line(l.twoCol("CELKEM SMĚNY", Money.format(grandTotal)), bold = true))
        pizzas?.let { addAll(it.blocks(l)) }
        addAll(parkedBlocks(parked, l))
        addAll(openOrderBlocks(openOrders, l))
        addAll(itemBlocks("Prodané položky", items, l))
        if (byCategory.isNotEmpty()) {
            add(ReceiptBlock.Separator)
            add(ReceiptBlock.Line("Podle kategorie", bold = true))
            byCategory.forEach { add(ReceiptBlock.Line(l.twoCol("${it.label} (${Qty.format(it.count)} ks)", Money.format(it.total)))) }
        }
        addAll(itemBlocks("Položky na parkovišti (čeká)", parkedItems, l))
    }

    data class Row(val label: String, val count: Double, val total: Long)

    val base: Long get() = vat.sumOf { it.base }
    val vatTotal: Long get() = vat.sumOf { it.vat }
    /** Average receipt (refunds left out). */
    val average: Long get() = if (receipts > 0) (total - refunds.total) / receipts else 0
    data class ItemRow(val name: String, val qty: Double, val storno: Double, val vat: VatRate, val total: Long)

    companion object {
        const val COUNTED_BEFORE = "započteno v dřívější směně"

        fun of(
            from: LocalDateTime, to: LocalDateTime?, sales: List<ShiftSale>,
            cashMoves: List<ShiftCashMove> = emptyList(), cash: ShiftCash? = null,
        ): ShiftReport {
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
            val hours = LongArray(24)
            live.forEach { sale -> sale.at?.let { hours[it.hour] += sale.total } }
            val vat = live.flatMap { it.items }.groupBy { it.vat }
                .map { (rate, l) -> Vat.split(l.sumOf { it.gross }, rate) }.filter { it.gross != 0L }.sortedByDescending { it.rate.percent }
            val gone = sales.filter { it.cancelled }
            val refunds = live.filter { it.refund }
            fun rows(key: (ShiftSale) -> String, empty: String) = live.filter { !it.refund }.groupBy { key(it).ifBlank { empty } }
                .map { (k, v) -> Row(k, v.size.toDouble(), v.sumOf { it.total }) }.sortedByDescending { it.total }
            return ShiftReport(
                from, to, docs, byPay, items, cats, live.sumOf { it.total },
                byHour = hours.toList(), vat = vat, receipts = live.count { !it.refund },
                cancelled = Row("Storno", gone.size.toDouble(), gone.sumOf { it.total }),
                refunds = Row("Refundace", refunds.size.toDouble(), refunds.sumOf { it.total }),
                byCashier = rows({ it.cashier }, "Bez obsluhy"), byService = rows({ it.service }, "Bez typu služby"),
                cashMoves = cashMoves, cash = cash,
            )
        }
    }

    /** The report as a table for Excel (semicolons, Czech decimal comma), section by section. */
    fun csv(): String {
        fun m(h: Long) = Money.format(h, "").replace(" ", "")
        fun cell(raw: String): String {
            // A text starting like a formula (=, +, -, @) is kept as text, so Excel never runs it.
            val number = raw.replace(" ", "").replace("\u00a0", "").matches(Regex("-?[0-9]+([,.][0-9]+)?"))
            val v = if (!number && raw.isNotEmpty() && raw[0] in "=+-@") "'$raw" else raw
            return if (v.any { it == ';' || it == '"' || it == '\n' }) "\"" + v.replace("\"", "\"\"") + "\"" else v
        }
        val fmt = DateTimeFormatter.ofPattern("d.M.yyyy HH:mm")
        val out = StringBuilder()
        fun line(vararg c: String) { out.append(c.joinToString(";") { cell(it) }).append("\r\n") }
        line("Přehled prodeje", from.format(fmt), to?.format(fmt) ?: "")
        line(); line("Hodina", "Tržba")
        byHour.forEachIndexed { h, v -> if (v != 0L) line("$h:00", m(v)) }
        line(); line("Sazba DPH", "Základ", "DPH", "Celkem")
        vat.forEach { line(it.rate.label, m(it.base), m(it.vat), m(it.gross)) }
        line("Celkem", m(base), m(vatTotal), m(vat.sumOf { it.gross }))
        fun rows(title: String, list: List<Row>) { line(); line(title, "Počet", "Celkem"); list.forEach { line(it.label, Qty.format(it.count), m(it.total)) } }
        rows("Způsob platby", byPayment)
        rows("Storno a refundace", listOf(cancelled, refunds))
        line(); line("Položka", "Množství", "Storno", "DPH", "Celkem")
        items.forEach { line(it.name, Qty.format(it.qty), Qty.format(it.storno), it.vat.label, m(it.total)) }
        rows("Kategorie", byCategory)
        rows("Obsluha", byCashier)
        rows("Typ služby", byService)
        line(); line("Pokladní pohyby", "Čas", "Částka", "Poznámka")
        cashMoves.forEach { line(it.kind, it.at.format(fmt), m(it.amount), it.note) }
        if (parked.isNotEmpty()) {
            line(); line("Parkoviště – čeká na platbu", "Počet", "Celkem", "Započteno")
            parked.forEach { line(it.title, it.count.toString(), m(it.total), if (it.counted) "ano" else "ne") }
        }
        openOrders?.takeIf { it.count > 0 }?.let { line(it.title, it.count.toString(), m(it.total), "ne") }
        if (parkedItems.isNotEmpty()) {
            line(); line("Položky na parkovišti (čeká)", "Množství", "Celkem")
            parkedItems.forEach { line(it.name, Qty.format(it.qty), m(it.total)) }
        }
        pizzas?.let { p -> line(); line("Pizzy", "ks"); p.rows().forEach { (k, v) -> line(k, v) } }
        line(); line("CELKEM", m(total))
        if (countedBefore.count > 0) line("− " + countedBefore.label, m(-countedBefore.total))
        if (grandTotal != total) line("CELKEM vč. Parkoviště QR", m(grandTotal))
        return out.toString()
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
            cash?.let { c ->
                add(ReceiptBlock.Separator)
                add(ReceiptBlock.Line("Stavy pokladny", bold = true))
                c.openedAt?.let { add(ReceiptBlock.Line(l.twoCol("Otevřeno " + it.format(fmt), c.float?.let { Money.format(it) } ?: ""))) }
                c.closedAt?.let { add(ReceiptBlock.Line(l.twoCol("Uzavřeno " + it.format(fmt), c.counted?.let { Money.format(it) } ?: ""))) }
            }
            if (vat.isNotEmpty()) {
                add(ReceiptBlock.Separator)
                add(ReceiptBlock.Line("Prodej podle DPH", bold = true))
                vat.forEach { v -> add(ReceiptBlock.Line(l.twoCol("${v.rate.label}  základ ${Money.format(v.base, "")}  DPH ${Money.format(v.vat, "")}", Money.format(v.gross)))) }
            }
            addAll(section("Podle typu dokladu", byDocument))
            addAll(section("Podle způsobu platby", byPayment))
            if (cancelled.count > 0 || refunds.count > 0) addAll(section("Storno a refundace", listOf(cancelled, refunds)))
            if (cashMoves.isNotEmpty()) {
                add(ReceiptBlock.Separator)
                add(ReceiptBlock.Line("Pokladní pohyby", bold = true))
                cashMoves.forEach { m -> add(ReceiptBlock.Line(l.twoCol(m.kind + (if (m.note.isNotBlank()) " – " + m.note else ""), Money.format(m.amount)))) }
            }
            addAll(parkedBlocks(parked, l))
            addAll(openOrderBlocks(openOrders, l))
            pizzas?.let { addAll(it.blocks(l)) }
            add(ReceiptBlock.Separator)
            add(ReceiptBlock.Line("Prodané položky", bold = true))
            items.forEach { i ->
                ReceiptLayout.wrap(i.name, width).forEach { add(ReceiptBlock.Line(it)) }
                add(ReceiptBlock.Line(l.twoCol("  " + Qty.format(i.qty) + " ks" + (if (i.storno > 0) ", storno " + Qty.format(i.storno) else "") + "  " + i.vat.label, Money.format(i.total, ""))))
            }
            addAll(section("Podle kategorie", byCategory))
            addAll(itemBlocks("Položky na parkovišti (čeká)", parkedItems, l))
            add(ReceiptBlock.Separator)
            add(ReceiptBlock.Line(l.twoCol("CELKEM", Money.format(total)), bold = true))
            if (countedBefore.count > 0) add(ReceiptBlock.Line(l.twoCol("− ${countedBefore.label} (${Qty.format(countedBefore.count)})", Money.format(-countedBefore.total))))
            if (grandTotal != total) add(ReceiptBlock.Line(l.twoCol("CELKEM vč. Parkoviště QR", Money.format(grandTotal)), bold = true))
            add(ReceiptBlock.Feed(3))
        }
    }
}
