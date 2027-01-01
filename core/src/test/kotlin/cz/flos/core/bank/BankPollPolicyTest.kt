package cz.flos.core.bank

import cz.flos.core.bank.BankPollPolicy.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BankPollPolicyTest {
    private val now = 10_000_000_000L
    private val min = 60_000L

    @Test fun nothingWaitingMeansOneCheckAnHour() {
        assertEquals(BankPollPolicy.IDLE_MS, BankPollPolicy.intervalMs(Source.FIO, now, null, null))
        assertEquals(BankPollPolicy.IDLE_MS, BankPollPolicy.intervalMs(Source.CSOB, now, null, null))
    }

    @Test fun mailboxKeepsOneMinute() {
        assertEquals(min, BankPollPolicy.intervalMs(Source.MAIL, now, null, null))
    }

    @Test fun qrOnScreenIsFastThenSlower() {
        assertEquals(30_000L, BankPollPolicy.intervalMs(Source.FIO, now, now - min, null))
        assertEquals(20_000L, BankPollPolicy.intervalMs(Source.CSOB, now, now - min, null))
        assertEquals(min, BankPollPolicy.intervalMs(Source.FIO, now, now - 5 * min, null))
    }

    @Test fun waitingReceiptSlowsDownButNeverToAnHour() {
        assertEquals(30_000L, BankPollPolicy.intervalMs(Source.FIO, now, null, now - 2 * min))
        assertEquals(30_000L, BankPollPolicy.intervalMs(Source.CSOB, now, null, now - 2 * min))
        assertEquals(min, BankPollPolicy.intervalMs(Source.FIO, now, null, now - 10 * min))
        assertEquals(2 * min, BankPollPolicy.intervalMs(Source.FIO, now, null, now - 20 * min))
        assertEquals(5 * min, BankPollPolicy.intervalMs(Source.FIO, now, null, now - 60 * min))
        assertEquals(10 * min, BankPollPolicy.intervalMs(Source.FIO, now, null, now - 3 * 60 * min))
        // Parked on one day, paid on the next.
        assertEquals(5 * min, BankPollPolicy.intervalMs(Source.CSOB, now, null, now - 26 * 60 * min))
    }

    @Test fun fileBeingPreparedIsAskedForAfterAMinute() {
        assertEquals(min, BankPollPolicy.intervalMs(Source.CSOB, now, null, null, filePending = true))
        assertEquals(min, BankPollPolicy.intervalMs(Source.CSOB, now, null, now - 26 * 60 * min, filePending = true))
        assertEquals(20_000L, BankPollPolicy.intervalMs(Source.CSOB, now, now - min, null, filePending = true))
    }

    @Test fun csobKeepsWithinTheBankLimit() {
        val calls = (0 until 25).map { now - it * 30_000L }
        assertFalse(BankPollPolicy.csobMayCall(now, calls))
        assertTrue(BankPollPolicy.csobMayCall(now + 21 * min, calls))
        assertTrue(BankPollPolicy.csobMayCall(now, calls.drop(1)))
    }

    @Test fun csobFastPathFitsTheLimit() {
        // A QR code on screen for 20 minutes: 3 minutes every 20 s, then every minute.
        var t = 0L; var last = -1_000_000L; val calls = mutableListOf<Long>()
        while (t < 20 * min) {
            if (t - last >= BankPollPolicy.intervalMs(Source.CSOB, t, 0L, null) && BankPollPolicy.csobMayCall(t, calls)) { calls += t; last = t }
            t += 5_000
        }
        assertTrue(calls.size <= BankPollPolicy.CSOB_MAX_CALLS)
    }
}
