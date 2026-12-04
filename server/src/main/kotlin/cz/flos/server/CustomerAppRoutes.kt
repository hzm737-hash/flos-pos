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

/** Changes with every server start, so an installed app picks up new app files after a deploy. */
private val SW_VERSION = System.currentTimeMillis().toString(36)

/**
 * The customers' app of a business: /app/<slug>/ is an installable web app (menu with photos and
 * "Vyprodáno", half & half pizza, delivery and pick-up orders with live status, table reservations).
 * It uses the same public order and reservation API as the website.
 */
internal fun Route.customerAppRoutes(db: Db) {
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
