package cz.flos.core

/**
 * Parked bills (zaparkované účty): a bill the guest has not paid yet. It gets a pre-bill with its own
 * number "P-0001" and a QR payment, but no receipt number and nothing in EET. Only when it is paid does
 * it get the next normal receipt number and go to EET; a cancelled parked bill leaves no gap in the receipts.
 */
object ParkedBills {
    /**
     * The two parkings (Parkoviště): QR for a bill that will most likely be paid by QR code, CASH for one paid in
     * cash. Both pre-bills carry a QR payment (the guest may pay either way). Each has its own numbering.
     * Bills parked before there were two (P-0001…) are QR bills.
     */
    enum class Kind(val prefix: String, val vsDigit: Char, val title: String) {
        QR("Q", '9', "Parkoviště QR"),
        CASH("C", '7', "Parkoviště Hotově");

        companion object {
            fun of(name: String?): Kind = entries.firstOrNull { it.name == name } ?: QR
        }
    }

    /** "P-0007" (a bill from before the two parkings). */
    fun label(number: Int): String = "P-" + number.toString().padStart(4, '0')

    /** "Q-0007", "C-0012". */
    fun label(kind: Kind, number: Int): String = kind.prefix + "-" + number.toString().padStart(4, '0')

    /** Variable symbol of a pre-bill: year, the kind's digit (9 QR, 7 cash) and the number ("2026700012"). */
    fun variableSymbol(kind: Kind, year: Int, number: Int): String = year.toString() + kind.vsDigit + (number % 100_000).toString().padStart(5, '0')

    /**
     * Variable symbol of the QR payment on the pre-bill: year, a 9 and the number in five digits
     * ("2026900007"). Receipts use year + six digits ("2026000123"), so the two never meet
     * below 900 000 receipts a year; web orders use their short WEB number.
     */
    fun variableSymbol(year: Int, number: Int): String = year.toString() + "9" + (number % 100_000).toString().padStart(5, '0')

    /**
     * Variable symbol of a QR payment shown or printed before the receipt exists (pre-bill, QR on the screen):
     * year, an 8 and a running number ("2026800012"). Each bill gets its own, so two guests never get the same one.
     */
    fun paymentSymbol(year: Int, number: Int): String = year.toString() + "8" + (number % 100_000).toString().padStart(5, '0')

    /** The number typed to find a bill: "7", "p7", "P-0007" → 7; null when there is no number. */
    fun parse(text: String): Int? = text.filter(Char::isDigit).takeIf { it.isNotEmpty() && it.length <= 6 }?.toInt()
}

/**
 * One parking on a closing report: bills parked in the period and still unpaid. [counted] = part of the day's
 * total (Parkoviště QR: the money comes to the bank), otherwise only shown (Parkoviště Hotově).
 */
data class ParkedLine(val title: String, val count: Int, val total: Long, val counted: Boolean = false)

/** Unpaid parked bills that are counted in the totals (Parkoviště QR). */
fun List<ParkedLine>.countedTotal(): Long = filter { it.counted }.sumOf { it.total }

/** Report lines for parked bills: each parking says whether it is counted in the total. Nothing when there are none. */
fun parkedBlocks(parked: List<ParkedLine>, l: ReceiptLayout): List<ReceiptBlock> = if (parked.isEmpty()) emptyList() else buildList {
    add(ReceiptBlock.Separator)
    add(ReceiptBlock.Line("Parkoviště – čeká na platbu", bold = true))
    parked.forEach {
        add(ReceiptBlock.Line(l.twoCol("${it.title} (${it.count})", Money.format(it.total))))
        add(ReceiptBlock.Line(if (it.counted) "  započteno do celkem" else "  nezapočteno"))
    }
}
