package cz.flos.server

import cz.flos.core.AppData
import cz.flos.core.MenuCategory
import cz.flos.core.MenuData
import cz.flos.core.MenuItem
import cz.flos.core.WebCustomer
import cz.flos.core.WebOrder
import cz.flos.core.WebOrderAccepted
import cz.flos.core.WebOrderLine
import cz.flos.core.WebOrderStatus
import cz.flos.core.WebOrders
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomerAppTest {
    @Test fun appPageManifestWorkerAndMenu() = testApplication {
        GuestThrottle.clear()
        val db = Db.inMemory().also { it.migrate() }
        application { flosModule(db, openSignup = true, customerApp = true) }
        val client = createClient { install(ContentNegotiation) { json(FlosJson) }; followRedirects = false }
        suspend fun HttpClient.json(path: String, body: Any, token: String? = null) = post(path) {
            contentType(ContentType.Application.Json); token?.let { bearerAuth(it) }; setBody(body)
        }
        val token = client.json("/api/v1/auth/register", RegisterRequest("Pizza Fresca", "Hazem", "app@flos.cz", "tajneheslo1")).body<TokenResponse>().token
        val branch = client.get("/api/v1/branches") { bearerAuth(token) }.body<List<BranchDto>>().single()
        val device = client.json("/api/v1/devices", DeviceDto(branchId = branch.id, name = "P1"), token).body<DeviceDto>()
        val dt = client.json("/api/v1/device/pair", PairRequest(device.pairingCode!!)).body<PairResponse>().token
        val menu = MenuData("Pizza <Fresca>", categories = listOf(
            MenuCategory("Pizza", listOf(
                MenuItem("10. Diavola", 22000, id = 3, options = "Přísady*: Burrata +60, Šunka +30"),
                MenuItem("25. Tutta Fresca", 26000, id = 4, image = "javascript:alert(1)"),
            )),
            MenuCategory("Nápoje", listOf(MenuItem("Cola", 4500, id = 9))),
        ), webOrdering = true, deliveryFee = 50, minOrder = 300, deliveryArea = " Opava ")
        val slug = client.put("/api/v1/device/menu") { bearerAuth(dt); contentType(ContentType.Application.Json); setBody(menu) }
            .body<MenuPublished>().path.removePrefix("/menu/")

        assertEquals(HttpStatusCode.Found, client.get("/app/$slug").status)
        val page = client.get("/app/$slug/")
        assertEquals(HttpStatusCode.OK, page.status)
        val html = page.bodyAsText()
        assertTrue(html, html.contains("<title>Pizza &lt;Fresca&gt;</title>") && html.contains("/customer-app.js") && html.contains("manifest.webmanifest"))
        assertTrue(page.headers["Content-Security-Policy"].orEmpty().contains("script-src 'self'"))

        val manifest = client.get("/app/$slug/manifest.webmanifest").bodyAsText()
        assertTrue(manifest, manifest.contains("\"start_url\": \"/app/$slug/\"") && manifest.contains("\"name\": \"Pizza <Fresca>\""))
        kotlinx.serialization.json.Json.parseToJsonElement(manifest)
        assertTrue(client.get("/app/$slug/sw.js").bodyAsText().contains("flos-app-$slug-"))
        assertEquals(HttpStatusCode.OK, client.get("/customer-app.js").status)
        assertEquals(HttpStatusCode.OK, client.get("/app-icon-512.png").status)

        // Sold out on the till: the dish is marked and the extra is offered greyed out.
        client.put("/api/v1/device/availability") {
            bearerAuth(dt); contentType(ContentType.Application.Json)
            setBody(cz.flos.core.SoldOut(items = listOf(cz.flos.core.SoldOutItem(4, 25, "25. Tutta Fresca")), extras = listOf(cz.flos.core.SoldOutExtra("Burrata"))))
        }
        val data = client.get("/app/$slug/data").body<AppData>()
        assertTrue(data.ordering)
        assertEquals(50L, data.deliveryFee); assertEquals(300L, data.minOrder); assertEquals("Opava", data.deliveryArea)
        val pizzas = data.categories.first().items
        assertEquals(10, pizzas[0].number); assertEquals("Diavola", pizzas[0].name); assertEquals("10. Diavola", pizzas[0].menuName)
        assertTrue(pizzas[0].halfable)
        assertEquals(listOf(true, false), pizzas[0].groups.single().choices.map { it.soldOut })
        assertEquals(6000L, pizzas[0].groups.single().choices[0].price)
        assertTrue(pizzas[1].soldOut); assertEquals("", pizzas[1].image)
        assertTrue(!data.categories[1].items.single().halfable)

        assertEquals(HttpStatusCode.NotFound, client.get("/app/nothere/").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/app/BAD%20slug/data").status)
    }

    /** Off (the default): the app sends people to the website, phones get a clean-up worker, the website API stays. */
    @Test fun switchedOffSendsToWebsiteAndKeepsTheApi() = testApplication {
        GuestThrottle.clear()
        val site = "https://pizzafresca.cz"
        val db = Db.inMemory().also { it.migrate() }
        application { flosModule(db, openSignup = true, webOrigins = listOf(site)) }
        val client = createClient { install(ContentNegotiation) { json(FlosJson) }; followRedirects = false }
        suspend fun HttpClient.json(path: String, body: Any, token: String? = null) = post(path) {
            contentType(ContentType.Application.Json); token?.let { bearerAuth(it) }; setBody(body)
        }
        val token = client.json("/api/v1/auth/register", RegisterRequest("Pizza Fresca", "Hazem", "off@flos.cz", "tajneheslo1")).body<TokenResponse>().token
        val branch = client.get("/api/v1/branches") { bearerAuth(token) }.body<List<BranchDto>>().single()
        val device = client.json("/api/v1/devices", DeviceDto(branchId = branch.id, name = "P1"), token).body<DeviceDto>()
        val dt = client.json("/api/v1/device/pair", PairRequest(device.pairingCode!!)).body<PairResponse>().token
        val menu = MenuData("Pizza Fresca", categories = listOf(MenuCategory("Pizza", listOf(MenuItem("Diavola", 22000, id = 3)))), webOrdering = true)
        val slug = client.put("/api/v1/device/menu") { bearerAuth(dt); contentType(ContentType.Application.Json); setBody(menu) }
            .body<MenuPublished>().path.removePrefix("/menu/")

        for (path in listOf("/app/$slug", "/app/$slug/", "/app/nothere/")) {
            val r = client.get(path)
            assertEquals(path, HttpStatusCode.Found, r.status)
            assertEquals(path, site, r.headers["Location"])
        }
        for (path in listOf("/app/$slug/data", "/app/$slug/manifest.webmanifest", "/customer-app.js", "/customer-app.css")) {
            assertEquals(path, HttpStatusCode.NotFound, client.get(path).status)
        }
        val sw = client.get("/app/$slug/sw.js")
        assertEquals(HttpStatusCode.OK, sw.status)
        assertTrue(sw.bodyAsText().contains("registration.unregister()"))
        // The back office and the table QR menu are still served.
        assertEquals(HttpStatusCode.OK, client.get("/").status)
        assertEquals(HttpStatusCode.OK, client.get("/app.js").status)
        assertEquals(HttpStatusCode.OK, client.get("/menu/$slug").status)

        // What the website uses keeps working.
        assertEquals(HttpStatusCode.OK, client.get("/menu/$slug/availability").status)
        assertEquals(HttpStatusCode.OK, client.get("/menu/$slug/order-status").status)
        val order = WebOrder(WebOrders.PICKUP, listOf(WebOrderLine(3, "Diavola", qty = 1, unitPrice = 220)),
            WebCustomer("Jan Novák", "777 123 456"), time = "19:30", total = 220, agreedTerms = true)
        val sent = client.post("/menu/$slug/web-order") {
            contentType(ContentType.Application.Json); header("Origin", site); setBody(order)
        }
        assertEquals(sent.bodyAsText(), HttpStatusCode.OK, sent.status)
        assertEquals(site, sent.headers["Access-Control-Allow-Origin"])
        val acc = sent.body<WebOrderAccepted>()
        assertEquals("NEW", client.get("/menu/$slug/web-order/${acc.id}?k=${acc.token}").body<WebOrderStatus>().status)
    }

    /** No website configured: the switched-off app answers 404. */
    @Test fun switchedOffWithoutWebsiteIsNotFound() = testApplication {
        val db = Db.inMemory().also { it.migrate() }
        application { flosModule(db, openSignup = true, webOrigins = emptyList()) }
        val client = createClient { followRedirects = false }
        assertEquals(HttpStatusCode.NotFound, client.get("/app/abc/").status)
        assertEquals(HttpStatusCode.OK, client.get("/app/abc/sw.js").status)
    }
}
