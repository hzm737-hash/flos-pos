package cz.flos.server

import cz.flos.core.backoffice.BackOfficeClient
import cz.flos.core.backoffice.BoSale
import cz.flos.core.backoffice.BoSaleItem
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** A till clears its test receipts: only its own go, the other till's receipts and the products stay. */
class TestDataResetTest {
    @Test fun sameNumbersAsTheTill() {
        val db = Db.inMemory().also { it.migrate() }
        val port = ServerSocket(0).use { it.localPort }
        val server = embeddedServer(Netty, port = port, host = "127.0.0.1") { flosModule(db, openSignup = true) }.start(wait = false)
        try {
            val base = "http://127.0.0.1:$port"
            val http = HttpClient.newHttpClient()
            fun send(method: String, path: String, body: String?, token: String? = null): HttpResponse<String> {
                val b = HttpRequest.newBuilder(URI("$base/api/v1$path")).header("Content-Type", "application/json")
                token?.let { b.header("Authorization", "Bearer $it") }
                b.method(method, if (body == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofString(body))
                return http.send(b.build(), HttpResponse.BodyHandlers.ofString())
            }
            val owner = FlosJson.decodeFromString<TokenResponse>(
                send("POST", "/auth/register", FlosJson.encodeToString(RegisterRequest("Pizza Fresca", "Majitel", "majitel@flos.cz", "tajneheslo1"))).body(),
            ).token
            val branch = FlosJson.decodeFromString<List<BranchDto>>(send("GET", "/branches", null, owner).body()).single()
            fun newTill(name: String): BackOfficeClient {
                val d = FlosJson.decodeFromString<DeviceDto>(send("POST", "/devices", FlosJson.encodeToString(DeviceDto(branchId = branch.id, name = name)), owner).body())
                return BackOfficeClient(base, BackOfficeClient(base).pair(d.pairingCode!!, "test").first)
            }
            val a = newTill("Pokladna A")
            val b = newTill("Pokladna B")
            val day = java.time.LocalDate.of(2026, 12, 19)
            val noon = day.atTime(12, 0).atZone(Reports.ZONE).toInstant().toEpochMilli()
            fun sale(n: String, amount: Long, at: Long, opened: Long? = null, parts: String? = null) = BoSale(n, at, amount, amount, "CASH",
                items = listOf(BoSaleItem(null, "Pizza", if (amount < 0) -amount else amount, 12, if (amount < 0) -1.0 else 1.0)), paymentParts = parts, openedAt = opened)
            fun sum(d: java.time.LocalDate) = FlosJson.decodeFromString<SummaryReport>(send("GET", "/reports/summary?from=$d&to=$d", null, owner).body())
            // Parked on the 19th, paid on the 20th; an older till did not say when it was opened.
            val late = sale("2026-000001", 20000, noon + 86_400_000L)
            val r = a.uploadSales(listOf(late, sale("2026-000002", 10000, noon, parts = "CASH:4000,QR_TRANSFER:6000"), sale("2026-000003", -5000, noon)))
            assertEquals(true, r.openedAt)
            assertEquals(5000L, sum(day).revenue)
            a.uploadSales(listOf(late.copy(openedAt = noon), sale("2026-000099", 7700, noon)), refresh = true) // corrects, adds nothing
            val s = sum(day)
            assertEquals(25000L, s.revenue)
            assertEquals(2, s.receipts) // money returned is not a receipt
            assertEquals(5000L, s.refunds)
            assertEquals(mapOf("CASH" to 19000L, "QR_TRANSFER" to 6000L), s.byPayment.associate { it.key to it.amount })
            assertEquals(s.revenue, s.byVat.sumOf { it.base + it.vat } + s.rounding)
            assertEquals(0L, sum(day.plusDays(1)).revenue)
            // The same till paired again under a new name sends its receipts once more: still counted once.
            b.uploadSales(listOf(late.copy(openedAt = noon, cancelled = true)))
            assertEquals(5000L, sum(day).revenue)
            assertEquals(1, sum(day).byDevice.size)
        } finally { server.stop(0, 0) }
    }

    @Test fun clearsOnlyThisTillsReceipts() {
        val db = Db.inMemory().also { it.migrate() }
        val port = ServerSocket(0).use { it.localPort }
        val server = embeddedServer(Netty, port = port, host = "127.0.0.1") { flosModule(db, openSignup = true) }.start(wait = false)
        try {
            val base = "http://127.0.0.1:$port"
            val http = HttpClient.newHttpClient()
            fun send(method: String, path: String, body: String?, token: String? = null): HttpResponse<String> {
                val b = HttpRequest.newBuilder(URI("$base/api/v1$path")).header("Content-Type", "application/json")
                token?.let { b.header("Authorization", "Bearer $it") }
                b.method(method, if (body == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofString(body))
                return http.send(b.build(), HttpResponse.BodyHandlers.ofString())
            }
            val owner = FlosJson.decodeFromString<TokenResponse>(
                send("POST", "/auth/register", FlosJson.encodeToString(RegisterRequest("Pizza Fresca", "Majitel", "majitel@flos.cz", "tajneheslo1"))).body(),
            ).token
            val branch = FlosJson.decodeFromString<List<BranchDto>>(send("GET", "/branches", null, owner).body()).single()
            fun newTill(name: String): BackOfficeClient {
                val d = FlosJson.decodeFromString<DeviceDto>(send("POST", "/devices", FlosJson.encodeToString(DeviceDto(branchId = branch.id, name = name)), owner).body())
                return BackOfficeClient(base, BackOfficeClient(base).pair(d.pairingCode!!, "test").first)
            }
            val a = newTill("Pokladna A")
            val b = newTill("Pokladna B")
            val now = System.currentTimeMillis()
            fun sale(n: String, at: Long = now) = BoSale(n, at, 10000, 10000, "CASH", items = listOf(BoSaleItem(null, "Pizza", 10000, 12, 1.0)))
            a.uploadSales(listOf(sale("2026-000001"), sale("2026-000002")))
            // Another till: the same number, but not the same moment (that would be one till paired twice).
            b.uploadSales(listOf(sale("2026-000001", now + 1)))
            fun salesCount() = FlosJson.decodeFromString<List<SaleDto>>(send("GET", "/sales", null, owner).body()).size
            assertEquals(3, salesCount())

            val r = a.resetTestData()
            assertEquals(2, r.sales)
            assertEquals(1, salesCount())
            // The same numbers can be used again after the reset.
            assertEquals(1, a.uploadSales(listOf(sale("2026-000001"))).accepted)
            assertEquals(2, salesCount())
            // Only a paired till may ask.
            assertEquals(403, send("POST", "/device/test-data/reset", "{}", owner).statusCode())

            // The back office clears everything of the company and tells the tills (config) to clear theirs.
            assertEquals(400, send("POST", "/test-data/reset", "{\"confirm\":\"ano\"}", owner).statusCode())
            assertEquals(null, a.config().testResetAt)
            val all = send("POST", "/test-data/reset", "{\"confirm\":\"smazat\"}", owner)
            assertEquals(200, all.statusCode())
            assertEquals(0, salesCount())
            val stamp = a.config().testResetAt
            assertEquals(true, stamp != null && stamp > 0)
            assertEquals(stamp, b.config().testResetAt)
            // A real EET receipt (from 2027) is never wiped.
            a.uploadSales(listOf(BoSale("2027-000001", EET_LIVE_FROM + 1000, 10000, 10000, "CASH", eetStatus = "CONFIRMED", eetPok = "abc",
                items = listOf(BoSaleItem(null, "Pizza", 10000, 12, 1.0)))))
            assertEquals(409, send("POST", "/test-data/reset", "{\"confirm\":\"SMAZAT\"}", owner).statusCode())
            // Before a time: only older data goes.
            assertEquals(200, send("POST", "/test-data/reset", "{\"confirm\":\"SMAZAT\",\"before\":${EET_LIVE_FROM}}", owner).statusCode())
            assertEquals(1, FlosJson.decodeFromString<List<SaleDto>>(send("GET", "/sales?from=2027-01-01", null, owner).body()).size)
            // Customers from the website: empty list, CSV with the header.
            assertEquals("[]", send("GET", "/web-customers", null, owner).body())
            assertEquals(true, send("GET", "/web-customers.csv", null, owner).body().contains("Objednávek"))
            // Sold out set in the back office reaches the tills.
            assertEquals(200, send("PUT", "/availability", "{\"extras\":[{\"name\":\"Burrata\"}]}", owner).statusCode())
            assertEquals("Burrata", a.availability().extras.single().name)
        } finally {
            server.stop(100, 1000)
        }
    }
}
