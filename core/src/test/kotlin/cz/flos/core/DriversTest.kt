package cz.flos.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DriversTest {
    @Test fun addressFromTheOrderNote() {
        val note = WebOrders.ticketNote("WEB 15 · Rozvoz · hotovo 19:30 · Hotově",
            WebOrder(WebOrders.DELIVERY, emptyList(), WebCustomer("Jan Novák", "777 123 456", "Ostrožná 12", "Novák"), agreedTerms = true))
        assertEquals("Ostrožná 12", Drivers.addressFromNote(note))
        assertEquals("Jan Novák", Drivers.customerFromNote(note))
        assertEquals("777 123 456", Drivers.phoneFromNote(note))
        assertNull(Drivers.addressFromNote("Stůl 4"))
        assertEquals("Ostrožná 12, Opava", Drivers.routeAddress(" Ostrožná  12 ", "Opava"))
        assertEquals("Ostrožná 12, OPAVA", Drivers.routeAddress("Ostrožná 12, OPAVA", "Opava"))
        assertEquals("Ostrožná 12", Drivers.routeAddress("Ostrožná 12", ""))
    }

    @Test fun routeOnlyWhenWorthIt() {
        val lat = 49.9381; val lon = 17.9026
        assertTrue(Drivers.needsRoute(Drivers.RETURNING, 0, lat, lon, null, null, null))
        assertFalse(Drivers.needsRoute(Drivers.FREE, 0, lat, lon, null, null, null))
        // Back: every 2 min after 300 m; out: every 5 min after 500 m.
        assertFalse(Drivers.needsRoute(Drivers.RETURNING, 60_000, lat + 0.01, lon, 0, lat, lon))
        assertTrue(Drivers.needsRoute(Drivers.RETURNING, 120_000, lat + 0.01, lon, 0, lat, lon))
        assertFalse(Drivers.needsRoute(Drivers.RETURNING, 600_000, lat + 0.001, lon, 0, lat, lon))
        assertFalse(Drivers.needsRoute(Drivers.OUT, 200_000, lat + 0.01, lon, 0, lat, lon))
        assertTrue(Drivers.needsRoute(Drivers.OUT, 300_000, lat + 0.01, lon, 0, lat, lon))
        assertEquals(1112.0, Drivers.distanceM(lat, lon, lat + 0.01, lon), 2.0)
    }

    @Test fun timesAndAlert() {
        assertEquals(600_000 + 2 * Drivers.HANDOVER_MS, Drivers.etaAt(0, 600, 2))
        assertEquals(5, Drivers.minutesLeft(4 * 60_000 + 1, 0))
        assertEquals(0, Drivers.minutesLeft(0, 10))
        assertTrue(Drivers.alertDue(300_000, 0, 5, false))
        assertFalse(Drivers.alertDue(300_001, 0, 5, false))
        assertFalse(Drivers.alertDue(100, 0, 5, true))
        assertEquals("Marek bude zpět za 4 min", Drivers.backText("Marek", 4))
        assertEquals("Marek will be back in 4 min", Drivers.backText("Marek", 4, en = true))
        assertNull(Drivers.cleaned(DriverOrderIn("A", "  ")))
    }
}
