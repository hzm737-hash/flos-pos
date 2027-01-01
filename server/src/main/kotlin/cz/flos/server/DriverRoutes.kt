package cz.flos.server

import cz.flos.core.DriverBoard
import cz.flos.core.DriverOrderIn
import cz.flos.core.DriverOrderView
import cz.flos.core.DriverPosition
import cz.flos.core.DriverView
import cz.flos.core.Drivers
import cz.flos.server.WebPush.vapid
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.serialization.Serializable
import java.sql.Connection
import java.sql.ResultSet

@Serializable data class DriverSettingsDto(
    val enabled: Boolean = false,
    /** Where the drivers return to (the restaurant); empty = the address of the first sale point. */
    val homeAddress: String = "",
    /** Added to delivery addresses that name only the street ("Ostrožná 12" → "Ostrožná 12, Opava"). */
    val city: String = "",
    val alertMinutes: Int = Drivers.DEFAULT_ALERT_MINUTES,
    /** Also a notification when a driver leaves. */
    val notifyLeave: Boolean = false,
)
@Serializable data class DriverDto(val id: Long = 0, val name: String = "", val phone: String = "", val active: Boolean = true, val consentAt: Long? = null)
@Serializable data class DriverAdmin(
    val settings: DriverSettingsDto,
    val drivers: List<DriverDto>,
    val board: DriverBoard,
    /** FLOS_ROUTING_KEY is set (Google routes); without it the return time is a rough estimate. */
    val routing: Boolean,
    /** The server's Web Push key for PushManager.subscribe(). */
    val pushKey: String,
    /** How many phones of this company get notifications. */
    val pushPhones: Int,
)
@Serializable data class DriverLink(val path: String)
/** What the driver's phone page shows. [tracking]: the phone should send its position now (a trip is on). */
@Serializable data class DriverPage(
    val name: String,
    val business: String,
    val status: String,
    val consent: Boolean,
    val tracking: Boolean,
    val etaAt: Long? = null,
    val estimate: Boolean = true,
    val serverTime: Long,
    val orders: List<DriverOrderView> = emptyList(),
)
/** A tap on the driver's page, with the position when the phone gave one. */
@Serializable data class DriverTap(val lat: Double? = null, val lon: Double? = null, val accuracy: Double? = null)

/** Trips left open longer than this (the driver forgot "Jsem zpět") end by themselves. */
private const val TRIP_MAX_MS = 6 * 60 * 60_000L

/**
 * Drivers and the time of their return: the trips, the routes and the alerts. [router] asks Google for
 * routes (null = no key: rough estimates only); [push] sends a notification to the company's phones.
 */
