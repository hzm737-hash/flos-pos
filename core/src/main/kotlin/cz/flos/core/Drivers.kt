package cz.flos.core

import kotlinx.serialization.Serializable
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// Drivers and when they are back ("Řidiči"): the till hands a delivery to a driver, the driver's phone
// page (flos.gnocco.cz/rid/<link>) says when they leave, deliver and come back, and the back office works
// out the time of return with a route from Google. The till and the owner's phone are told a few minutes
// before the driver is back, so the kitchen can time the next pizzas.

/** A delivery the till hands to a driver. [amount] in haléř; [payment] as the customer pays ("Hotově", "QR"…). */
@Serializable data class DriverOrderIn(
    val ref: String,
    val address: String,
    val label: String = "",
    val customer: String = "",
    val phone: String = "",
    val amount: Long = 0,
    val payment: String = "",
    val note: String = "",
)

@Serializable data class DriverOrderView(
    val id: Long,
    val ref: String,
    val address: String = "",
    val label: String = "",
    val customer: String = "",
    val phone: String = "",
    val amount: Long = 0,
    val payment: String = "",
    val note: String = "",
    val deliveredAt: Long? = null,
    /** Taken on the current trip (false: waits for the next one). */
    val inTrip: Boolean = false,
)

/**
 * One driver as the till sees them. [status] is one of [Drivers.FREE], [Drivers.READY], [Drivers.OUT],
 * [Drivers.RETURNING]. [etaAt]: when they are expected back (epoch ms); [estimate]: true when it is not
 * from the driver's live position. [alert]: the "back in a few minutes" alert of trip [tripId] is due.
 */
@Serializable data class DriverView(
    val id: Long,
    val name: String,
    val status: String = Drivers.FREE,
    val since: Long? = null,
    val tripId: Long? = null,
    val etaAt: Long? = null,
    val estimate: Boolean = true,
    val alert: Boolean = false,
    val positionAt: Long? = null,
    val orders: List<DriverOrderView> = emptyList(),
)

/** Everything the till shows; [enabled] = switched on in the back office (Řidiči). */
@Serializable data class DriverBoard(
    val enabled: Boolean = false,
    val alertMinutes: Int = Drivers.DEFAULT_ALERT_MINUTES,
    val drivers: List<DriverView> = emptyList(),
    val serverTime: Long = 0,
)

/** A position from the driver's phone; [accuracy] in metres. */
@Serializable data class DriverPosition(val lat: Double, val lon: Double, val accuracy: Double? = null)

object Drivers {
    const val FREE = "FREE"
    /** Has deliveries waiting, not left yet. */
    const val READY = "READY"
    /** On the way to the customers. */
    const val OUT = "OUT"
    /** On the way back. */
    const val RETURNING = "RETURNING"

    const val DEFAULT_ALERT_MINUTES = 5
    /** Time at the customer's door (handing over, paying), added for every stop still to make. */
    const val HANDOVER_MS = 3 * 60_000L
    /** One drive when no route can be had (no key, Google not answering): a short town trip. */
    const val FALLBACK_LEG_MS = 8 * 60_000L
    /** Back at the restaurant: closer than this ends the trip by itself. */
    const val HOME_RADIUS_M = 120.0

    /** On the way back the route is asked again after this long, if the driver moved [RETURN_MOVE_M]. */
    const val RETURN_REROUTE_MS = 2 * 60_000L
    const val RETURN_MOVE_M = 300.0
    /** On the way out (the return time matters less yet) only this often. */
    const val OUT_REROUTE_MS = 5 * 60_000L
    const val OUT_MOVE_M = 500.0

    /** Positions older than this after the trip are deleted, with the customers' details of its deliveries. */
    const val KEEP_MS = 24 * 60 * 60_000L

    fun statusText(status: String): String = when (status) {
        READY -> "Čeká na odjezd"
        OUT -> "Rozváží"
        RETURNING -> "Vrací se"
        else -> "Volný"
    }

