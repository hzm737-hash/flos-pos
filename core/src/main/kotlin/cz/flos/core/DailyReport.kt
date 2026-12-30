package cz.flos.core

import java.time.LocalDate

/** A finished sale, reduced to what the end-of-day report needs. */
data class SaleSummary(
    val total: Long,
    val payment: PaymentMethod,
    val vat: List<VatLine>,
    val cancelled: Boolean = false,
    /** Voluntary tip, outside the VAT base. */
    val tip: Long = 0,
    /** Mixed payment split by method; empty = all of [total] by [payment]. */
    val parts: List<PaymentPart> = emptyList(),
)

/**
 * Receipts paid by QR code or bank transfer: money that arrived, money still on its way and
 * earlier receipts whose money arrived on the report day. Amounts in haléře.
 */
data class TransferSummary(
    val confirmedCount: Int = 0,
    val confirmed: Long = 0,
    /** Receipts of the report day still waiting for (part of) their money. */
    val waitingCount: Int = 0,
    val waiting: Long = 0,
    /** Receipts of earlier days whose money arrived on the report day. */
    val lateCount: Int = 0,
    val late: Long = 0,
    /** Everything still waiting, from any day. */
    val openCount: Int = 0,
    val open: Long = 0,
    /** Part of [open] older than the due period. */
    val overdueCount: Int = 0,
    val overdue: Long = 0,
) {
    val isNotEmpty: Boolean get() = confirmedCount + waitingCount + lateCount + openCount > 0
}

/** One shift of the day: when the cash box was opened and closed, cash counted and expected. */
data class DayShift(val from: java.time.LocalDateTime, val to: java.time.LocalDateTime?, val counted: Long? = null, val expected: Long? = null) {
    fun label(): String {
        val f = java.time.format.DateTimeFormatter.ofPattern("H:mm")
        return from.format(f) + "–" + (to?.format(f) ?: "")
    }
}

/** "Prodané položky": each item with its pieces (and cancelled pieces) and amount. Nothing when empty. */
fun itemBlocks(title: String, items: List<ShiftReport.ItemRow>, l: ReceiptLayout): List<ReceiptBlock> = if (items.isEmpty()) emptyList() else buildList {
    add(ReceiptBlock.Separator)
    add(ReceiptBlock.Line(title, bold = true))
    items.forEach { i ->
        ReceiptLayout.wrap(i.name, l.width).forEach { add(ReceiptBlock.Line(it)) }
        add(ReceiptBlock.Line(l.twoCol("  " + Qty.format(i.qty) + " ks" + (if (i.storno > 0) ", storno " + Qty.format(i.storno) else ""), Money.format(i.total, ""))))
    }
}