class DriverService(
    private val db: Db,
    private val router: Router?,
    private val push: (orgId: Long, message: PushMessage) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    val routing: Boolean get() = router != null

    private data class Trip(
        val id: Long, val orgId: Long, val driverId: Long, val leftAt: Long, val etaAt: Long?, val estimate: Boolean,
        val routedAt: Long?, val routedLat: Double?, val routedLon: Double?, val positionAt: Long?, val alertedAt: Long?,
    )

    private data class Settings(val dto: DriverSettingsDto, val homeLat: Double?, val homeLon: Double?)

    private fun ResultSet.double(col: String): Double? = getDouble(col).let { if (wasNull()) null else it }

    private fun Connection.trip(id: Long?): Trip? = id?.let {
        queryOne("SELECT * FROM driver_trips WHERE id = ?", it) { r ->
            Trip(r.getLong("id"), r.getLong("org_id"), r.getLong("driver_id"), r.getLong("left_at"), r.longOrNull("eta_at"), r.getBoolean("eta_estimate"),
                r.longOrNull("routed_at"), r.double("routed_lat"), r.double("routed_lon"), r.longOrNull("position_at"), r.longOrNull("alerted_at"))
        }
    }

    private fun Connection.settings(orgId: Long): Settings {
        val s = queryOne("SELECT * FROM driver_settings WHERE org_id = ?", orgId) { r ->
            Settings(DriverSettingsDto(r.getBoolean("enabled"), r.getString("home_address"), r.getString("city"), r.getInt("alert_minutes"), r.getBoolean("notify_leave")),
                r.double("home_lat"), r.double("home_lon"))
        } ?: Settings(DriverSettingsDto(), null, null)
        // The restaurant's address: set here, else the first sale point's.
        if (s.dto.homeAddress.isNotBlank()) return s
        val branch = queryOne("SELECT address FROM branches WHERE org_id = ? AND address <> '' ORDER BY id", orgId) { it.getString(1) }.orEmpty()
        return s.copy(dto = s.dto.copy(homeAddress = branch))
    }

    fun Connection.settingsDto(orgId: Long): DriverSettingsDto = settings(orgId).dto

    fun Connection.saveSettings(orgId: Long, s: DriverSettingsDto) {
        val clean = s.copy(homeAddress = s.homeAddress.trim().take(300), city = s.city.trim().take(80), alertMinutes = s.alertMinutes.coerceIn(1, 30))
        val old = queryOne("SELECT home_address FROM driver_settings WHERE org_id = ?", orgId) { it.getString(1) }
        val now = clock()
        if (old == null) {
            update("INSERT INTO driver_settings (org_id, enabled, home_address, city, alert_minutes, notify_leave, updated_at) VALUES (?,?,?,?,?,?,?)",
                orgId, clean.enabled, clean.homeAddress, clean.city, clean.alertMinutes, clean.notifyLeave, now)
        } else {
            update("UPDATE driver_settings SET enabled = ?, home_address = ?, city = ?, alert_minutes = ?, notify_leave = ?, updated_at = ? WHERE org_id = ?",
                clean.enabled, clean.homeAddress, clean.city, clean.alertMinutes, clean.notifyLeave, now, orgId)
            // A new address: where Google puts the restaurant is learnt again.
            if (old != clean.homeAddress) update("UPDATE driver_settings SET home_lat = NULL, home_lon = NULL WHERE org_id = ?", orgId)
        }
    }

    private fun Connection.orders(sql: String, vararg params: Any?): List<DriverOrderView> = query(sql, *params) { r ->
        DriverOrderView(r.getLong("id"), r.getString("ref"), r.getString("address").orEmpty(), r.getString("label").orEmpty(), r.getString("customer").orEmpty(),
            r.getString("phone").orEmpty(), r.getLong("amount"), r.getString("payment"), r.getString("note").orEmpty(), r.longOrNull("delivered_at"),
            inTrip = r.longOrNull("trip_id") != null)
    }

    /** Orders of the driver still on the road or waiting: the current trip's and the next one's. */
    private fun Connection.openOrders(driverId: Long): List<DriverOrderView> =
        orders("SELECT * FROM driver_orders WHERE driver_id = ? AND NOT done ORDER BY id", driverId)

    fun Connection.board(orgId: Long): DriverBoard {
        val s = settings(orgId).dto
        val now = clock()
        val drivers = query("SELECT id, name, status, status_at, trip_id FROM drivers WHERE org_id = ? AND active ORDER BY name, id", orgId) { r ->
            listOf(r.getLong(1), r.getString(2), r.getString(3), r.longOrNull("status_at"), r.longOrNull("trip_id"))
        }.map { (id, name, status, since, tripId) ->
            val trip = trip(tripId as Long?)
            DriverView(id as Long, name as String, status as String, since as Long?, trip?.id, trip?.etaAt, trip?.estimate ?: true,
                alert = trip?.alertedAt != null, positionAt = trip?.positionAt, orders = openOrders(id))
        }
        return DriverBoard(s.enabled, s.alertMinutes, drivers, now)
    }

    fun Connection.adminDrivers(orgId: Long): List<DriverDto> =
        query("SELECT id, name, phone, active, consent_at FROM drivers WHERE org_id = ? AND token_hash IS NOT NULL ORDER BY active DESC, name, id", orgId) {
            DriverDto(it.getLong(1), it.getString(2), it.getString(3), it.getBoolean(4), it.longOrNull("consent_at"))
        }

    // ---------- the driver's page ----------

    private data class Driver(val id: Long, val orgId: Long, val name: String, val status: String, val tripId: Long?, val consent: Boolean)

    private fun Connection.driverByToken(token: String): Driver? =
        if (!token.startsWith("r_") || token.length > 80) null else
        queryOne("SELECT id, org_id, name, status, trip_id, consent_at FROM drivers WHERE token_hash = ? AND active", Tokens.hash(token)) {
            Driver(it.getLong(1), it.getLong(2), it.getString(3), it.getString(4), it.longOrNull("trip_id"), it.longOrNull("consent_at") != null)
        }

    private fun Connection.driver(id: Long, orgId: Long): Driver? =
        queryOne("SELECT id, org_id, name, status, trip_id, consent_at FROM drivers WHERE id = ? AND org_id = ? AND active", id, orgId) {
            Driver(it.getLong(1), it.getLong(2), it.getString(3), it.getString(4), it.longOrNull("trip_id"), it.longOrNull("consent_at") != null)
        }

    private fun Connection.page(d: Driver): DriverPage {
        val trip = trip(d.tripId)
        val business = queryOne("SELECT name FROM orgs WHERE id = ?", d.orgId) { it.getString(1) }.orEmpty()
        val tracking = d.consent && trip != null && (d.status == Drivers.OUT || d.status == Drivers.RETURNING)
        return DriverPage(d.name, business, d.status, d.consent, tracking, trip?.etaAt, trip?.estimate ?: true, clock(), openOrders(d.id))
    }

    fun page(token: String): DriverPage = db.txBlocking { page(driverByToken(token) ?: throw notFound()) }

    private fun notFound() = ApiError(HttpStatusCode.NotFound, "Neplatný odkaz řidiče. Požádejte o nový.")

    fun consent(token: String): DriverPage = db.txBlocking {
        val d = driverByToken(token) ?: throw notFound()
        update("UPDATE drivers SET consent_at = ? WHERE id = ? AND consent_at IS NULL", clock(), d.id)
        page(d.copy(consent = true))
    }

    /** "Odjíždím": a new trip with all deliveries waiting for this driver. */
    fun leave(token: String, tap: DriverTap): DriverPage {
        val (d, newTrip) = db.txBlocking {
            val d = driverByToken(token) ?: throw notFound()
            if (!d.consent) throw ApiError(HttpStatusCode.Conflict, "Nejdřív potvrďte informaci o poloze.")
            if (d.status == Drivers.OUT || d.status == Drivers.RETURNING) return@txBlocking d to null
            val waiting = queryOne("SELECT COUNT(*) FROM driver_orders WHERE driver_id = ? AND NOT done AND trip_id IS NULL", d.id) { it.getLong(1) } ?: 0
            if (waiting == 0L) throw ApiError(HttpStatusCode.Conflict, "Nemáte žádnou objednávku k rozvozu.")
            val now = clock()
            val trip = insert("INSERT INTO driver_trips (org_id, driver_id, left_at) VALUES (?,?,?)", d.orgId, d.id, now)
            update("UPDATE driver_orders SET trip_id = ? WHERE driver_id = ? AND NOT done AND trip_id IS NULL", trip, d.id)
            update("UPDATE drivers SET status = ?, status_at = ?, trip_id = ? WHERE id = ?", Drivers.OUT, now, trip, d.id)
            savePosition(trip, tap, now)
            d.copy(status = Drivers.OUT, tripId = trip) to trip
        }
        if (newTrip != null) {
            reroute(newTrip, tap, force = true, startHome = tap.lat == null)
            val s = db.txBlocking { settings(d.orgId).dto }
            if (s.notifyLeave) {
                val refs = db.txBlocking { orders("SELECT * FROM driver_orders WHERE trip_id = ? ORDER BY id", newTrip) }.joinToString(", ") { it.ref.ifBlank { it.address } }
                push(d.orgId, PushMessage("${d.name} odjel", refs, "driver-${d.id}"))
            }
        }
        return db.txBlocking { page(driverByToken(token) ?: throw notFound()) }
    }

    /** "Doručeno" for one delivery; after the last one the driver is on the way back. */
    fun delivered(token: String, orderId: Long, tap: DriverTap): DriverPage {
        val trip = db.txBlocking {
            val d = driverByToken(token) ?: throw notFound()
            val tripId = d.tripId ?: throw ApiError(HttpStatusCode.Conflict, "Nejdřív zvolte Odjíždím.")
            val now = clock()
            val n = update("UPDATE driver_orders SET delivered_at = ? WHERE id = ? AND driver_id = ? AND trip_id = ? AND delivered_at IS NULL", now, orderId, d.id, tripId)
            if (n == 0) return@txBlocking null
            savePosition(tripId, tap, now)
            val left = queryOne("SELECT COUNT(*) FROM driver_orders WHERE trip_id = ? AND delivered_at IS NULL", tripId) { it.getLong(1) } ?: 0
            if (left == 0L) {
                update("UPDATE drivers SET status = ?, status_at = ? WHERE id = ?", Drivers.RETURNING, now, d.id)
                update("UPDATE driver_trips SET returning_at = ? WHERE id = ?", now, tripId)
            }
            tripId
        }
        if (trip != null) reroute(trip, tap, force = true)
        return page(token)
    }

    /** "Vracím se": on the way back now (deliveries not handed over stay with the driver for later). */
    fun returning(token: String, tap: DriverTap): DriverPage {
        val trip = db.txBlocking {
            val d = driverByToken(token) ?: throw notFound()
            val tripId = d.tripId ?: throw ApiError(HttpStatusCode.Conflict, "Nejdřív zvolte Odjíždím.")
            if (d.status == Drivers.RETURNING) return@txBlocking null
            val now = clock()
            update("UPDATE drivers SET status = ?, status_at = ? WHERE id = ?", Drivers.RETURNING, now, d.id)
            update("UPDATE driver_trips SET returning_at = ? WHERE id = ?", now, tripId)
            savePosition(tripId, tap, now)
            tripId
        }
        if (trip != null) reroute(trip, tap, force = true)
        return page(token)
    }

    /** "Jsem zpět" on the phone. */
    fun back(token: String): DriverPage = db.txBlocking {
        val d = driverByToken(token) ?: throw notFound()
        finishTrip(d.id, clock())
        page(driverByToken(token)!!)
    }

    /** "Je zpět" on the till. */
    fun backFromTill(orgId: Long, driverId: Long): Boolean = db.txBlocking {
        val d = driver(driverId, orgId) ?: return@txBlocking false
        finishTrip(d.id, clock())
        true
    }

    /** Ends the driver's trip: delivered orders are done, the rest wait for the next trip. */
    private fun Connection.finishTrip(driverId: Long, now: Long) {
        val tripId = queryOne("SELECT trip_id FROM drivers WHERE id = ?", driverId) { it.longOrNull("trip_id") }
        if (tripId != null) {
            update("UPDATE driver_trips SET back_at = ? WHERE id = ? AND back_at IS NULL", now, tripId)
            update("UPDATE driver_orders SET done = TRUE WHERE trip_id = ? AND delivered_at IS NOT NULL", tripId)
            update("UPDATE driver_orders SET trip_id = NULL WHERE trip_id = ? AND delivered_at IS NULL", tripId)
        }
        val waiting = queryOne("SELECT COUNT(*) FROM driver_orders WHERE driver_id = ? AND NOT done", driverId) { it.getLong(1) } ?: 0
        update("UPDATE drivers SET status = ?, status_at = ?, trip_id = NULL WHERE id = ?", if (waiting > 0) Drivers.READY else Drivers.FREE, now, driverId)
    }

    private fun Connection.savePosition(tripId: Long, tap: DriverTap, now: Long) {
        val lat = tap.lat ?: return
        val lon = tap.lon ?: return
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return
        insert("INSERT INTO driver_positions (trip_id, at, lat, lon, accuracy) VALUES (?,?,?,?,?)", tripId, now, lat, lon, tap.accuracy)
        update("UPDATE driver_trips SET last_lat = ?, last_lon = ?, position_at = ? WHERE id = ?", lat, lon, now, tripId)
    }

    /** A position sent every half minute during a trip. */
    fun position(token: String, p: DriverPosition): DriverPage {
        val tap = DriverTap(p.lat, p.lon, p.accuracy)
        val (tripId, home) = db.txBlocking {
            val d = driverByToken(token) ?: throw notFound()
            val tripId = d.tripId
            // Never outside a trip, and never without the driver's consent.
            if (!d.consent || tripId == null || (d.status != Drivers.OUT && d.status != Drivers.RETURNING)) return@txBlocking null to false
            val now = clock()
            savePosition(tripId, tap, now)
            val s = settings(d.orgId)
            // On the way back and at the restaurant: the trip ends by itself.
            val home = d.status == Drivers.RETURNING && s.homeLat != null && s.homeLon != null &&
                Drivers.distanceM(p.lat, p.lon, s.homeLat, s.homeLon) <= Drivers.HOME_RADIUS_M
            if (home) finishTrip(d.id, now)
            tripId to home
        }
        if (tripId != null && !home) reroute(tripId, tap, force = false)
        return page(token)
    }

    /**
     * Asks for a new route and sets the time of return. [force]: after a tap (always a new time, an
     * estimate if no route); otherwise only when [Drivers.needsRoute] says it is worth it. [startHome]:
     * just left without a position, so the route starts at the restaurant.
     */
    private fun reroute(tripId: Long, tap: DriverTap, force: Boolean, startHome: Boolean = false) {
        data class Plan(val orgId: Long, val from: RoutePoint, val stops: List<String>, val home: String, val live: Boolean, val needHome: Boolean)
        val now = clock()
        val plan = db.txBlocking {
            val trip = trip(tripId) ?: return@txBlocking null
            val status = queryOne("SELECT status FROM drivers WHERE trip_id = ?", tripId) { it.getString(1) } ?: return@txBlocking null
            val live = tap.lat != null && tap.lon != null
            if (!force && (!live || !Drivers.needsRoute(status, now, tap.lat!!, tap.lon!!, trip.routedAt, trip.routedLat, trip.routedLon))) return@txBlocking null
            val s = settings(trip.orgId)
            val city = s.dto.city
            val stops = if (status == Drivers.RETURNING) emptyList() else
                query("SELECT address FROM driver_orders WHERE trip_id = ? AND delivered_at IS NULL ORDER BY id", tripId) { Drivers.routeAddress(it.getString(1).orEmpty(), city) }
            val lastDelivered = queryOne("SELECT address FROM driver_orders WHERE trip_id = ? AND delivered_at IS NOT NULL ORDER BY delivered_at DESC, id DESC", tripId) { it.getString(1) }
            val home = Drivers.routeAddress(s.dto.homeAddress, city)
            // Coming back without delivering and without a position: from the first customer of the trip.
            val firstStop = if (status == Drivers.RETURNING && lastDelivered == null)
                queryOne("SELECT address FROM driver_orders WHERE trip_id = ? ORDER BY id", tripId) { it.getString(1) } else null
            val from = when {
                live -> RoutePoint(tap.lat, tap.lon)
                !startHome && lastDelivered != null -> RoutePoint(address = Drivers.routeAddress(lastDelivered, city))
                !startHome && firstStop != null -> RoutePoint(address = Drivers.routeAddress(firstStop, city))
                else -> RoutePoint(address = home)
            }
            Plan(trip.orgId, from, stops, home, live, s.homeLat == null)
        } ?: return
        val r = router
        val result = if (r != null && plan.home.isNotBlank()) runCatching { r.route(plan.from, plan.stops, plan.home) }.getOrNull() else null
        db.txBlocking {
            if (result != null) {
                val eta = Drivers.etaAt(now, result.seconds, plan.stops.size)
                update("UPDATE driver_trips SET eta_at = ?, eta_estimate = ?, routed_at = ?, routed_lat = ?, routed_lon = ? WHERE id = ? AND back_at IS NULL",
                    eta, !plan.live, now, plan.from.lat, plan.from.lon, tripId)
                if (plan.needHome && result.endLat != null && result.endLon != null) {
                    update("UPDATE driver_settings SET home_lat = ?, home_lon = ? WHERE org_id = ?", result.endLat, result.endLon, plan.orgId)
                }
            } else if (force) {
                // No route (no key, the daily limit, Google not answering): a rough time; it counts down from here.
                update("UPDATE driver_trips SET eta_at = ?, eta_estimate = TRUE WHERE id = ? AND back_at IS NULL", Drivers.fallbackEtaAt(now, plan.stops.size), tripId)
            }
        }
    }

    // ---------- every 20 seconds ----------

    /** Sends the "back in a few minutes" alerts that are due, ends forgotten trips and deletes old positions. */
    fun tick() {
        data class Open(val id: Long, val orgId: Long, val driverId: Long, val etaAt: Long?, val leftAt: Long, val name: String, val alerted: Boolean)
        data class Alert(val orgId: Long, val driverId: Long, val title: String, val business: String)
        val now = clock()
        val due = db.txBlocking {
            val open = query("SELECT t.id, t.org_id, t.driver_id, t.eta_at, t.left_at, d.name, t.alerted_at FROM driver_trips t JOIN drivers d ON d.id = t.driver_id " +
                "WHERE t.back_at IS NULL") { r ->
                Open(r.getLong(1), r.getLong(2), r.getLong(3), r.longOrNull("eta_at"), r.getLong(5), r.getString(6), r.longOrNull("alerted_at") != null)
            }
            val alerts = mutableListOf<Alert>()
            for (t in open) {
                if (now - t.leftAt > TRIP_MAX_MS) { finishTrip(t.driverId, now); continue }
                val s = settings(t.orgId).dto
                if (!s.enabled || !Drivers.alertDue(t.etaAt, now, s.alertMinutes, t.alerted)) continue
                if (update("UPDATE driver_trips SET alerted_at = ? WHERE id = ? AND alerted_at IS NULL", now, t.id) == 0) continue
                val business = queryOne("SELECT name FROM orgs WHERE id = ?", t.orgId) { it.getString(1) }.orEmpty()
                alerts += Alert(t.orgId, t.driverId, Drivers.backText(t.name, Drivers.minutesLeft(t.etaAt!!, now)), business)
            }
            cleanup(now)
            alerts
        }
        for (a in due) {
            push(a.orgId, PushMessage(a.title, listOf(a.business, "Můžete připravit další pizzy.").filter { it.isNotBlank() }.joinToString(" · "), "driver-${a.driverId}"))
        }
    }

    /** Positions and the customers' details on deliveries are kept only 24 h after the trip. */
    private fun Connection.cleanup(now: Long) {
        val before = now - Drivers.KEEP_MS
        update("DELETE FROM driver_positions WHERE trip_id IN (SELECT id FROM driver_trips WHERE (back_at IS NOT NULL AND back_at < ?) OR left_at < ?)", before, before - TRIP_MAX_MS)
        update("UPDATE driver_trips SET last_lat = NULL, last_lon = NULL, routed_lat = NULL, routed_lon = NULL WHERE back_at IS NOT NULL AND back_at < ? AND last_lat IS NOT NULL", before)
        update("UPDATE driver_orders SET address = NULL, label = NULL, customer = NULL, phone = NULL, note = NULL WHERE done AND created_at < ? AND address IS NOT NULL", before)
        // Deliveries handed to a driver and never driven (the evening ended) are cleared after 24 h too.
        update("UPDATE driver_orders SET done = TRUE, address = NULL, label = NULL, customer = NULL, phone = NULL, note = NULL WHERE NOT done AND trip_id IS NULL AND created_at < ?", before)
        update("UPDATE drivers SET status = 'FREE' WHERE status = 'READY' AND trip_id IS NULL AND id NOT IN (SELECT driver_id FROM driver_orders WHERE NOT done)")
    }

    // ---------- the till ----------

    fun assign(orgId: Long, driverId: Long, order: DriverOrderIn): Boolean = db.txBlocking {
        val d = driver(driverId, orgId) ?: throw ApiError(HttpStatusCode.NotFound, "Řidič nenalezen")
        val o = Drivers.cleaned(order) ?: throw ApiError(HttpStatusCode.BadRequest, "Chybí adresa doručení")
        val open = queryOne("SELECT COUNT(*) FROM driver_orders WHERE driver_id = ? AND NOT done", d.id) { it.getLong(1) } ?: 0
        if (open >= 20) throw ApiError(HttpStatusCode.Conflict, "Řidič má už 20 objednávek")
        // The same order again (tapped twice, or to another driver): one order, with the driver chosen last.
        val existing = if (o.ref.isBlank()) null else
            queryOne("SELECT id, trip_id FROM driver_orders WHERE org_id = ? AND ref = ? AND NOT done", orgId, o.ref) { it.getLong(1) to it.longOrNull("trip_id") }
        if (existing != null) {
            if (existing.second != null) throw ApiError(HttpStatusCode.Conflict, "Objednávka už je na cestě")
            update("UPDATE driver_orders SET driver_id = ?, address = ?, label = ?, customer = ?, phone = ?, amount = ?, payment = ?, note = ? WHERE id = ?",
                d.id, o.address, o.label, o.customer, o.phone, o.amount, o.payment, o.note, existing.first)
        } else {
            insert("INSERT INTO driver_orders (org_id, driver_id, ref, address, label, customer, phone, amount, payment, note, created_at) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                orgId, d.id, o.ref, o.address, o.label, o.customer, o.phone, o.amount, o.payment, o.note, clock())
        }
        if (d.status == Drivers.FREE) update("UPDATE drivers SET status = ?, status_at = ? WHERE id = ?", Drivers.READY, clock(), d.id)
        // An order moved from another driver: that one may now have nothing left.
        update("UPDATE drivers SET status = 'FREE' WHERE org_id = ? AND status = 'READY' AND trip_id IS NULL AND id NOT IN (SELECT driver_id FROM driver_orders WHERE NOT done)", orgId)
        true
    }

    fun removeOrder(orgId: Long, id: Long): Boolean = db.txBlocking {
        val n = update("UPDATE driver_orders SET done = TRUE WHERE id = ? AND org_id = ? AND NOT done", id, orgId)
        update("UPDATE drivers SET status = 'FREE' WHERE org_id = ? AND status = 'READY' AND trip_id IS NULL AND id NOT IN (SELECT driver_id FROM driver_orders WHERE NOT done)", orgId)
        n > 0
    }
}

private fun ApplicationCall.idParam(name: String = "id"): Long =
    parameters[name]?.toLongOrNull() ?: throw ApiError(HttpStatusCode.BadRequest, "Chybný parametr $name")

/** The driver's phone page and its API (the secret link is the only key; no login). */
internal fun Route.driverPageRoutes(drivers: DriverService) {
    get("/rid/{token}") {
        call.response.headers.append("Cache-Control", "no-store")
        val html = DriverService::class.java.getResource("/static/driver.html")!!.readText()
        call.respondText(html, ContentType.Text.Html.withCharsetUtf8())
    }
    suspend fun ApplicationCall.tap(): DriverTap {
        val text = receiveText()
        return if (text.isBlank()) DriverTap() else FlosJson.decodeFromString(DriverTap.serializer(), text)
    }
    fun ApplicationCall.token(): String {
        response.headers.append("Cache-Control", "no-store")
        val t = parameters["token"].orEmpty()
        // Limits per address and per link, so links cannot be guessed by trying many (a phone sends about 50 in 10 minutes).
        if (!GuestThrottle.allow("rid-ip:" + clientIp(), 600) || !GuestThrottle.allow("rid:$t", 300)) throw ApiError(HttpStatusCode.TooManyRequests, "Příliš mnoho požadavků, chvíli počkejte.")
        return t
    }
    get("/rid-api/{token}") { call.respond(io { drivers.page(call.token()) }) }
    post("/rid-api/{token}/consent") { call.respond(io { drivers.consent(call.token()) }) }
    post("/rid-api/{token}/leave") { val t = call.token(); val tap = call.tap(); call.respond(io { drivers.leave(t, tap) }) }
    post("/rid-api/{token}/delivered/{id}") { val t = call.token(); val id = call.idParam(); val tap = call.tap(); call.respond(io { drivers.delivered(t, id, tap) }) }
    post("/rid-api/{token}/returning") { val t = call.token(); val tap = call.tap(); call.respond(io { drivers.returning(t, tap) }) }
    post("/rid-api/{token}/back") { call.respond(io { drivers.back(call.token()) }) }
    post("/rid-api/{token}/position") { val t = call.token(); val p = call.receive<DriverPosition>(); call.respond(io { drivers.position(t, p) }) }
}

private fun ContentType.withCharsetUtf8() = withParameter("charset", "utf-8")

private suspend fun <T> io(block: () -> T): T = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { block() }

/** For the till: the drivers board; hand a delivery to a driver; take it back; "Je zpět". */
internal fun Route.driverDeviceRoutes(db: Db, drivers: DriverService) {
    get("/device/drivers") {
        val d = call.device(db)
        call.respond(db.tx { with(drivers) { board(d.orgId) } })
    }
    post("/device/drivers/{id}/orders") {
        val d = call.device(db)
        val id = call.idParam()
        val order = call.receive<DriverOrderIn>()
        call.respond(Ok(io { drivers.assign(d.orgId, id, order) }))
    }
    delete("/device/driver-orders/{id}") {
        val d = call.device(db)
        call.respond(Ok(io { drivers.removeOrder(d.orgId, call.idParam()) }))
    }
    post("/device/drivers/{id}/back") {
        val d = call.device(db)
        call.respond(Ok(io { drivers.backFromTill(d.orgId, call.idParam()) }))
    }
}

/** For the web admin: the drivers, their links, the settings; notifications on the owner's phone. */
internal fun Route.driverAdminRoutes(db: Db, drivers: DriverService) {
    get("/drivers") {
        val c = call.reader(db)
        val res = db.tx {
            with(drivers) {
                DriverAdmin(settingsDto(c.orgId), adminDrivers(c.orgId), board(c.orgId), drivers.routing, vapid().publicB64,
                    queryOne("SELECT COUNT(*) FROM push_subscriptions WHERE org_id = ?", c.orgId) { it.getInt(1) } ?: 0)
            }
        }
        call.respond(res)
    }
    put("/driver-settings") {
        val c = call.writer(db)
        val s = call.receive<DriverSettingsDto>()
        call.respond(db.tx { with(drivers) { saveSettings(c.orgId, s); settingsDto(c.orgId) } })
    }
    post("/drivers") {
        val c = call.writer(db)
        val r = call.receive<DriverDto>()
        val name = r.name.trim().take(80)
        if (name.isEmpty()) throw ApiError(HttpStatusCode.BadRequest, "Vyplňte jméno řidiče")
        val token = Tokens.new("r_")
        db.tx {
            if ((queryOne("SELECT COUNT(*) FROM drivers WHERE org_id = ? AND active", c.orgId) { it.getLong(1) } ?: 0) >= 30) throw ApiError(HttpStatusCode.Conflict, "Nejvýše 30 řidičů")
            insert("INSERT INTO drivers (org_id, name, phone, token_hash, created_at) VALUES (?,?,?,?,?)", c.orgId, name, r.phone.trim().take(40), Tokens.hash(token), System.currentTimeMillis())
        }
        call.respond(HttpStatusCode.Created, DriverLink("/rid/$token"))
    }
    put("/drivers/{id}") {
        val c = call.writer(db)
        val id = call.idParam()
        val r = call.receive<DriverDto>()
        val name = r.name.trim().take(80)
        if (name.isEmpty()) throw ApiError(HttpStatusCode.BadRequest, "Vyplňte jméno řidiče")
        val n = db.tx { update("UPDATE drivers SET name = ?, phone = ?, active = ? WHERE id = ? AND org_id = ? AND token_hash IS NOT NULL", name, r.phone.trim().take(40), r.active, id, c.orgId) }
        if (n == 0) throw ApiError(HttpStatusCode.NotFound, "Řidič nenalezen")
        call.respond(Ok())
    }
    /** A new link (the old one stops working at once), e.g. when the phone was lost. The driver confirms the notice again. */
    post("/drivers/{id}/link") {
        val c = call.writer(db)
        val id = call.idParam()
        val token = Tokens.new("r_")
        val n = db.tx { update("UPDATE drivers SET token_hash = ?, consent_at = NULL WHERE id = ? AND org_id = ? AND token_hash IS NOT NULL", Tokens.hash(token), id, c.orgId) }
        if (n == 0) throw ApiError(HttpStatusCode.NotFound, "Řidič nenalezen")
        call.respond(DriverLink("/rid/$token"))
    }
    /** Removes a driver: the link stops working; past trips stay without positions. */
    delete("/drivers/{id}") {
        val c = call.writer(db)
        val id = call.idParam()
        db.tx {
            update("UPDATE drivers SET token_hash = NULL, active = FALSE, status = 'FREE', trip_id = NULL WHERE id = ? AND org_id = ?", id, c.orgId)
            update("UPDATE driver_trips SET back_at = ? WHERE driver_id = ? AND back_at IS NULL", System.currentTimeMillis(), id)
            update("UPDATE driver_orders SET done = TRUE WHERE driver_id = ? AND NOT done", id)
        }
        call.respond(Ok())
    }

    // ---- notifications on this phone ----
    post("/push/subscribe") {
        val c = call.caller(db) as? Caller.User ?: throw ApiError(HttpStatusCode.Forbidden, "Jen pro uživatele")
        val s = call.receive<PushSubscriptionIn>()
        if (!WebPush.allowedEndpoint(s.endpoint) || s.endpoint.length > 1000) throw ApiError(HttpStatusCode.BadRequest, "Neznámá služba oznámení")
        runCatching { WebPush.publicKey(WebPush.unb64(s.keys.p256dh)); require(WebPush.unb64(s.keys.auth).size == 16) }
            .onFailure { throw ApiError(HttpStatusCode.BadRequest, "Neplatné klíče oznámení") }
        val host = call.request.headers["Host"].orEmpty().substringBefore(':')
        db.tx {
            update("DELETE FROM push_subscriptions WHERE endpoint = ?", s.endpoint)
            insert("INSERT INTO push_subscriptions (org_id, user_id, endpoint, p256dh, auth, created_at) VALUES (?,?,?,?,?,?)",
                c.orgId, c.userId, s.endpoint, s.keys.p256dh, s.keys.auth, System.currentTimeMillis())
            if (host.matches(Regex("[A-Za-z0-9.-]{3,100}")) && host.contains('.')) {
                if (update("UPDATE server_keys SET key_value = ? WHERE key_name = 'push_subject'", "https://$host") == 0)
                    update("INSERT INTO server_keys (key_name, key_value) VALUES ('push_subject', ?)", "https://$host")
            }
        }
        call.respond(Ok())
    }
    post("/push/unsubscribe") {
        val c = call.caller(db) as? Caller.User ?: throw ApiError(HttpStatusCode.Forbidden, "Jen pro uživatele")
        val e = call.receive<PushEndpoint>()
        db.tx { update("DELETE FROM push_subscriptions WHERE endpoint = ? AND user_id = ?", e.endpoint, c.userId) }
        call.respond(Ok())
    }
    post("/push/test") {
        val c = call.caller(db) as? Caller.User ?: throw ApiError(HttpStatusCode.Forbidden, "Jen pro uživatele")
        io { WebPush.notifyOrg(db, c.orgId, PushMessage("Flos", "Oznámení fungují.", "test")) }
        call.respond(Ok())
    }
}
