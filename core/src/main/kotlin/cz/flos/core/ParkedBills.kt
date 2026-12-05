package cz.flos.core

/**
 * Parked bills (zaparkované účty): a bill the guest has not paid yet. It gets a pre-bill with its own
 * number "P-0001" and a QR payment, but no receipt number and nothing in EET. Only when it is paid does
 * it get the next normal receipt number and go to EET; a cancelled parked bill leaves no gap in the receipts.
 */
object ParkedBills {
    /** "P-0007". */
    fun label(number: Int): String = "P-" + number.toString().padStart(4, '0')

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
