package cz.flos.core.bank

/**
 * When the till asks a bank API (Fio, ČSOB Business Connector) for new payments.
 *
 * Banks dislike being asked all the time (Fio warned that it may block a token), so the till asks
 * only while a payment is really expected:
 *  - a QR code is on the screen: fast for the first minutes ([FAST_MS], ČSOB a bit slower), then every minute;
 *  - a receipt / order waits for a transfer: every 30 s for 5 minutes, then 1, 2 and 5 minutes, and
 *    after [WAIT_LIMIT_MS] (two hours) it is left to the hourly check;
 *  - nothing waits: one check an hour ([IDLE_MS]), so a stray payment is still found.
 * A mailbox (bank e-mails) is not a bank API and keeps the old one-minute check.
 */
object BankPollPolicy {
    const val FAST_MS = 30_000L
    const val CSOB_FAST_MS = 20_000L
    const val IDLE_MS = 60 * 60_000L
    const val WAIT_LIMIT_MS = 2 * 60 * 60_000L
    const val MAIL_MS = 60_000L

    /** ČSOB allows 30 calls in 20 minutes; Flos keeps a few for the "Test" button and manual checks. */
    const val CSOB_WINDOW_MS = 20 * 60_000L
    const val CSOB_MAX_CALLS = 25

    enum class Source { MAIL, FIO, CSOB }

    /**
     * Milliseconds between two checks right now. [qrShownSince] is when a QR code appeared on the
     * screen (null = none shown), [newestWaitingSince] the creation time of the newest receipt or order
     * still waiting for its transfer (null = none).
     */
    fun intervalMs(source: Source, now: Long, qrShownSince: Long?, newestWaitingSince: Long?): Long {
        if (source == Source.MAIL) return MAIL_MS
        val fast = if (source == Source.CSOB) CSOB_FAST_MS else FAST_MS
        val candidates = mutableListOf(IDLE_MS)
        if (qrShownSince != null) {
            val age = (now - qrShownSince).coerceAtLeast(0)
            candidates += if (age < 3 * 60_000L) fast else 60_000L
        }
        if (newestWaitingSince != null) {
            val age = (now - newestWaitingSince).coerceAtLeast(0)
            candidates += when {
                age < 5 * 60_000L -> maxOf(fast, FAST_MS)
                age < 15 * 60_000L -> 60_000L
                age < 30 * 60_000L -> 2 * 60_000L
                age < WAIT_LIMIT_MS -> 5 * 60_000L
                else -> IDLE_MS
            }
        }
        return candidates.min()
    }

    /** True when one more ČSOB call keeps within the bank's limit, given the times of the recent calls. */
    fun csobMayCall(now: Long, recentCalls: List<Long>): Boolean =
        recentCalls.count { now - it < CSOB_WINDOW_MS } < CSOB_MAX_CALLS
}
