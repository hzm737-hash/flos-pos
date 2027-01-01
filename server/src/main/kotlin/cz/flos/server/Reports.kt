package cz.flos.server

import cz.flos.core.Money
import java.sql.Connection
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object Reports {
    val ZONE: ZoneId = ZoneId.of("Europe/Prague")
    private val DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZONE)

    fun summary(c: Connection, orgId: Long, from: Long, to: Long, branchId: Long?): SummaryReport {
        val all = Sales.list(c, orgId, from, to, branchId, byOpened = true)
        val sales = all.filterNot { it.cancelled }
        fun count(l: List<SaleDto>) = l.count { !it.isRefund }
        val receipts = count(sales)
        val deviceNames = c.query("SELECT id, name FROM devices WHERE org_id = ?", orgId) { it.getLong(1) to it.getString(2) }.toMap()
        val branchNames = c.query("SELECT id, name FROM branches WHERE org_id = ?", orgId) { it.getLong(1) to it.getString(2) }.toMap()
        val costs = unitCosts(c, orgId)

        val revenue = sales.sumOf { it.received }
        val vat = sales.flatMap { Sales.cartOf(it).vatBreakdown() }.groupBy { it.rate.percent }
            .map { (rate, l) -> VatRow(rate, l.sumOf { it.base }, l.sumOf { it.vat }, l.sumOf { it.gross }) }
            .sortedByDescending { it.rate }

        val products = sales.flatMap { s ->
            val cart = Sales.cartOf(s)
            // Spread the receipt discount over its lines so product revenue adds up to the total.
            val factor = if (cart.subtotal == 0L) 1.0 else cart.total.toDouble() / cart.subtotal
            s.items.zip(cart.items).map { (dto, line) -> Triple(dto, line.quantity, Math.round(line.total * factor)) }
        }.groupBy { it.first.productId ?: -it.first.name.hashCode().toLong() }
            .map { (_, rows) ->
                val first = rows.first().first
                val qty = cz.flos.core.Qty.norm(rows.sumOf { it.second })
                ProductRow(first.productId, first.name, qty, rows.sumOf { it.third }, Math.round((first.productId?.let { costs[it] } ?: 0) * qty))
            }.sortedByDescending { it.revenue }

        val costKnown = products.isNotEmpty() && products.all { it.productId != null && (costs[it.productId] ?: 0) > 0 }
        return SummaryReport(
            from = from, to = to, revenue = revenue, receipts = receipts, cancelled = all.size - sales.size,
            averageReceipt = if (receipts == 0) 0 else revenue / receipts,
            grossMargin = if (costKnown) products.sumOf { it.revenue - it.cost } else null,
            byPayment = sales.flatMap { s -> byMethod(s).map { (k, a) -> Triple(k, a, if (s.isRefund) 0 else 1) } }.groupBy { it.first }
                .map { (k, l) -> Amount(k, l.sumOf { it.second }, l.sumOf { it.third }) }.sortedByDescending { it.amount },
            byVat = vat,
            byDay = sales.groupBy { DAY.format(Instant.ofEpochMilli(it.dayAt)) }.map { (k, l) -> Amount(k, l.sumOf { it.received }, count(l)) }.sortedBy { it.key },
            byHour = sales.groupBy { Instant.ofEpochMilli(it.createdAt).atZone(ZONE).hour }
                .map { (h, l) -> Amount(h.toString().padStart(2, '0'), l.sumOf { it.received }, l.size) }.sortedBy { it.key },
            byBranch = sales.groupBy { it.branchId }.map { (b, l) -> Amount(branchNames[b] ?: "#$b", l.sumOf { it.received }, l.size) }.sortedByDescending { it.amount },
            byCashier = sales.groupBy { it.cashier.ifBlank { "—" } }.map { (k, l) -> Amount(k, l.sumOf { it.received }, l.size) }.sortedByDescending { it.amount },
            topProducts = products.take(50),
            byDevice = sales.groupBy { it.deviceId }.map { (d, l) -> Amount(deviceNames[d] ?: "#$d", l.sumOf { it.received }, count(l)) }.sortedByDescending { it.amount },
            rounding = revenue - vat.sumOf { it.gross },
            refunds = -sales.filter { it.isRefund }.sumOf { it.received },
        )
    }

    /**
     * Cost of one unit of each product in haléře: its purchase price, or for a product with a
     * recipe the sum of its ingredients' purchase prices.
     */
    fun unitCosts(c: Connection, orgId: Long): Map<Long, Long> {
        val direct = c.query("SELECT id, cost_price FROM products WHERE org_id = ?", orgId) { it.getLong(1) to it.getLong(2) }.toMap()
        val recipes = c.query(
            "SELECT r.product_id, r.ingredient_id, r.qty_milli FROM recipe_items r JOIN products p ON p.id = r.product_id WHERE p.org_id = ?", orgId,
        ) { Triple(it.getLong(1), it.getLong(2), it.getLong(3)) }.groupBy { it.first }
        return direct.mapValues { (id, cost) ->
            if (cost > 0) cost else recipes[id]?.sumOf { (_, ing, qty) -> (direct[ing] ?: 0) * qty / 1000 } ?: 0
        }
    }

    // ---- Exports for accountants ----

    fun salesCsv(sales: List<SaleDto>, branchNames: Map<Long, String>): String = buildString {
        append('﻿') // BOM so Excel opens Czech characters correctly
        appendLine("Datum;Číslo;Provozovna;Pokladna;Platba;Obsluha;Celkem;Přijato;Základ 21 %;DPH 21 %;Základ 12 %;DPH 12 %;Osvobozeno;Storno;EET stav;POK;" +
            PAY_COLUMNS.joinToString(";") { it.second } + ";Potvrzeno bankou")
        val fmt = DateTimeFormatter.ofPattern("d.M.yyyy HH:mm:ss").withZone(ZONE)
        for (s in sales.sortedBy { it.createdAt }) {
            val vat = Sales.cartOf(s).vatBreakdown().associateBy { it.rate.percent }
            val cols = listOf(
                fmt.format(Instant.ofEpochMilli(s.createdAt)), s.number, branchNames[s.branchId] ?: "", s.deviceId.toString(), paymentLabel(s), s.cashier,
                csvMoney(s.total), csvMoney(s.received),
                csvMoney(vat[21]?.base ?: 0), csvMoney(vat[21]?.vat ?: 0), csvMoney(vat[12]?.base ?: 0), csvMoney(vat[12]?.vat ?: 0), csvMoney(vat[0]?.gross ?: 0),
                if (s.cancelled) "ano" else "", s.eetStatus ?: "", s.eetPok ?: "",
            ) + byMethod(s).let { m -> PAY_COLUMNS.map { (k, _) -> m[k]?.let(::csvMoney) ?: "" } } + bankConfirmed(s)
            appendLine(cols.joinToString(";") { csv(it) })
        }
    }

    /** Payment methods in their own columns of the sales CSV (a mixed payment fills several). */
    private val PAY_COLUMNS = listOf(
        "CASH" to "Hotově", "CARD" to "Kartou", "QR_TRANSFER" to "QR platba", "BANK_TRANSFER" to "Převod",
        "MEAL_VOUCHER" to "Stravenky", "INVOICE" to "Faktura",
    )

    /** How much was paid by each method: the parts of a mixed payment, else the whole amount by [SaleDto.payment]. */
    fun byMethod(s: SaleDto): Map<String, Long> {
        val parts = cz.flos.core.PaymentPart.parse(s.paymentParts)
        return if (parts.size > 1) parts.groupBy { it.method.name }.mapValues { (_, l) -> l.sumOf { it.amount } } else mapOf(s.payment to s.received)
    }

    /** "Hotově", "QR platba" or "Stravenky + Hotově" for a mixed payment. */
    fun paymentLabel(s: SaleDto): String {
        val label = { k: String -> PAY_COLUMNS.firstOrNull { it.first == k }?.second ?: k }
        val parts = cz.flos.core.PaymentPart.parse(s.paymentParts)
        return if (parts.size > 1) parts.joinToString(" + ") { label(it.method.name) } else label(s.payment)
    }

    /** "ano" / "ne" for a QR or transfer payment, empty for the others. */
    private fun bankConfirmed(s: SaleDto): String = when {
        s.bankStatus == "CONFIRMED" -> "ano"
        s.bankStatus != null -> "ne"
        byMethod(s).keys.any { it == "QR_TRANSFER" || it == "BANK_TRANSFER" } -> "ne"
        else -> ""
    }

    fun itemsCsv(sales: List<SaleDto>): String = buildString {
        append('﻿')
        appendLine("Datum;Číslo účtenky;Produkt;Množství;Jedn. cena;Sleva %;Sazba DPH;Celkem;Storno")
        val fmt = DateTimeFormatter.ofPattern("d.M.yyyy HH:mm:ss").withZone(ZONE)
        for (s in sales.sortedBy { it.createdAt }) {
            Sales.cartOf(s).items.forEach { i ->
                appendLine(listOf(fmt.format(Instant.ofEpochMilli(s.createdAt)), s.number, i.name, cz.flos.core.Qty.format(i.quantity), csvMoney(i.unitPrice),
                    i.discountPercent.toString(), i.vatRate.percent.toString(), csvMoney(i.total), if (s.cancelled) "ano" else "").joinToString(";") { csv(it) })
            }
        }
    }

    /**
     * POHODA XML import (dataPack with "prodejka" documents, one per receipt). Import it in POHODA
     * via Soubor → Datová komunikace → XML import/export.
     */
    fun pohodaXml(org: OrgDto, sales: List<SaleDto>): String = buildString {
        val date = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZONE)
        val ico = org.ico.filter(Char::isDigit)
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine(
            """<dat:dataPack xmlns:dat="http://www.stormware.cz/schema/version_2/data.xsd" xmlns:pro="http://www.stormware.cz/schema/version_2/prodejka.xsd" """ +
                """xmlns:typ="http://www.stormware.cz/schema/version_2/type.xsd" version="2.0" id="flos-${System.currentTimeMillis()}" ico="$ico" application="Flos" note="Prodejky z pokladny Flos">""",
        )
        for (s in sales.filterNot { it.cancelled }.sortedBy { it.createdAt }) {
            val cart = Sales.cartOf(s)
            appendLine("""  <dat:dataPackItem version="2.0" id="${xml(s.number)}">""")
            appendLine("""    <pro:prodejka version="2.0">""")
            appendLine("""      <pro:prodejkaHeader>""")
            appendLine("""        <pro:prodejkaType>saleVoucher</pro:prodejkaType>""")
            appendLine("""        <pro:number><typ:numberRequested>${xml(s.number.filter { it.isLetterOrDigit() }.takeLast(10))}</typ:numberRequested></pro:number>""")
            appendLine("""        <pro:date>${date.format(Instant.ofEpochMilli(s.createdAt))}</pro:date>""")
            appendLine("""        <pro:text>Účtenka ${xml(s.number)}</pro:text>""")
            appendLine("""        <pro:paymentType><typ:paymentType>${pohodaPayment(s)}</typ:paymentType></pro:paymentType>""")
            val note = paymentLabel(s) + byMethod(s).takeIf { it.size > 1 }?.entries?.joinToString(", ", " (", ")") { (k, v) ->
                (PAY_COLUMNS.firstOrNull { it.first == k }?.second ?: k) + " " + Money.format(v) } .orEmpty() +
                (if (bankConfirmed(s).isNotEmpty()) ", potvrzeno bankou: " + bankConfirmed(s) else "")
            appendLine("""        <pro:note>Platba: ${xml(note)}</pro:note>""")
            appendLine("""      </pro:prodejkaHeader>""")
            appendLine("""      <pro:prodejkaDetail>""")
            val factor = if (cart.subtotal == 0L) 1.0 else cart.total.toDouble() / cart.subtotal
            for (i in cart.items) {
                val unit = Math.round(i.total * factor) / i.quantity / 100.0
                appendLine("""        <pro:prodejkaItem>""")
                appendLine("""          <pro:text>${xml(i.name.take(90))}</pro:text>""")
                appendLine("""          <pro:quantity>${cz.flos.core.Qty.format(i.quantity).replace(',', '.')}</pro:quantity>""")
                appendLine("""          <pro:payVAT>true</pro:payVAT>""")
                appendLine("""          <pro:rateVAT>${pohodaRate(i.vatRate.percent)}</pro:rateVAT>""")
                appendLine("""          <pro:homeCurrency><typ:unitPrice>${"%.2f".format(java.util.Locale.ROOT, unit)}</typ:unitPrice></pro:homeCurrency>""")
                appendLine("""        </pro:prodejkaItem>""")
            }
            appendLine("""      </pro:prodejkaDetail>""")
            appendLine("""      <pro:prodejkaSummary><pro:roundingDocument>none</pro:roundingDocument></pro:prodejkaSummary>""")
            appendLine("""    </pro:prodejka>""")
            appendLine("""  </dat:dataPackItem>""")
        }
        appendLine("</dat:dataPack>")
    }

    /**
     * POHODA "forma úhrady" (only its standard values): cash (also meal vouchers, taken like cash),
     * creditcard, draft (transfer, QR, invoice). A mixed payment uses its biggest part; the note lists every part.
     */
    private fun pohodaPayment(s: SaleDto): String = when (byMethod(s).maxByOrNull { it.value }?.key ?: s.payment) {
        "CASH" -> "cash"
        "CARD" -> "creditcard"
        "MEAL_VOUCHER" -> "cash"
        else -> "draft"
    }

    private fun pohodaRate(percent: Int) = when (percent) { 21 -> "high"; 12 -> "low"; else -> "none" }
    private fun csvMoney(h: Long) = Money.format(h, "").replace(" ", "")
    private fun csv(v: String) = if (v.any { it == ';' || it == '"' || it == '\n' }) "\"" + v.replace("\"", "\"\"") + "\"" else v
    private fun xml(v: String) = v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
