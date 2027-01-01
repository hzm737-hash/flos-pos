package cz.flos.core

/** A paid receipt reduced to its cash. Times in epoch milliseconds, amounts in haléře. */
data class CashReceipt(
    /** The day the bill belongs to: when it was opened (paid at once = [paidAt]). */
    val openedAt: Long,
    val paidAt: Long,
    /** When it was cancelled (storno); null = valid. */
    val cancelledAt: Long? = null,
    val cash: Long,
    /** Cash tip on top of [cash]. */
    val tip: Long = 0,
)

/**
 * Why the cash of the day close and the cash that really went into the drawer that day differ. The day close counts a
 * bill on the day it was opened, the drawer on the day it was paid; this goes from one to the other, line by line.
 */
data class DayCash(
    /** "Hotově" of the day close: bills opened on the day. */
    val report: Long,
    /** Bills of earlier days paid in cash on the day. */
    val older: Long = 0,
    /** Bills of the day paid in cash only on a later day. */
    val later: Long = 0,
    val tips: Long = 0,
    /** Stornos that fall on another day than the payment: cash returned today for older receipts is below zero. */
    val stornos: Long = 0,
) {
    /** Cash that came into the drawer on the day (returned cash taken off, deposits and withdrawals not included). */
    val received: Long get() = report + older - later + tips + stornos

    val differs: Boolean get() = received != report

    /** Label and amount of each line; lines with nothing are left out. */
    fun rows(): List<Pair<String, Long>> = buildList {
        add("Hotově podle uzávěrky" to report)
        if (older != 0L) add("+ hotově za starší účty" to older)
        if (later != 0L) add("− zaplaceno až později" to -later)
        if (tips != 0L) add("+ spropitné hotově" to tips)
        if (stornos != 0L) add("Storna z jiného dne" to stornos)
    }

    companion object {
        /** [receipts] = every paid receipt (cancelled too) opened, paid or cancelled in [from, to). */
        fun of(receipts: List<CashReceipt>, from: Long, to: Long): DayCash {
            val day = from until to
            val valid = receipts.filter { it.cancelledAt == null }
            val cancelled = receipts.filter { it.cancelledAt != null }
            return DayCash(
                report = valid.filter { it.openedAt in day }.sumOf { it.cash },
                older = valid.filter { it.openedAt !in day && it.paidAt in day }.sumOf { it.cash },
                later = valid.filter { it.openedAt in day && it.paidAt !in day }.sumOf { it.cash },
                tips = valid.filter { it.paidAt in day }.sumOf { it.tip },
                stornos = cancelled.filter { it.paidAt in day }.sumOf { it.cash + it.tip } -
                    cancelled.filter { it.cancelledAt!! in day }.sumOf { it.cash + it.tip },
            )
        }
    }
}

/** A parked bill, still waiting ([paidAt] null) or paid, for the parking lines of a shift. */
data class ParkedMoney(
    val openedAt: Long,
    val paidAt: Long?,
    val kind: ParkedBills.Kind,
    val total: Long,
    /** One guest's part of a split parked bill: its money counts, but it is not a bill of its own. */
    val part: Boolean = false,
) {
    /** Parked in [from]..[to] and not paid by [to]: what the close of that shift showed as waiting. */
    fun waitedAt(from: Long, to: Long): Boolean = openedAt in from..to && (paidAt == null || paidAt > to)

    /** A Parkoviště QR bill of an earlier shift paid in [from]..[to]: the earlier close counted it already. */
    fun countedBefore(from: Long, to: Long): Boolean =
        kind == ParkedBills.Kind.QR && openedAt < from && paidAt != null && paidAt in from..to

    companion object {
        fun waiting(bills: List<ParkedMoney>, from: Long, to: Long): List<ParkedLine> = ParkedBills.Kind.entries.map { kind ->
            val own = bills.filter { it.kind == kind && it.waitedAt(from, to) }
            ParkedLine(kind.title, own.count { !it.part }, own.sumOf { it.total }, counted = kind == ParkedBills.Kind.QR)
        }
    }
}

/** "Nezaplacené objednávky": orders and tables with no receipt yet, so they are in no total. Nothing when there are none. */
fun openOrderBlocks(open: ParkedLine?, l: ReceiptLayout): List<ReceiptBlock> = if (open == null || open.count == 0) emptyList() else listOf(
    ReceiptBlock.Separator,
    ReceiptBlock.Line(l.twoCol("${open.title} (${open.count})", Money.format(open.total)), bold = true),
    ReceiptBlock.Line("  nezapočteno, bez účtenky"),
)
