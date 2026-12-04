package cz.flos.server

import cz.flos.core.Availability
import cz.flos.core.SoldOut
import cz.flos.core.SoldOutExtra
import cz.flos.core.SoldOutItem
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.options
import io.ktor.server.routing.put
import kotlinx.serialization.Serializable
import java.sql.Connection

/** What is sold out for the company now (expired entries left out); empty until a till sends it. */
internal fun Connection.soldOut(orgId: Long, now: Long = System.currentTimeMillis()): SoldOut =
    (queryOne("SELECT data FROM availability WHERE org_id = ?", orgId) {
        runCatching { FlosJson.decodeFromString(SoldOut.serializer(), it.getString(1)) }.getOrNull()
    } ?: SoldOut()).active(now)

/** The answer for the website: sold-out dishes by menu number and name, and sold-out extras. */
@Serializable data class AvailabilityView(
    val items: List<SoldOutItem>,
    val extras: List<SoldOutExtra>,
    val updatedAt: Long,
)

/** Thrown for an order with something sold out; answered with 409 and the names. */
@Serializable data class SoldOutBody(val error: String, val soldOut: List<String>)

private fun cleaned(s: SoldOut): SoldOut = SoldOut(
    items = s.items.take(500).map { it.copy(name = it.name.take(120)) },
    extras = s.extras.take(300).map { it.copy(name = it.name.take(80)) },
    updatedAt = s.updatedAt,
)

/** Public: what is sold out now, for the restaurant's website (greys out the dishes and extras). */
internal fun Route.availabilityRoutes(db: Db, origins: List<String>) {
    options("/menu/{slug}/availability") { call.allowOrigin(origins); call.respond(HttpStatusCode.NoContent) }
    get("/menu/{slug}/availability") {
        call.allowOrigin(origins)
        // Short-lived: a dish switched off on the till disappears from the website within seconds.
        call.response.headers.append("Cache-Control", "public, max-age=10")
        val slug = call.parameters["slug"].orEmpty()
        val s = db.tx {
            val orgId = queryOne("SELECT org_id FROM menus WHERE slug = ?", slug) { it.getLong(1) } ?: throw ApiError(HttpStatusCode.NotFound, "Menu nenalezeno")
            soldOut(orgId)
        }
        call.respond(AvailabilityView(s.items.map { it.copy(id = it.id) }, s.extras, s.updatedAt))
    }
}

/** For the till: send the sold-out list (replaces the old one); and read it (another till may have changed it). */
internal fun Route.availabilityDeviceRoutes(db: Db) {
    put("/device/availability") {
        val d = call.device(db)
        val s = cleaned(call.receive<SoldOut>())
        val now = System.currentTimeMillis()
        val data = FlosJson.encodeToString(SoldOut.serializer(), s.copy(updatedAt = s.updatedAt.takeIf { it > 0 } ?: now))
        db.tx {
            val n = update("UPDATE availability SET data = ?, updated_at = ? WHERE org_id = ?", data, now, d.orgId)
            if (n == 0) update("INSERT INTO availability (org_id, data, updated_at) VALUES (?,?,?)", d.orgId, data, now)
        }
        call.respond(Ok(true))
    }
    get("/device/availability") {
        val d = call.device(db)
        call.respond(db.tx { soldOut(d.orgId) })
    }
}

/** For the back office pages: what is sold out now. */
internal fun Route.availabilityAdminRoutes(db: Db) {
    get("/availability") {
        val c = call.reader(db)
        call.respond(db.tx { soldOut(c.orgId) })
    }
    /** Changed in the back office: the tills take it within a minute (it is newer than theirs). */
    put("/availability") {
        val c = call.writer(db)
        val now = System.currentTimeMillis()
        val data = FlosJson.encodeToString(SoldOut.serializer(), cleaned(call.receive<SoldOut>()).copy(updatedAt = now))
        db.tx {
            val n = update("UPDATE availability SET data = ?, updated_at = ? WHERE org_id = ?", data, now, c.orgId)
            if (n == 0) update("INSERT INTO availability (org_id, data, updated_at) VALUES (?,?,?)", c.orgId, data, now)
        }
        call.respond(Ok(true))
    }
}

/** Turns away an order with sold-out dishes or extras (409 with their names, in the customer's language). */
internal fun requireAvailable(names: List<String>, en: Boolean) {
    if (names.isNotEmpty()) throw SoldOutError(names, en)
}

class SoldOutError(val names: List<String>, val en: Boolean) : RuntimeException(Availability.message(names, en))
