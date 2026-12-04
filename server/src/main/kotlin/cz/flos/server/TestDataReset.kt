package cz.flos.server

import cz.flos.core.backoffice.BoTestDataReset
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import java.sql.Connection

/**
 * Clearing test data before a till goes live. Only the till itself can ask (with its own token), and only for
 * itself: its receipts (with their items), clock-ins, live picture and open tables. Orders from the website
 * and from the tables belong to the company, not to one till, so the company's are cleared too.
 * Products, categories, menu, settings, users, branches and the pairing stay as they are.
 */
internal fun Route.testDataResetRoutes(db: Db) {
    post("/device/test-data/reset") {
        val d = call.device(db)
        call.respond(db.tx { resetTestData(d) })
    }
}

internal fun Connection.resetTestData(d: Caller.Device): BoTestDataReset {
    // Stock taken by receipts that were not cancelled goes back, as a cancelled receipt would give it back.
    val sales = query("SELECT id, number, cancelled FROM sales WHERE device_id = ?", d.deviceId) {
        Triple(it.getLong(1), it.getString(2), it.getBoolean(3))
    }
    for ((id, number, cancelled) in sales) {
        if (!cancelled) Stock.applySale(this, d.orgId, d.branchId, number, Sales.items(this, id), +1)
    }
    update("DELETE FROM sale_items WHERE sale_id IN (SELECT id FROM sales WHERE device_id = ?)", d.deviceId)
    val salesDeleted = update("DELETE FROM sales WHERE device_id = ?", d.deviceId)
    val attendance = update("DELETE FROM attendance WHERE device_id = ?", d.deviceId)
    update("DELETE FROM till_snapshots WHERE device_id = ?", d.deviceId)
    update("DELETE FROM open_tables WHERE device_id = ?", d.deviceId)
    val web = update("DELETE FROM web_orders WHERE org_id = ?", d.orgId) + update("DELETE FROM web_reservations WHERE org_id = ?", d.orgId)
    val table = update("DELETE FROM table_orders WHERE org_id = ?", d.orgId)
    return BoTestDataReset(salesDeleted, web, table, attendance)
}

/** "Smazat testovací data" in the back office: the owner types the word to confirm; optional "before" time. */
@kotlinx.serialization.Serializable data class AdminTestReset(val confirm: String, val before: Long? = null)

/** EET 2.0 starts on 1 January 2027: receipts sent to EET from then on are real and never wiped. */
internal val EET_LIVE_FROM: Long = java.time.LocalDate.of(2027, 1, 1).atStartOfDay(cz.flos.core.OrderHours.ZONE).toInstant().toEpochMilli()

/**
 * Clears the company's test data on the server and asks every paired till to clear its own at its next
 * sync (the till's own reset, as in Pokročilé nastavení). Keeps companies, branches, tills, users,
 * products, menu, settings, bank and EET settings, printers. Refuses when real EET receipts exist.
 */
internal fun Route.testDataAdminRoutes(db: Db) {
    post("/test-data/reset") {
        val c = call.owner(db)
        val r = call.receive<AdminTestReset>()
        if (r.confirm.trim().uppercase() != "SMAZAT") throw ApiError(io.ktor.http.HttpStatusCode.BadRequest, "Pro potvrzení napište SMAZAT")
        val before = r.before?.coerceAtMost(System.currentTimeMillis()) ?: Long.MAX_VALUE
        call.respond(db.tx { resetOrgTestData(c.orgId, before) })
    }
}

internal fun Connection.resetOrgTestData(orgId: Long, before: Long): BoTestDataReset {
    val real = queryOne("SELECT COUNT(*) FROM sales WHERE org_id = ? AND eet_pok IS NOT NULL AND created_at >= ? AND created_at < ?",
        orgId, EET_LIVE_FROM, before) { it.getLong(1) } ?: 0
    if (real > 0) throw ApiError(io.ktor.http.HttpStatusCode.Conflict, "Nelze smazat: $real účtenek už bylo skutečně odesláno do EET.")
    val sales = query("SELECT id, number, cancelled, branch_id FROM sales WHERE org_id = ? AND created_at < ?", orgId, before) {
        listOf(it.getLong(1), it.getString(2), it.getBoolean(3), it.getLong(4))
    }
    for (s in sales) if (!(s[2] as Boolean)) Stock.applySale(this, orgId, s[3] as Long, s[1] as String, Sales.items(this, s[0] as Long), +1)
    update("DELETE FROM sale_items WHERE sale_id IN (SELECT id FROM sales WHERE org_id = ? AND created_at < ?)", orgId, before)
    val salesDeleted = update("DELETE FROM sales WHERE org_id = ? AND created_at < ?", orgId, before)
    val attendance = update("DELETE FROM attendance WHERE org_id = ? AND clock_in < ?", orgId, before)
    update("DELETE FROM till_snapshots WHERE device_id IN (SELECT id FROM devices WHERE org_id = ?)", orgId)
    update("DELETE FROM open_tables WHERE device_id IN (SELECT id FROM devices WHERE org_id = ?)", orgId)
    val web = update("DELETE FROM web_orders WHERE org_id = ? AND created_at < ?", orgId, before) +
        update("DELETE FROM web_reservations WHERE org_id = ? AND created_at < ?", orgId, before)
    val table = update("DELETE FROM table_orders WHERE org_id = ? AND created_at < ?", orgId, before)
    update("DELETE FROM web_customers WHERE org_id = ? AND first_at < ?", orgId, before)
    update("DELETE FROM availability WHERE org_id = ?", orgId)
    update("UPDATE orgs SET test_reset_at = ?, test_reset_before = ? WHERE id = ?", System.currentTimeMillis(),
        before.takeIf { it != Long.MAX_VALUE }, orgId)
    return BoTestDataReset(salesDeleted, web, table, attendance)
}
