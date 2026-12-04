package cz.flos.server

import cz.flos.core.AppData
import cz.flos.core.MenuCategory
import cz.flos.core.MenuData
import cz.flos.core.MenuItem
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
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
        application { flosModule(db, openSignup = true) }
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
}
