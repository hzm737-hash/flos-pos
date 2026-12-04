package cz.flos.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One more printer besides the main receipt printer (kitchen 58 mm, bar …). Each has its own
 * connection, paper, letters and what it prints; the main printer stays in the usual settings.
 */
@Serializable data class PrinterProfile(
    val id: String,
    val name: String = "Kuchyně",
    /** KITCHEN, BAR or RECEIPT (a second receipt printer). */
    val role: String = KITCHEN,
    val enabled: Boolean = true,
    /** BLUETOOTH, NETWORK, USB / COM, as the till's printer types are named. */
    val type: String = "NETWORK",
    val address: String = "",
    val host: String = "",
    val port: Int = 9100,
    /** 58 or 80. */
    val paperMm: Int = 58,
    /** ASCII, CP852 or CP1250. */
    val charset: String = "CP852",
    val copies: Int = 1,
    /** Big letters (kitchen tickets read from a distance). */
    val bigText: Boolean = true,
    /** Prints the order tickets (kitchen/bar): when an order or table bill is sent. */
    val printsOrders: Boolean = true,
    /** Prints a ticket for paid quick sales too (counter sale without a saved order). */
    val printsPaidSales: Boolean = false,
    /** Prints a copy of every receipt (role RECEIPT). */
    val printsReceipts: Boolean = false,
    /** Only these categories (names); empty = everything. */
    val categories: List<String> = emptyList(),
    val showPrices: Boolean = false,
    val showCustomer: Boolean = true,
    val showTable: Boolean = true,
    val showWaiter: Boolean = true,
    val showTime: Boolean = true,
    val showNotes: Boolean = true,
    val cut: Boolean = true,
    val beep: Boolean = false,
    /** Another profile's id used when this printer does not answer. */
    val backupId: String = "",
) {
    val paper: PaperWidth get() = if (paperMm >= 80) PaperWidth.MM80 else PaperWidth.MM58
    val printerCharset: PrinterCharset get() = PrinterCharset.entries.firstOrNull { it.name == charset } ?: PrinterCharset.CP852

    /** True when the line of [category] belongs on this printer. */
    fun takes(category: String?): Boolean =
        categories.isEmpty() || categories.any { Availability.key(it) == Availability.key(category.orEmpty()) }

    companion object {
        const val KITCHEN = "KITCHEN"
        const val BAR = "BAR"
        const val RECEIPT = "RECEIPT"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        fun parse(text: String?): List<PrinterProfile> =
            text?.takeIf { it.isNotBlank() }?.let { runCatching { json.decodeFromString<List<PrinterProfile>>(it) }.getOrNull() } ?: emptyList()
        fun encode(list: List<PrinterProfile>): String = json.encodeToString(list)
    }
}

/** A line on a kitchen / bar ticket. */
data class TicketLine(val name: String, val qty: Double, val category: String = "", val gross: Long = 0, val change: String = "")

/**
 * The kitchen or bar ticket: big letters, no prices unless asked, grouped by category, a half & half
 * pizza as one block, changes marked ZMĚNA and cancelled lines STORNO.
 */
object KitchenTicket {
    fun layout(
        p: PrinterProfile, title: String, lines: List<TicketLine>, table: String? = null, waiter: String = "",
        time: String = "", note: String = "", width: Int = p.paper.chars,
    ): List<ReceiptBlock> = buildList {
        add(ReceiptBlock.Line(p.name.uppercase(), Align.CENTER, bold = true))
        add(ReceiptBlock.Line(title, Align.CENTER, bold = true, large = true))
        if (p.showTable && !table.isNullOrBlank()) add(ReceiptBlock.Line("STŮL $table", Align.CENTER, bold = true, large = true))
        val info = listOfNotNull(time.takeIf { p.showTime && it.isNotBlank() }, waiter.takeIf { p.showWaiter && it.isNotBlank() }).joinToString(" · ")
        if (info.isNotBlank()) add(ReceiptBlock.Line(info, Align.CENTER))
        if (p.showCustomer && note.isNotBlank()) addAll(ReceiptLayout(width).noteLines(note, bold = true))
        add(ReceiptBlock.Separator)
        val groups = lines.groupBy { it.category.ifBlank { "" } }
        for ((cat, items) in groups) {
            if (cat.isNotBlank() && groups.size > 1) add(ReceiptBlock.Line("— ${cat.uppercase()} —", Align.CENTER, bold = true))
            for (l in items) {
                val (base, lineNote) = LineNote.split(l.name)
                val mark = when (l.change) { "STORNO" -> "STORNO "; "ZMĚNA" -> "ZMĚNA "; else -> "" }
                val qty = Qty.format(kotlin.math.abs(l.qty)) + "x "
                val textWidth = if (p.bigText) width / 2 else width
                val half = PrintNames.halfHalf(PrintNames.clean(base))
                val head = if (half != null) "PŮL NA PŮL" else PrintNames.clean(base)
                ReceiptLayout.wrap(mark + qty + head, textWidth).forEach { add(ReceiptBlock.Line(it, bold = true, large = p.bigText)) }
                if (half != null) ReceiptLayout(width).halfLines(half).forEach { add(ReceiptBlock.Line(it, bold = true, tall = p.bigText)) }
                if (p.showNotes && lineNote.isNotBlank()) ReceiptLayout.wrap("  ! $lineNote", width).forEach { add(ReceiptBlock.Line(it, bold = true, tall = p.bigText)) }
                if (p.showPrices && l.gross != 0L) add(ReceiptBlock.Line(Money.format(l.gross), Align.RIGHT))
                add(ReceiptBlock.Feed(1))
            }
        }
        add(ReceiptBlock.Feed(3))
    }

    /** Text for the test print: every Czech letter, so the right code page can be chosen. */
    const val CZECH_TEST = "Příliš žluťoučký kůň úpěl ďábelské ódy. ĚŠČŘŽÝÁÍÉÚŮĎŤŇ ěščřžýáíéúůďťň Kč"
}
