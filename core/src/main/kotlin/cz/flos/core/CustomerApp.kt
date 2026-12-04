package cz.flos.core

import kotlinx.serialization.Serializable

/**
 * Data for the customers' app (an installable web app served by the back office at /app/<slug>/):
 * the published menu with sold-out dishes and extras marked, the extras already parsed, and what the
 * business takes online. Built from the menu the till publishes, so any Flos business gets an app.
 */
@Serializable data class AppChoice(val name: String, val price: Long, val soldOut: Boolean = false)
@Serializable data class AppGroup(val name: String, val multiple: Boolean, val choices: List<AppChoice>)
@Serializable data class AppItem(
    /** Menu number ("25. Tutta Fresca" → 25), or null. */
    val number: Int? = null,
    /** Name without the number. */
    val name: String,
    /** The name exactly as on the menu, sent with an order so the till finds the product. */
    val menuName: String,
    val price: Long,
    val note: String = "",
    /** "/img/<ref>" or "" (only references from the back office, never outside addresses). */
    val image: String = "",
    val soldOut: Boolean = false,
    val groups: List<AppGroup> = emptyList(),
    /** Can be one half of a half & half pizza (a numbered pizza). */
    val halfable: Boolean = false,
)
@Serializable data class AppCategory(val name: String, val items: List<AppItem>)
@Serializable data class AppData(
    val slug: String,
    val name: String,
    val address: String = "",
    val contacts: List<String> = emptyList(),
    val hours: String = "",
    val note: String = "",
    /** Delivery and pick-up orders are switched on (Objednávky z webu). */
    val ordering: Boolean = false,
    /** Table reservations are switched on (Rezervace z webu). */
    val reservations: Boolean = false,
    /** Delivery fee in Kč added to a delivery order. */
    val deliveryFee: Long = 0,
    /** Smallest delivery order in Kč (items only); 0 = none. */
    val minOrder: Long = 0,
    /** The town the restaurant delivers to; the address must mention it. */
    val deliveryArea: String = "",
    val categories: List<AppCategory> = emptyList(),
)

object CustomerApp {
    private val IMAGE_REF = Regex("""^\d{1,18}-[0-9a-f]{32}$""")
    /** Slugs of published menus: letters, digits and dashes (checked before a slug is put into a page). */
    val SLUG = Regex("""^[a-z0-9][a-z0-9-]{0,62}$""")

    /** Categories whose numbered dishes can be split half & half. */
    private fun pizzaCategory(name: String) = Availability.key(name).contains("pizz")

    /** [menu] should already have the sold-out marks applied ([Availability.applyTo]). */
    fun of(slug: String, menu: MenuData): AppData {
        val offExtras = menu.soldOutExtras.map(Availability::key).toSet()
        return AppData(
            slug = slug, name = menu.name, address = menu.address, contacts = menu.contacts, hours = menu.hours, note = menu.note,
            ordering = menu.webOrdering, reservations = menu.reservations != null,
            deliveryFee = menu.deliveryFee.coerceIn(0, 1000), minOrder = menu.minOrder.coerceIn(0, 100_000), deliveryArea = menu.deliveryArea.trim().take(60),
            categories = menu.categories.filter { it.items.isNotEmpty() }.map { c ->
                val pizza = pizzaCategory(c.name)
                AppCategory(c.name, c.items.map { i ->
                    val number = Availability.number(i.name)
                    AppItem(
                        number = number, name = Availability.withoutNumber(i.name), menuName = i.name, price = i.price, note = i.note,
                        image = if (IMAGE_REF.matches(i.image)) "/img/" + i.image else "",
                        soldOut = i.soldOut,
                        groups = ProductOptions.parse(i.options).map { g ->
                            AppGroup(g.name, g.multiple, g.choices.map { AppChoice(it.name, it.price, Availability.key(it.name) in offExtras) })
                        },
                        halfable = pizza && number != null && !i.soldOut,
                    )
                })
            },
        )
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")

    /** The app's page: a shell that loads /customer-app.js, which draws everything from /app/<slug>/data. */
    fun page(slug: String, name: String): String = """<!doctype html>
<html lang="cs"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<meta name="theme-color" content="#b8322a">
<meta name="apple-mobile-web-app-capable" content="yes">
<meta name="apple-mobile-web-app-status-bar-style" content="black-translucent">
<meta name="apple-mobile-web-app-title" content="${esc(name.take(30))}">
<title>${esc(name)}</title>
<link rel="manifest" href="/app/$slug/manifest.webmanifest">
<link rel="icon" href="/app-icon-192.png">
<link rel="apple-touch-icon" href="/app-icon-192.png">
<link rel="stylesheet" href="/customer-app.css">
</head><body data-slug="$slug">
<div id="app"><div class="splash"><div class="logo"></div><p>${esc(name)}</p></div></div>
<script src="/customer-app.js"></script>
</body></html>
"""

    /** The web app manifest: installs as its own app named after the business, opening at /app/<slug>/. */
    fun manifest(slug: String, name: String): String {
        fun j(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        return """{
  "name": ${j(name)},
  "short_name": ${j(name.take(12))},
  "description": ${j("Menu, objednávky a rezervace – $name")},
  "lang": "cs",
  "id": "/app/$slug/",
  "start_url": "/app/$slug/",
  "scope": "/app/$slug/",
  "display": "standalone",
  "background_color": "#fbf5ea",
  "theme_color": "#b8322a",
  "icons": [
    {"src": "/app-icon-192.png", "sizes": "192x192", "type": "image/png", "purpose": "any"},
    {"src": "/app-icon-512.png", "sizes": "512x512", "type": "image/png", "purpose": "any"},
    {"src": "/app-icon-maskable-512.png", "sizes": "512x512", "type": "image/png", "purpose": "maskable"}
  ]
}
"""
    }

    /**
     * The service worker: keeps the app's files and the last menu, so the app opens and shows the menu
     * without a connection. Orders, statuses and reservations always go to the network.
     */
    fun serviceWorker(slug: String, version: String): String = """
const CACHE = "flos-app-$slug-$version";
const SHELL = ["/app/$slug/", "/customer-app.js", "/customer-app.css", "/app-icon-192.png"];
self.addEventListener("install", e => { e.waitUntil(caches.open(CACHE).then(c => c.addAll(SHELL)).then(() => self.skipWaiting())); });
self.addEventListener("activate", e => {
  e.waitUntil(caches.keys().then(keys => Promise.all(keys.filter(k => k.startsWith("flos-app-$slug-") && k !== CACHE).map(k => caches.delete(k)))).then(() => self.clients.claim()));
});
self.addEventListener("fetch", e => {
  const r = e.request;
  if (r.method !== "GET") return;
  const u = new URL(r.url);
  if (u.origin !== location.origin) return;
  const menuData = u.pathname === "/app/$slug/data";
  const shell = SHELL.includes(u.pathname) || u.pathname.startsWith("/img/");
  if (!menuData && !shell) return;
  // Network first (fresh menu and sold-out marks), the saved copy when offline.
  e.respondWith(fetch(r).then(res => {
    if (res.ok) { const copy = res.clone(); caches.open(CACHE).then(c => c.put(r, copy)); }
    return res;
  }).catch(() => caches.match(r).then(m => m || caches.match("/app/$slug/"))));
});
"""
}
