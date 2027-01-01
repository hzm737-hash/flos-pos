package cz.flos.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * One page for the accountant: the takings of a period split by VAT rate and by payment method, with the company
 * and the sale point on top. Always in Czech, as HTML that any browser opens and prints.
 */
object AccountantPage {
    private val day = DateTimeFormatter.ofPattern("d. M. yyyy")

    fun html(business: BusinessInfo, place: String, from: LocalDate, to: LocalDate, s: Statistics, madeOn: LocalDate): String {
        fun e(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        fun row(vararg c: String, tag: String = "td") = c.withIndex().joinToString("", "<tr>", "</tr>\n") { (i, v) -> "<$tag${if (i > 0) " class=n" else ""}>${e(v)}</$tag>" }
        val period = if (from == to) day.format(from) else day.format(from) + " – " + day.format(to)
        return buildString {
            append("<!DOCTYPE html>\n<html lang=\"cs\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\">")
            append("<title>").append(e("Přehled tržeb $period")).append("</title>\n<style>body{font:14px/1.45 Arial,sans-serif;color:#111;max-width:760px;margin:24px auto;padding:0 16px}")
            append("h1{font-size:22px;margin:0 0 4px}h2{font-size:16px;margin:24px 0 6px}table{border-collapse:collapse;width:100%}")
            append("th,td{border-bottom:1px solid #ccc;padding:6px 8px;text-align:left}.n{text-align:right;white-space:nowrap}tr.sum td{font-weight:bold;border-top:2px solid #111}")
            append("p{margin:2px 0}.small{color:#555;font-size:12px;margin-top:16px}</style></head><body>\n")
            append("<h1>Přehled tržeb</h1>\n<p><b>Období:</b> ").append(e(period)).append("</p>\n")
            append("<p><b>Firma:</b> ").append(e(business.name)).append("</p>\n")
            business.addressLines.filter { it.isNotBlank() }.joinToString(", ").takeIf { it.isNotEmpty() }?.let { append("<p>").append(e(it)).append("</p>\n") }
            listOfNotNull(business.ico.takeIf { it.isNotBlank() }?.let { "IČO: $it" }, business.dic.takeIf { it.isNotBlank() }?.let { "DIČ: $it" })
                .joinToString(" · ").takeIf { it.isNotEmpty() }?.let { append("<p>").append(e(it)).append("</p>\n") }
            if (place.isNotBlank()) append("<p><b>Provozovna / pokladna:</b> ").append(e(place)).append("</p>\n")
            if (business.vatPayer) {
                append("<h2>Tržby podle sazeb DPH (Kč)</h2>\n<table>\n").append(row("Sazba", "Základ daně", "DPH", "Tržby vč. DPH", tag = "th"))
                s.byVat.forEach { v -> append(row(v.rate.label, Money.format(v.base, ""), Money.format(v.vat, ""), Money.format(v.gross, ""))) }
                if (s.rounding != 0L) append(row("Zaokrouhlení hotovosti", "", "", Money.format(s.rounding, "")))
                append(row("Celkem", Money.format(s.byVat.sumOf { it.base }, ""), Money.format(s.byVat.sumOf { it.vat }, ""), Money.format(s.revenue, "")).replace("<tr>", "<tr class=sum>"))
                append("</table>\n")
            }
            append("<h2>Tržby podle způsobu platby (Kč)</h2>\n<table>\n").append(row("Způsob platby", "Účtenek", "Částka", tag = "th"))
            s.byPayment.forEach { p -> append(row(p.label, Qty.format(p.quantity), Money.format(p.amount, ""))) }
            append(row("Celkem", s.receipts.toString(), Money.format(s.revenue, "")).replace("<tr>", "<tr class=sum>")).append("</table>\n")
            append("<p class=small>")
            val notes = buildList {
                add("Účtenek: ${s.receipts}. Stornovaných: ${s.stornoCount} (v tržbách nejsou). Vratky: ${Money.format(s.refunds)} (od tržeb odečteny).")
                if (s.tips != 0L) add("Spropitné ${Money.format(s.tips)} v tržbách není.")
                add("Účet patří do dne, kdy byl otevřen.")
                if (s.paidLater > 0) add("Z toho zaplaceno až po konci období: ${s.paidLater} účtenek, ${Money.format(s.paidLaterAmount)} (datum účtenky je pozdější).")
                if (s.byPayment.any { it.quantity != 0.0 } && s.byPayment.sumOf { it.quantity }.toInt() != s.receipts) add("Kombinovaná platba se počítá u každého svého způsobu.")
                add("Vytvořeno ${day.format(madeOn)} v pokladně Flos.")
            }
            append(notes.joinToString("<br>") { e(it) }).append("</p>\n</body></html>\n")
        }
    }
}
