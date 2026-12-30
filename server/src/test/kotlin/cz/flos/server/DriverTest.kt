package cz.flos.server

import cz.flos.core.DriverBoard
import cz.flos.core.DriverOrderIn
import cz.flos.core.DriverPosition
import cz.flos.core.Drivers
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPair
import java.security.Signature
import java.security.interfaces.ECPublicKey
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class DriverTest {
    private lateinit var db: Db
    private var now = 1_765_000_000_000L
    private val routes = mutableListOf<Triple<RoutePoint, List<String>, String>>()
    private val pushes = mutableListOf<Pair<Long, PushMessage>>()
    /** Seconds the fake Google answers; null = no answer. */
    private var routeSeconds: Long? = 600
    private val homeLat = 49.9381
    private val homeLon = 17.9026

    private val router = Router { from, stops, to ->
        routes += Triple(from, stops, to)
        routeSeconds?.let { RouteResult(it, 3000, homeLat, homeLon) }
    }

    private fun run(withRouter: Boolean = true, block: suspend ApplicationTestBuilder.(HttpClient) -> Unit) = testApplication {
        GuestThrottle.clear()
        db = Db.inMemory().also { it.migrate() }
        application {
            flosModule(db, openSignup = true, webOrigins = emptyList(), router = if (withRouter) router else null,
                push = { org, m -> pushes += org to m }, driverTicker = false, clock = { now })
        }
        block(createClient { install(ContentNegotiation) { json(FlosJson) } })
    }

    private suspend fun HttpClient.postJson(path: String, body: Any? = null, token: String? = null): HttpResponse = post(path) {
        contentType(ContentType.Application.Json)
        token?.let { bearerAuth(it) }
        setBody(body ?: emptyMap<String, String>())
    }

    private suspend fun HttpClient.putJson(path: String, body: Any, token: String): HttpResponse = put(path) {
        contentType(ContentType.Application.Json); bearerAuth(token); setBody(body)
    }

    private class Setup(val owner: String, val till: String, val link: String, val driverId: Long)

    private suspend fun HttpClient.setUp(): Setup {
        val owner = postJson("/api/v1/auth/register", RegisterRequest("Pizza Fresca", "Hazem", "majitel@flos.cz", "tajneheslo1")).body<TokenResponse>().token
        val branch = get("/api/v1/branches") { bearerAuth(owner) }.body<List<BranchDto>>().single()
        val device = postJson("/api/v1/devices", DeviceDto(branchId = branch.id, name = "P1"), owner).body<DeviceDto>()
        val till = postJson("/api/v1/device/pair", PairRequest(device.pairingCode!!)).body<PairResponse>().token
        assertEquals(HttpStatusCode.OK, putJson("/api/v1/driver-settings", DriverSettingsDto(true, "Haní Kvapilova 19, Opava", "Opava"), owner).status)
        val created = postJson("/api/v1/drivers", DriverDto(name = "Marek", phone = "777 000 111"), owner)
        assertEquals(HttpStatusCode.Created, created.status)
        val link = created.body<DriverLink>().path
        assertTrue(link.startsWith("/rid/r_"))
        val id = get("/api/v1/drivers") { bearerAuth(owner) }.body<DriverAdmin>().drivers.single().id
        return Setup(owner, till, link.removePrefix("/rid/"), id)
    }

    private suspend fun HttpClient.board(till: String): DriverBoard = get("/api/v1/device/drivers") { bearerAuth(till) }.body()
    private suspend fun HttpClient.page(link: String): DriverPage = get("/rid-api/$link").body()

    @Test fun wholeTrip() = run { client ->
        val s = client.setUp()
        // The driver's page is served with the position allowed (only there).
        val html = client.get("/rid/${s.link}")
        assertTrue(html.bodyAsText().contains("driver.js"))
        assertTrue(html.headers["Permissions-Policy"]!!.contains("geolocation=(self)"))
        assertTrue(client.get("/").headers["Permissions-Policy"]!!.contains("geolocation=()"))
        assertEquals(HttpStatusCode.NotFound, client.get("/rid-api/r_nonsense").status)

        var b = client.board(s.till)
        assertTrue(b.enabled)
        assertEquals(Drivers.FREE, b.drivers.single().status)

        // The till hands two deliveries to Marek.
        assertEquals(HttpStatusCode.OK, client.postJson("/api/v1/device/drivers/${s.driverId}/orders",
            DriverOrderIn("Obj. 12", "Ostrožná 12", customer = "Jan Novák", phone = "777 123 456", amount = 64000, payment = "Hotově"), s.till).status)
        client.postJson("/api/v1/device/drivers/${s.driverId}/orders", DriverOrderIn("WEB 15", "Masarykova 5, Opava"), s.till)
        assertEquals(HttpStatusCode.BadRequest, client.postJson("/api/v1/device/drivers/${s.driverId}/orders", DriverOrderIn("X", " "), s.till).status)
        b = client.board(s.till)
        assertEquals(Drivers.READY, b.drivers.single().status)
        assertEquals(2, b.drivers.single().orders.size)

        // No leaving and no position before the driver agreed to the notice.
        var p = client.page(s.link)
        assertFalse(p.consent)
        assertEquals(HttpStatusCode.Conflict, client.postJson("/rid-api/${s.link}/leave", DriverTap(homeLat, homeLon)).status)
        p = client.postJson("/rid-api/${s.link}/consent").body()
        assertTrue(p.consent)
        assertFalse(p.tracking)
        client.postJson("/rid-api/${s.link}/position", DriverPosition(homeLat, homeLon))
        assertEquals(0L, db.txBlocking { queryOne("SELECT COUNT(*) FROM driver_positions") { it.getLong(1) } })

        // Leaving: a route through both addresses (the town added to the first) back to the restaurant.
        p = client.postJson("/rid-api/${s.link}/leave", DriverTap(homeLat, homeLon, 10.0)).body()
        assertEquals(Drivers.OUT, p.status)
        assertTrue(p.tracking)
        assertEquals(listOf("Ostrožná 12, Opava", "Masarykova 5, Opava"), routes.last().second)
        assertEquals("Haní Kvapilova 19, Opava", routes.last().third)
        assertEquals(homeLat, routes.last().first.lat)
        assertEquals(now + 600_000 + 2 * Drivers.HANDOVER_MS, p.etaAt)
        assertFalse(p.estimate)
        // The leave notification is off by default.
        assertTrue(pushes.isEmpty())

        // A position a minute later, a few metres on: no new route (Google is asked sparingly).
        now += 60_000
        client.postJson("/rid-api/${s.link}/position", DriverPosition(homeLat + 0.001, homeLon))
        assertEquals(1, routes.size)
        // Six minutes and a kilometre later: a new route from there.
        now += 6 * 60_000
        client.postJson("/rid-api/${s.link}/position", DriverPosition(homeLat + 0.01, homeLon))
        assertEquals(2, routes.size)

        // Both delivered: on the way back, the route has no stops.
        val ids = p.orders.map { it.id }
        p = client.postJson("/rid-api/${s.link}/delivered/${ids[0]}", DriverTap(homeLat + 0.02, homeLon)).body()
        assertEquals(Drivers.OUT, p.status)
        routeSeconds = 420
        p = client.postJson("/rid-api/${s.link}/delivered/${ids[1]}", DriverTap(homeLat + 0.02, homeLon)).body()
        assertEquals(Drivers.RETURNING, p.status)
        assertTrue(routes.last().second.isEmpty())
        assertEquals(now + 420_000, p.etaAt)

        // Seven minutes away: no alert yet. Two minutes later (five left): the till and the owner's phone are told, once.
        val drivers = DriverService(db, router, { org, m -> pushes += org to m }, { now })
        drivers.tick()
        assertTrue(pushes.isEmpty())
        assertFalse(client.board(s.till).drivers.single().alert)
        now += 2 * 60_000
        drivers.tick()
        assertEquals(1, pushes.size)
        assertEquals("Marek bude zpět za 5 min", pushes.single().second.title)
        drivers.tick()
        assertEquals(1, pushes.size)
        b = client.board(s.till)
        assertTrue(b.drivers.single().alert)
        assertEquals(Drivers.RETURNING, b.drivers.single().status)

        // Forgotten after the alert (never "Jsem zpět"): such a trip must end by itself too, checked on a copy of the times.
        db.txBlocking { update("UPDATE driver_trips SET left_at = left_at - ?", 7 * 60 * 60_000L) }
        val tripId = b.drivers.single().tripId
        drivers.tick()
        assertEquals(1, pushes.size)
        assertEquals(Drivers.FREE, client.board(s.till).drivers.single().status)
        db.txBlocking {
            update("UPDATE driver_trips SET left_at = left_at + ?, back_at = NULL WHERE id = ?", 7 * 60 * 60_000L, tripId)
            update("UPDATE drivers SET status = ?, trip_id = ?", Drivers.RETURNING, tripId)
            update("UPDATE driver_orders SET done = FALSE, trip_id = ?", tripId)
        }

        // At the restaurant (where Google put it): the trip ends by itself, the deliveries are done.
        now += 30_000
        p = client.postJson("/rid-api/${s.link}/position", DriverPosition(homeLat + 0.0003, homeLon)).body()
        assertEquals(Drivers.FREE, p.status)
        assertFalse(p.tracking)
        assertTrue(p.orders.isEmpty())
        b = client.board(s.till)
        assertEquals(Drivers.FREE, b.drivers.single().status)
        assertNull(b.drivers.single().tripId)

        // A position now (outside a trip) is not kept.
        val count = db.txBlocking { queryOne("SELECT COUNT(*) FROM driver_positions") { it.getLong(1) }!! }
        client.postJson("/rid-api/${s.link}/position", DriverPosition(homeLat, homeLon))
        assertEquals(count, db.txBlocking { queryOne("SELECT COUNT(*) FROM driver_positions") { it.getLong(1) }!! })

        // 24 hours after the trip: positions and the customers' details are gone.
        now += Drivers.KEEP_MS + 60_000
        drivers.tick()
        assertEquals(0L, db.txBlocking { queryOne("SELECT COUNT(*) FROM driver_positions") { it.getLong(1) } })
        assertEquals(0L, db.txBlocking { queryOne("SELECT COUNT(*) FROM driver_orders WHERE address IS NOT NULL OR customer IS NOT NULL") { it.getLong(1) } })
        assertEquals(0L, db.txBlocking { queryOne("SELECT COUNT(*) FROM driver_trips WHERE last_lat IS NOT NULL") { it.getLong(1) } })
    }

    @Test fun withoutGpsOrGoogle() = run(withRouter = false) { client ->
        val s = client.setUp()
        assertFalse(client.get("/api/v1/drivers") { bearerAuth(s.owner) }.body<DriverAdmin>().routing)
        client.postJson("/api/v1/device/drivers/${s.driverId}/orders", DriverOrderIn("Obj. 1", "Ostrožná 12"), s.till)
        // Tapped twice: still one order.
        client.postJson("/api/v1/device/drivers/${s.driverId}/orders", DriverOrderIn("Obj. 1", "Ostrožná 12"), s.till)
        assertEquals(1, client.board(s.till).drivers.single().orders.size)
        client.postJson("/rid-api/${s.link}/consent")
        // No position, no route: a rough estimate that counts down.
        var p = client.postJson("/rid-api/${s.link}/leave").body<DriverPage>()
        assertEquals(Drivers.fallbackEtaAt(now, 1), p.etaAt)
        assertTrue(p.estimate)
        // On the road it cannot be handed to anyone else.
        assertEquals(HttpStatusCode.Conflict, client.postJson("/api/v1/device/drivers/${s.driverId}/orders", DriverOrderIn("Obj. 1", "Jinde 1"), s.till).status)
        now += 10 * 60_000
        p = client.postJson("/rid-api/${s.link}/returning").body()
        assertEquals(Drivers.RETURNING, p.status)
        assertEquals(now + Drivers.FALLBACK_LEG_MS, p.etaAt)
        // The undelivered order stays with the driver after "Jsem zpět" on the till.
        assertEquals(true, client.postJson("/api/v1/device/drivers/${s.driverId}/back", token = s.till).body<Ok>().ok)
        val b = client.board(s.till)
        assertEquals(Drivers.READY, b.drivers.single().status)
        assertEquals(1, b.drivers.single().orders.size)
        // Taken back on the till: the driver is free.
        assertTrue(client.request("/api/v1/device/driver-orders/${b.drivers.single().orders.single().id}", s.till))
        assertEquals(Drivers.FREE, client.board(s.till).drivers.single().status)
    }

    private suspend fun HttpClient.request(path: String, token: String): Boolean =
        this.delete(path) { bearerAuth(token) }.body<Ok>().ok

    @Test fun linksAndAccess() = run { client ->
        val s = client.setUp()
        // A new link: the old one stops working and the notice must be confirmed again.
        client.postJson("/rid-api/${s.link}/consent")
        val fresh = client.postJson("/api/v1/drivers/${s.driverId}/link", token = s.owner).body<DriverLink>().path.removePrefix("/rid/")
        assertEquals(HttpStatusCode.NotFound, client.get("/rid-api/${s.link}").status)
        assertFalse(client.page(fresh).consent)
        // Another company's till cannot hand orders to this driver; nobody without a login sees the drivers.
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/drivers").status)
        assertEquals(HttpStatusCode.Forbidden, client.get("/api/v1/drivers") { bearerAuth(s.till) }.status)
        val other = client.postJson("/api/v1/auth/register", RegisterRequest("Jiná", "Petr", "jiny@flos.cz", "tajneheslo2")).body<TokenResponse>().token
        val branch = client.get("/api/v1/branches") { bearerAuth(other) }.body<List<BranchDto>>().single()
        val device = client.postJson("/api/v1/devices", DeviceDto(branchId = branch.id, name = "X"), other).body<DeviceDto>()
        val otherTill = client.postJson("/api/v1/device/pair", PairRequest(device.pairingCode!!)).body<PairResponse>().token
        assertEquals(HttpStatusCode.NotFound, client.postJson("/api/v1/device/drivers/${s.driverId}/orders", DriverOrderIn("A", "B"), otherTill).status)
        assertFalse(client.board(otherTill).enabled)
        // Deleted: the link is dead.
        client.delete("/api/v1/drivers/${s.driverId}") { bearerAuth(s.owner) }
        assertEquals(HttpStatusCode.NotFound, client.get("/rid-api/$fresh").status)
        assertTrue(client.board(s.till).drivers.isEmpty())
    }

    @Test fun pushSubscription() = run { client ->
        val s = client.setUp()
        val ua = WebPush.newKeyPair()
        val sub = PushSubscriptionIn("https://fcm.googleapis.com/fcm/send/abc", PushKeys(WebPush.b64(WebPush.raw(ua.public as ECPublicKey)), WebPush.b64(ByteArray(16) { 7 })))
        assertEquals(HttpStatusCode.OK, client.postJson("/api/v1/push/subscribe", sub, s.owner).status)
        // Only real push services.
        assertEquals(HttpStatusCode.BadRequest, client.postJson("/api/v1/push/subscribe", sub.copy(endpoint = "https://evil.example/x"), s.owner).status)
        val admin = client.get("/api/v1/drivers") { bearerAuth(s.owner) }.body<DriverAdmin>()
        assertEquals(1, admin.pushPhones)
        assertEquals(65, WebPush.unb64(admin.pushKey).size)
        // A gone phone (410) is forgotten.
        WebPush.notifyOrg(db, 1, PushMessage("t", "b")) { _, _, _, _ -> 410 }
        assertEquals(0L, db.txBlocking { queryOne("SELECT COUNT(*) FROM push_subscriptions") { it.getLong(1) } })
    }

    /** The browser's side of RFC 8291: decrypts what [WebPush.encrypt] made. */
    private fun decrypt(body: ByteArray, ua: KeyPair, auth: ByteArray): ByteArray {
        fun hmac(k: ByteArray, d: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(k, "HmacSHA256")); doFinal(d) }
        val salt = body.copyOfRange(0, 16)
        val idLen = body[20].toInt()
        val asPublic = body.copyOfRange(21, 21 + idLen)
        val sealed = body.copyOfRange(21 + idLen, body.size)
        val uaPublic = WebPush.raw(ua.public as ECPublicKey)
        val ecdh = KeyAgreement.getInstance("ECDH").run { init(ua.private); doPhase(WebPush.publicKey(asPublic), true); generateSecret() }
        val ikm = hmac(hmac(auth, ecdh), "WebPush: info".toByteArray() + byteArrayOf(0) + uaPublic + asPublic + byteArrayOf(1))
        val prk = hmac(salt, ikm)
        val cek = hmac(prk, "Content-Encoding: aes128gcm".toByteArray() + byteArrayOf(0, 1)).copyOf(16)
        val nonce = hmac(prk, "Content-Encoding: nonce".toByteArray() + byteArrayOf(0, 1)).copyOf(12)
        val plain = Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(128, nonce)); doFinal(sealed) }
        assertEquals(2.toByte(), plain.last())
        return plain.copyOf(plain.size - 1)
    }

    @Test fun webPushCrypto() {
        val ua = WebPush.newKeyPair()
        val auth = ByteArray(16) { it.toByte() }
        val msg = """{"title":"Marek bude zpět za 5 min"}""".toByteArray()
        val body = WebPush.encrypt(msg, WebPush.raw(ua.public as ECPublicKey), auth)
        assertEquals(4096, java.nio.ByteBuffer.wrap(body, 16, 4).int)
        assertEquals(String(msg), String(decrypt(body, ua, auth)))

        // The VAPID token verifies with the server's public key.
        val kp = WebPush.newKeyPair()
        val vapid = WebPush.Vapid(kp.private, WebPush.raw(kp.public as ECPublicKey))
        val jwt = WebPush.jwt("https://fcm.googleapis.com/fcm/send/x", vapid, "https://flos.gnocco.cz", 1_000_000)
        val parts = jwt.split('.')
        assertTrue(String(WebPush.unb64(parts[1])).contains("\"aud\":\"https://fcm.googleapis.com\""))
        val ok = Signature.getInstance("SHA256withECDSAinP1363Format").run {
            initVerify(WebPush.publicKey(vapid.publicRaw)); update("${parts[0]}.${parts[1]}".toByteArray()); verify(WebPush.unb64(parts[2]))
        }
        assertTrue(ok)
        // The server's key is made once and kept.
        val db = Db.inMemory().also { it.migrate() }
        val first = db.txBlocking { with(WebPush) { vapid() } }.publicB64
        assertEquals(first, db.txBlocking { with(WebPush) { vapid() } }.publicB64)
    }

    @Test fun googleRequestAndAnswer() {
        val body = GoogleRouter.requestBody(RoutePoint(49.9, 17.9), listOf("Ostrožná 12, Opava"), "Haní Kvapilova 19, Opava")
        assertTrue(body.contains("\"latitude\":49.9"))
        assertTrue(body.contains("\"intermediates\":[{\"address\":\"Ostrožná 12, Opava\"}]"))
        assertTrue(body.contains("\"routingPreference\":\"TRAFFIC_UNAWARE\""))
        val r = GoogleRouter.parse("""{"routes":[{"distanceMeters":2130,"duration":"412s","legs":[{"endLocation":{"latLng":{"latitude":49.1,"longitude":17.2}}},{"endLocation":{"latLng":{"latitude":49.93,"longitude":17.9}}}]}]}""")
        assertNotNull(r)
        assertEquals(412L, r!!.seconds)
        assertEquals(2130L, r.meters)
        assertEquals(49.93, r.endLat!!, 0.0)
        assertNull(GoogleRouter.parse("{}"))
        // The daily limit: no more routes past it.
        val capped = GoogleRouter("key", dailyMax = 0, endpoint = "http://127.0.0.1:9/")
        assertNull(capped.route(RoutePoint(1.0, 1.0), emptyList(), "x"))
    }
}
