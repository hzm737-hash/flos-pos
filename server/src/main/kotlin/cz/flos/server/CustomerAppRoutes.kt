package cz.flos.server

import cz.flos.core.Availability
import cz.flos.core.CustomerApp
import cz.flos.core.MenuData
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

/**
 * The customers' app is off unless FLOS_CUSTOMER_APP=on (Pizza Fresca's own website is its app since
 * 2026-12). The public order, availability, order-status and reservation API is not affected.
 */
fun customerAppFromEnv(): Boolean =
    System.getenv("FLOS_CUSTOMER_APP").orEmpty().trim().lowercase() in setOf("on", "true", "1", "yes")

/** Changes with every server start, so an installed app picks up new app files after a deploy. */
private val SW_VERSION = System.currentTimeMillis().toString(36)

/**
 * The customers' app of a business: /app/<slug>/ is an installable web app (menu with photos and
 * "Vyprodáno", half & half pizza, delivery and pick-up orders with live status, table reservations).
 * It uses the same public order and reservation API as the website.
 */
internal fun Route.customerAppRoutes(db: Db, enabled: Boolean = true, home: String? = null) {
    if (!enabled) return customerAppOffRoutes(home)
    suspend fun menuOf(slug: String): MenuData? {
        if (!CustomerApp.SLUG.matches(slug)) return null
        return db.tx {
            queryOne("SELECT org_id, data FROM menus WHERE slug = ?", slug) {
                it.getLong(1) to runCatching { FlosJson.decodeFromString(MenuData.serializer(), it.getString(2)) }.getOrNull()
            }?.let { (orgId, menu) -> menu?.let { Availability.applyTo(it, soldOut(orgId)) } }
        }
    }

    get("/app/{slug}") { call.respondRedirect("/app/${call.parameters["slug"].orEmpty().filter { it.isLetterOrDigit() || it == '-' }}/") }

    get("/app/{slug}/") {
        val slug = call.parameters["slug"].orEmpty()
        val menu = menuOf(slug) ?: return@get call.respondText("Aplikace nenalezena", status = HttpStatusCode.NotFound)
        call.response.headers.append("Cache-Control", "no-cache")
        call.respondText(CustomerApp.page(slug, menu.name), ContentType.Text.Html.withCharset(Charsets.UTF_8))
    }

    get("/app/{slug}/data") {
        val slug = call.parameters["slug"].orEmpty()
        val menu = menuOf(slug) ?: throw ApiError(HttpStatusCode.NotFound, "Menu nenalezeno")
        call.response.headers.append("Cache-Control", "no-cache")
        call.respond(CustomerApp.of(slug, menu))
    }

    get("/app/{slug}/manifest.webmanifest") {
        val slug = call.parameters["slug"].orEmpty()
        val menu = menuOf(slug) ?: return@get call.respondText("", status = HttpStatusCode.NotFound)
        call.response.headers.append("Cache-Control", "public, max-age=3600")
        call.respondText(CustomerApp.manifest(slug, menu.name), ContentType("application", "manifest+json").withCharset(Charsets.UTF_8))
    }

    get("/app/{slug}/sw.js") {
        val slug = call.parameters["slug"].orEmpty()
        if (!CustomerApp.SLUG.matches(slug)) return@get call.respondText("", status = HttpStatusCode.NotFound)
        call.response.headers.append("Cache-Control", "no-cache")
        call.respondText(CustomerApp.serviceWorker(slug, SW_VERSION), ContentType.Text.JavaScript.withCharset(Charsets.UTF_8))
    }
}

/**
 * The customers' app switched off: its page sends people to the restaurant's website ([home], the first
 * FLOS_WEB_ORIGINS entry; 404 without one), its data and files are gone, and sw.js is a clean-up worker
 * that removes the app's saved copy from phones that installed it and reopens the address (= the website).
 */
private fun Route.customerAppOffRoutes(home: String?) {
    suspend fun io.ktor.server.application.ApplicationCall.away() {
        response.headers.append("Cache-Control", "no-store")
        if (home != null) respondRedirect(home) else respondText("Aplikace nenalezena", status = HttpStatusCode.NotFound)
    }
    get("/app/{slug}") { call.away() }
    get("/app/{slug}/") { call.away() }
    get("/app/{slug}/sw.js") {
        call.response.headers.append("Cache-Control", "no-cache")
        call.respondText(CLEANUP_WORKER, ContentType.Text.JavaScript.withCharset(Charsets.UTF_8))
    }
    get("/app/{slug}/{rest...}") { call.respondText("", status = HttpStatusCode.NotFound) }
    get("/customer-app.js") { call.respondText("", status = HttpStatusCode.NotFound) }
    get("/customer-app.css") { call.respondText("", status = HttpStatusCode.NotFound) }
}

internal const val CLEANUP_WORKER = """// Flos customer app removed: delete its saved copy, remove this worker, reopen the page.
self.addEventListener("install", () => self.skipWaiting());
self.addEventListener("activate", e => e.waitUntil((async () => {
  const keys = await caches.keys();
  await Promise.all(keys.filter(k => k.startsWith("flos-app-")).map(k => caches.delete(k)));
  await self.registration.unregister();
  const wins = await self.clients.matchAll({ type: "window", includeUncontrolled: true });
  wins.forEach(w => w.navigate(w.url).catch(() => {}));
})()));
"""