data class DailyReport(
    val date: LocalDate,
    val receiptCount: Int,
    val cancelledCount: Int,
    val total: Long,
    val byPayment: Map<PaymentMethod, Long>,
    val byVat: List<VatLine>,
    /** Tips received with these sales; not part of [total] or the VAT base. */
    val tips: Long = 0,
    val transfers: TransferSummary? = null,
    /**
     * Parked bills of the day still unpaid. Parkoviště QR is [ParkedLine.counted] and goes into [dayTotal];
     * Parkoviště Hotově is only shown. Neither is part of [total] (the receipts).
     */
    val parked: List<ParkedLine> = emptyList(),
    /** Items sold on the receipts of the day, with how many pieces (and how many cancelled). */
    val items: List<ShiftReport.ItemRow> = emptyList(),
    /** Categories of the day: pieces and amount. */
    val byCategory: List<ShiftReport.Row> = emptyList(),
    /** Items on the parked bills of the day still waiting for payment (all parkings). */
    val parkedItems: List<ShiftReport.ItemRow> = emptyList(),
    /** Bills opened on earlier days and paid today (any payment), not part of [total]: they belong to their own day. */
    val olderPaidCount: Int = 0,
    val olderPaid: Long = 0,
    /** The shifts (cash box open → close) that ran on this day. */
    val shifts: List<DayShift> = emptyList(),
    /** Pizzas made on the day: paid receipts of the day and the day's bills still waiting in each parking. */
    val pizzas: PizzaCount? = null,
    /** From the cash of this report to the cash that really came into the drawer that day. */
    val cash: DayCash? = null,
    /** Orders and tables of the day with no receipt yet: only shown, in no total. */
    val openOrders: ParkedLine? = null,
) {
    /** What the day made: the receipts plus the unpaid Parkoviště QR bills (their money comes to the bank). */
    val dayTotal: Long get() = total + parked.countedTotal()

    fun layout(business: BusinessInfo, width: Int): List<ReceiptBlock> {
        val l = ReceiptLayout(width)
        return buildList {
            add(ReceiptBlock.Line(business.name, Align.CENTER, bold = true))
            add(ReceiptBlock.Line("Denní uzávěrka", Align.CENTER, bold = true, large = true))
            add(ReceiptBlock.Line("${date.dayOfMonth}.${date.monthValue}.${date.year}", Align.CENTER))
            add(ReceiptBlock.Separator)
            add(ReceiptBlock.Line(l.twoCol("Počet účtenek", receiptCount.toString())))
            if (cancelledCount > 0) add(ReceiptBlock.Line(l.twoCol("Stornováno", cancelledCount.toString())))
            PaymentMethod.entries.forEach { add(ReceiptBlock.Line(l.twoCol(it.label, Money.format(byPayment[it] ?: 0)))) }
            add(ReceiptBlock.Line(l.twoCol("TRŽBA CELKEM", Money.format(total)), bold = true))
            parked.filter { it.counted && it.count > 0 }.forEach { add(ReceiptBlock.Line(l.twoCol("+ ${it.title} – čeká (${it.count})", Money.format(it.total)))) }
            if (dayTotal != total) add(ReceiptBlock.Line(l.twoCol("CELKEM ZA DEN", Money.format(dayTotal)), bold = true))
            if (tips != 0L) {
                add(ReceiptBlock.Line(l.twoCol("Spropitné (mimo DPH)", Money.format(tips))))
                add(ReceiptBlock.Line(l.twoCol("Přijato celkem", Money.format(total + tips))))
            }
            cash?.takeIf { it.differs }?.let { c ->
                add(ReceiptBlock.Separator)
                add(ReceiptBlock.Line("Hotovost – kontrola zásuvky", bold = true))
                c.rows().forEach { (k, v) -> add(ReceiptBlock.Line(l.twoCol(k, Money.format(v)))) }
                add(ReceiptBlock.Line(l.twoCol("Přišlo v hotovosti", Money.format(c.received)), bold = true))
            }
            pizzas?.let { addAll(it.blocks(l)) }
            transfers?.let { t ->
                add(ReceiptBlock.Separator)
                add(ReceiptBlock.Line("QR platby a převody dne", bold = true))
                add(ReceiptBlock.Line(l.twoCol("Banka potvrdila (${t.confirmedCount})", Money.format(t.confirmed))))
                add(ReceiptBlock.Line(l.twoCol("Čeká na banku (${t.waitingCount})", Money.format(t.waiting))))
                if (t.openCount > 0) add(ReceiptBlock.Line(l.twoCol("Neuhrazeno celkem (${t.openCount})", Money.format(t.open))))
                if (t.overdueCount > 0) add(ReceiptBlock.Line(l.twoCol("Z toho po splatnosti (${t.overdueCount})", Money.format(t.overdue)), bold = true))
            }
            addAll(parkedBlocks(parked, l))
            addAll(openOrderBlocks(openOrders, l))
            if (olderPaidCount > 0 || (transfers?.lateCount ?: 0) > 0) {
                add(ReceiptBlock.Separator)
                add(ReceiptBlock.Line("Doplaceno dnes za starší účty", bold = true))
                add(ReceiptBlock.Line(l.twoCol("Zaplaceno dnes ($olderPaidCount)", Money.format(olderPaid))))
                transfers?.takeIf { it.lateCount > 0 }?.let { add(ReceiptBlock.Line(l.twoCol("Z toho přišlo na banku (${it.lateCount})", Money.format(it.late)))) }
                add(ReceiptBlock.Line("  nezapočteno, patří ke svému dni"))
            }
            if (shifts.isNotEmpty()) {
                add(ReceiptBlock.Separator)
                add(ReceiptBlock.Line("Směny dne", bold = true))
                shifts.forEachIndexed { i, sh -> add(ReceiptBlock.Line(l.twoCol("${i + 1}. ${sh.label()}", sh.counted?.let { Money.format(it) } ?: "běží"))) }
            }
            addAll(itemBlocks("Prodané položky", items, l))
            if (byCategory.isNotEmpty()) {
                add(ReceiptBlock.Separator)
                add(ReceiptBlock.Line("Podle kategorie", bold = true))
                byCategory.forEach { add(ReceiptBlock.Line(l.twoCol("${it.label} (${Qty.format(it.count)} ks)", Money.format(it.total)))) }
            }
            addAll(itemBlocks("Položky na parkovišti (čeká)", parkedItems, l))
            if (business.vatPayer && byVat.isNotEmpty()) {
                add(ReceiptBlock.Separator)
                byVat.forEach {
                    add(ReceiptBlock.Line(l.twoCol("Základ ${it.rate.label}", Money.format(it.base))))
                    add(ReceiptBlock.Line(l.twoCol("DPH ${it.rate.label}", Money.format(it.vat))))
                }
            }
            add(ReceiptBlock.Feed(3))
        }
    }

    /** The day close as a table for Excel, section by section, like the shift report export. */
    fun csv(vatPayer: Boolean = true): String {
        val t = CsvTable()
        val m = CsvTable::money
        t.line("Denní uzávěrka", "${date.dayOfMonth}.${date.monthValue}.${date.year}")
        t.line(); t.line("Počet účtenek", receiptCount.toString())
        t.line("Stornováno", cancelledCount.toString())
        t.line(); t.line("Způsob platby", "Celkem")
        PaymentMethod.entries.forEach { t.line(it.label, m(byPayment[it] ?: 0)) }
        t.line("TRŽBA CELKEM", m(total))
        parked.filter { it.counted && it.count > 0 }.forEach { t.line("+ ${it.title} – čeká", m(it.total)) }
        if (dayTotal != total) t.line("CELKEM ZA DEN", m(dayTotal))
        if (tips != 0L) {
            t.line("Spropitné (mimo DPH)", m(tips))
            t.line("Přijato celkem", m(total + tips))
        }
        pizzas?.let { p -> t.line(); t.line("Pizzy", "ks"); p.rows().forEach { (k, v) -> t.line(k, v) } }
        transfers?.let { tr ->
            t.line(); t.line("QR platby a převody dne", "Počet", "Celkem")
            t.line("Banka potvrdila", tr.confirmedCount.toString(), m(tr.confirmed))
            t.line("Čeká na banku", tr.waitingCount.toString(), m(tr.waiting))
            t.line("Z toho přišlo na banku za starší účty", tr.lateCount.toString(), m(tr.late))
            t.line("Neuhrazeno celkem", tr.openCount.toString(), m(tr.open))
            t.line("Z toho po splatnosti", tr.overdueCount.toString(), m(tr.overdue))
        }
        if (parked.isNotEmpty()) {
            t.line(); t.line("Parkoviště – čeká na platbu", "Počet", "Celkem", "Započteno")
            parked.forEach { t.line(it.title, it.count.toString(), m(it.total), if (it.counted) "ano" else "ne") }
        }
        openOrders?.takeIf { it.count > 0 }?.let { t.line(it.title, it.count.toString(), m(it.total), "ne") }
        cash?.let { c ->
            t.line(); t.line("Hotovost – kontrola zásuvky", "Celkem")
            c.rows().forEach { (k, v) -> t.line(k, m(v)) }
            t.line("Přišlo v hotovosti", m(c.received))
        }
        t.line(); t.line("Doplaceno dnes za starší účty", olderPaidCount.toString(), m(olderPaid))
        if (shifts.isNotEmpty()) {
            t.line(); t.line("Směna", "Od–do", "Spočítáno", "Očekáváno")
            shifts.forEachIndexed { i, sh -> t.line("${i + 1}.", sh.label(), sh.counted?.let(m) ?: "", sh.expected?.let(m) ?: "") }
        }
        if (items.isNotEmpty()) {
            t.line(); t.line("Položka", "Množství", "Storno", "Celkem")
            items.forEach { t.line(it.name, Qty.format(it.qty), Qty.format(it.storno), m(it.total)) }
        }
        if (byCategory.isNotEmpty()) {
            t.line(); t.line("Kategorie", "Množství", "Celkem")
            byCategory.forEach { t.line(it.label, Qty.format(it.count), m(it.total)) }
        }
        if (parkedItems.isNotEmpty()) {
            t.line(); t.line("Položky na parkovišti (čeká)", "Množství", "Celkem")
            parkedItems.forEach { t.line(it.name, Qty.format(it.qty), m(it.total)) }
        }
        if (vatPayer && byVat.isNotEmpty()) {
            t.line(); t.line("Sazba DPH", "Základ", "DPH", "Celkem")
            byVat.forEach { t.line(it.rate.label, m(it.base), m(it.vat), m(it.gross)) }
        }
        return t.toString()
    }

    companion object {
        fun of(date: LocalDate, sales: List<SaleSummary>): DailyReport {
            val valid = sales.filterNot { it.cancelled }
            val vat = valid.flatMap { it.vat }.groupBy { it.rate }.map { (rate, lines) ->
                VatLine(rate, lines.sumOf { it.gross }, lines.sumOf { it.base }, lines.sumOf { it.vat })
            }.sortedByDescending { it.rate.percent }
            return DailyReport(
                date = date,
                receiptCount = valid.size,
                cancelledCount = sales.size - valid.size,
                total = valid.sumOf { it.total },
                byPayment = valid.flatMap { s -> if (s.parts.size > 1) s.parts.map { it.method to it.amount } else listOf(s.payment to s.total) }
                    .groupBy({ it.first }, { it.second }).mapValues { (_, a) -> a.sum() },
                byVat = vat,
                tips = valid.sumOf { it.tip },
            )
        }
    }
}