    /** Distance in metres between two positions (haversine; plenty for a town). */
    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).let { it * it } + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).let { it * it }
        return 2 * r * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /**
     * Whether a new position is worth asking Google for a new route: not more often than every
     * [RETURN_REROUTE_MS] on the way back ([OUT_REROUTE_MS] on the way out), and only after the driver
     * really moved (a driver waiting at a door costs nothing). Never routed yet: yes.
     */
    fun needsRoute(status: String, now: Long, lat: Double, lon: Double, routedAt: Long?, routedLat: Double?, routedLon: Double?): Boolean {
        if (status != OUT && status != RETURNING) return false
        if (routedAt == null || routedLat == null || routedLon == null) return true
        val every = if (status == RETURNING) RETURN_REROUTE_MS else OUT_REROUTE_MS
        val move = if (status == RETURNING) RETURN_MOVE_M else OUT_MOVE_M
        return now - routedAt >= every && distanceM(routedLat, routedLon, lat, lon) >= move
    }

    /** When the driver is back: the drive ([driveSeconds]) from now plus a handover at each of [stops]. */
    fun etaAt(now: Long, driveSeconds: Long, stops: Int): Long = now + driveSeconds * 1000 + stops * HANDOVER_MS

    /** Without any route: a short drive to each stop and back, plus the handovers. */
    fun fallbackEtaAt(now: Long, stops: Int): Long = now + (stops + 1) * FALLBACK_LEG_MS + stops * HANDOVER_MS

    /** Whole minutes until [etaAt], rounded up (0 when due). */
    fun minutesLeft(etaAt: Long, now: Long): Int = if (etaAt <= now) 0 else ((etaAt - now + 59_999) / 60_000).toInt()

    /** The "back in a few minutes" alert is due: back within [alertMinutes] and not told yet. */
    fun alertDue(etaAt: Long?, now: Long, alertMinutes: Int, alerted: Boolean): Boolean =
        !alerted && etaAt != null && etaAt - now <= alertMinutes * 60_000L

    /** "Marek bude zpět za 4 min" (Czech) for the till banner and the owner's phone. */
    fun backText(name: String, minutes: Int, en: Boolean = false): String = when {
        en && minutes <= 0 -> "$name is about to be back"
        en -> "$name will be back in $minutes min"
        minutes <= 0 -> "$name bude každou chvíli zpět"
        else -> "$name bude zpět za $minutes min"
    }

    /**
     * The street address for the route, with the town added when the till wrote only the street
     * ("Ostrožná 12" → "Ostrožná 12, Opava"), so Google finds the right street.
     */
    fun routeAddress(address: String, city: String): String {
        val a = address.trim().replace(Regex("\\s+"), " ")
        val c = city.trim()
        if (c.isEmpty() || a.isEmpty() || a.contains(c, ignoreCase = true)) return a
        return "$a, $c"
    }

    /** The delivery address from an order's note ("Adresa: Ostrožná 12 (zvonek: Novák)"), without the bell. */
    fun addressFromNote(note: String): String? = line(note, "Adresa:")?.replace(Regex("""\s*\(zvonek:[^)]*\)\s*$"""), "")?.trim()?.takeIf { it.isNotEmpty() }

    fun customerFromNote(note: String): String? = line(note, "Zákazník:")
    fun phoneFromNote(note: String): String? = line(note, "Tel.:")
    fun paymentFromNote(note: String): String? = line(note, "Platba:")?.removeSuffix(" při převzetí")
    fun remarkFromNote(note: String): String? = line(note, "Pozn.:")

    private fun line(note: String, prefix: String): String? =
        note.lineSequence().map { it.trim() }.firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)?.trim()?.takeIf { it.isNotEmpty() }

    /** Trims what the till sends; null when there is no address to drive to. */
    fun cleaned(o: DriverOrderIn): DriverOrderIn? {
        val address = o.address.trim().take(300)
        if (address.isEmpty()) return null
        return o.copy(
            ref = o.ref.trim().take(60), address = address, label = o.label.trim().take(300), customer = o.customer.trim().take(120),
            phone = o.phone.trim().take(40), amount = o.amount.coerceIn(0, 100_000_000), payment = o.payment.trim().take(60), note = o.note.trim().take(500),
        )
    }
}
