package cz.flos.server

import cz.flos.core.Notify
import cz.flos.core.WebCustomer
import cz.flos.core.WebOrder
import cz.flos.core.WebOrders
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.sql.Connection

/** A customer from the website who agreed to be remembered (amounts in Kč, as the website shows them). */
@Serializable data class WebCustomerDto(
    val id: Long, val name: String, val phone: String, val address: String, val orders: Int, val total: Long,
    val firstAt: Long, val lastAt: Long, val favourites: List<String>, val consentAt: Long,
)

private val counts = MapSerializer(String.serializer(), Int.serializer())

/**
 * Called when a till accepts a web order. Only a customer who ticked the marketing box is kept, by phone
 * number: name and address of the last order, how many orders, how much, and the dishes they order most.
 */
internal fun Connection.rememberWebCustomer(orgId: Long, orderId: Long, now: Long) {
    val (data, customer) = queryOne("SELECT data, customer FROM web_orders WHERE id = ? AND org_id = ?", orderId, orgId) {
        it.getString(1) to it.getString(2)
    } ?: return
    val order = runCatching { FlosJson.decodeFromString(WebOrder.serializer(), data) }.getOrNull() ?: return
    if (!order.marketing || customer == null || order.type == WebOrders.TABLE) return
    val c = runCatching { FlosJson.decodeFromString(WebCustomer.serializer(), customer) }.getOrNull() ?: return
    val phone = Notify.phoneDigits(c.phone) ?: return
    val address = listOf(c.street, c.bell).filter { it.isNotBlank() }.joinToString(", ")
    val existing = queryOne("SELECT id, items FROM web_customers WHERE org_id = ? AND phone = ?", orgId, phone) { it.getLong(1) to it.getString(2) }
    val items = existing?.second?.let { runCatching { FlosJson.decodeFromString(counts, it) }.getOrNull() }.orEmpty().toMutableMap()
    order.lines.forEach { l ->
        val name = if (l.half != null) "½ ${l.name} + ½ ${l.halfName}" else l.name
        items[name] = (items[name] ?: 0) + l.qty
    }
    val json = FlosJson.encodeToString(counts, items)
    if (existing == null) insert(
        "INSERT INTO web_customers (org_id, phone, name, address, orders, total, items, first_at, last_at, consent_at) VALUES (?,?,?,?,?,?,?,?,?,?)",
        orgId, phone, c.name.take(200), address.take(400), 1, order.total, json, now, now, now,
    ) else update(
        "UPDATE web_customers SET name = ?, address = ?, orders = orders + 1, total = total + ?, items = ?, last_at = ?, consent_at = ? WHERE id = ?",
        c.name.take(200), address.take(400), order.total, json, now, now, existing.first,
    )
}

internal fun Connection.webCustomers(orgId: Long, sort: String?): List<WebCustomerDto> {
    val order = when (sort) { "total" -> "total DESC"; "last" -> "last_at DESC"; "name" -> "name"; else -> "orders DESC, total DESC" }
    return query("SELECT * FROM web_customers WHERE org_id = ? ORDER BY $order", orgId) { r ->
        val items = runCatching { FlosJson.decodeFromString(counts, r.getString("items")) }.getOrNull().orEmpty()
        WebCustomerDto(r.getLong("id"), r.getString("name"), r.getString("phone"), r.getString("address"), r.getInt("orders"), r.getLong("total"),
            r.getLong("first_at"), r.getLong("last_at"), items.entries.sortedByDescending { it.value }.take(3).map { it.key }, r.getLong("consent_at"))
    }
}

/** A quoted CSV cell; text typed by customers never starts like a spreadsheet formula. */
private fun csvCell(s: String): String {
    val safe = if (s.isNotEmpty() && s[0] in "=+-@\t\r") "'" + s else s
    return "\"" + safe.replace("\"", "\"\"") + "\""
}

/** Back office: the list, a CSV export, and deleting a customer (right to erasure, or consent withdrawn). */
internal fun Route.webCustomerAdminRoutes(db: Db) {
    get("/web-customers") {
        val c = call.reader(db)
        call.respond(db.tx { webCustomers(c.orgId, call.request.queryParameters["sort"]) })
    }
    get("/web-customers.csv") {
        val c = call.reader(db)
        val list = db.tx { webCustomers(c.orgId, call.request.queryParameters["sort"]) }
        val fmt = java.time.format.DateTimeFormatter.ofPattern("d.M.yyyy")
        fun day(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(cz.flos.core.OrderHours.ZONE).format(fmt)
        val csv = buildString {
            append('﻿')
            appendLine("Jméno;Telefon;Adresa;Objednávek;Utraceno Kč;První objednávka;Poslední objednávka;Oblíbené;Souhlas od")
            list.forEach { w ->
                appendLine(listOf(csvCell(w.name), csvCell(w.phone), csvCell(w.address), w.orders.toString(), w.total.toString(),
                    day(w.firstAt), day(w.lastAt), csvCell(w.favourites.joinToString(", ")), day(w.consentAt)).joinToString(";"))
            }
        }
        call.response.headers.append("Content-Disposition", "attachment; filename=\"zakaznici-z-webu.csv\"")
        call.respondText(csv, ContentType.parse("text/csv; charset=utf-8"))
    }
    delete("/web-customers/{id}") {
        val c = call.writer(db)
        val id = call.parameters["id"]?.toLongOrNull() ?: throw ApiError(HttpStatusCode.BadRequest, "Chybný parametr id")
        call.respond(Ok(db.tx { update("DELETE FROM web_customers WHERE id = ? AND org_id = ?", id, c.orgId) } > 0))
    }
}

/** The till's "Zákazníci z webu" page reads the same list. */
internal fun Route.webCustomerDeviceRoutes(db: Db) {
    get("/device/web-customers") {
        val d = call.device(db)
        call.respond(db.tx { webCustomers(d.orgId, call.request.queryParameters["sort"]) })
    }
    delete("/device/web-customers/{id}") {
        val d = call.device(db)
        val id = call.parameters["id"]?.toLongOrNull() ?: throw ApiError(HttpStatusCode.BadRequest, "Chybný parametr id")
        call.respond(Ok(db.tx { update("DELETE FROM web_customers WHERE id = ? AND org_id = ?", id, d.orgId) } > 0))
    }
}
