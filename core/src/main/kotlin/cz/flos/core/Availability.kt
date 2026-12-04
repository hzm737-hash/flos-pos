package cz.flos.core

import kotlinx.serialization.Serializable
import java.text.Normalizer
import java.time.ZoneId

/**
 * What is sold out right now ("Vyprodáno"): dishes and extras (e.g. burrata) switched off on a till with
 * one tap, for today or until switched back. The till keeps the list, sends it to the back office at
 * once, and the back office turns away web and table orders with something sold out; the website and the
 * QR menu show those items greyed out ("Vyprodáno").
 */
@Serializable data class SoldOutItem(
    /** Product id on the till (the id the QR menu orders by), 0 when unknown. */
    val id: Long = 0,
    /** The menu number ("25" of "25. Tutta Fresca"), which the website orders by; null = none. */
    val number: Int? = null,
    val name: String,
    /** Epoch ms when it is back on sale by itself (end of today); null = until switched back. */
    val until: Long? = null,
)

@Serializable data class SoldOutExtra(val name: String, val until: Long? = null)

@Serializable data class SoldOut(
    val items: List<SoldOutItem> = emptyList(),
    val extras: List<SoldOutExtra> = emptyList(),
    val updatedAt: Long = 0,
) {
    /** Only what is still sold out at [now]. */
    fun active(now: Long = System.currentTimeMillis()) = copy(
        items = items.filter { it.until == null || it.until > now },
        extras = extras.filter { it.until == null || it.until > now },
    )

    /**
     * By the till's product id, or by the name (without the menu number): each till has its own ids, and
     * the back office switches dishes off by name.
     */
    fun productOff(id: Long, now: Long = System.currentTimeMillis(), name: String? = null): Boolean {
        val k = name?.let { Availability.key(it) }.orEmpty()
        return items.any { (it.until == null || it.until > now) && ((id != 0L && it.id == id) || (k.isNotEmpty() && Availability.key(it.name) == k)) }
    }

    fun extraOff(name: String, now: Long = System.currentTimeMillis()): Boolean {
        val k = Availability.key(name)
        return k.isNotEmpty() && extras.any { Availability.key(it.name) == k && (it.until == null || it.until > now) }
    }

    /** A dish of the website (by its menu number, or its name when it has no number). */
    fun webDishOff(number: Int, name: String, now: Long = System.currentTimeMillis()): Boolean {
        val k = Availability.key(name)
        return items.any { (it.until == null || it.until > now) &&
            ((number > 0 && it.number == number) || (k.isNotEmpty() && Availability.key(it.name) == k)) }
    }
}

object Availability {
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** The till keeps the list in its settings as JSON. */
    fun parse(text: String?): SoldOut =
        text?.takeIf { it.isNotBlank() }?.let { runCatching { json.decodeFromString(SoldOut.serializer(), it) }.getOrNull() } ?: SoldOut()

    fun encode(s: SoldOut): String = json.encodeToString(SoldOut.serializer(), s)

    private val NUMBER = Regex("""^\s*(\d{1,4})\s*[.)]\s*""")

    /** The menu number at the start of a product name: "25. Tutta Fresca" → 25. */
    fun number(name: String): Int? = NUMBER.find(name)?.groupValues?.get(1)?.toIntOrNull()

    /** A name without the menu number: "25. Tutta Fresca" → "Tutta Fresca" (for printing and matching). */
    fun withoutNumber(name: String): String = name.replaceFirst(NUMBER, "").ifBlank { name }

    /** For comparing names: no number, no accents, lower case, single spaces ("Burráta " = "burrata"). */
    fun key(name: String): String = Normalizer.normalize(withoutNumber(name), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

    /** End of today in Prague: "sold out today" comes back on sale by itself at midnight. */
    fun endOfToday(now: Long = System.currentTimeMillis(), zone: ZoneId = OrderHours.ZONE): Long =
        java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    /** [s] with the product switched off (for today when [today], otherwise until switched back) or on again. */
    fun setProduct(s: SoldOut, id: Long, name: String, off: Boolean, today: Boolean, now: Long = System.currentTimeMillis()): SoldOut {
        val k = key(name)
        val rest = s.items.filterNot { (id != 0L && it.id == id) || (k.isNotEmpty() && key(it.name) == k) }
        val items = if (off) rest + SoldOutItem(id, number(name), name.trim(), if (today) endOfToday(now) else null) else rest
        return s.copy(items = items, updatedAt = now).active(now)
    }

    fun setExtra(s: SoldOut, name: String, off: Boolean, today: Boolean, now: Long = System.currentTimeMillis()): SoldOut {
        val k = key(name)
        val rest = s.extras.filterNot { key(it.name) == k }
        val extras = if (off) rest + SoldOutExtra(name.trim(), if (today) endOfToday(now) else null) else rest
        return s.copy(extras = extras, updatedAt = now).active(now)
    }

    /** The names of what is sold out in a web order, or empty when everything can be made. */
    fun soldOutIn(order: WebOrder, s: SoldOut, now: Long = System.currentTimeMillis()): List<String> {
        val a = s.active(now)
        val out = mutableListOf<String>()
        for (l in order.lines) {
            if (a.webDishOff(l.number, l.name, now)) out += withoutNumber(l.name)
            if (l.half != null && a.webDishOff(l.half, l.halfName, now)) out += withoutNumber(l.halfName)
            l.extras.filter { a.extraOff(it.name, now) }.forEach { out += it.name }
        }
        return out.distinct()
    }

    /** The names of what is sold out in an order from a table (QR menu): products by id, extras by name. */
    fun soldOutIn(order: GuestOrder, menu: MenuData, s: SoldOut, now: Long = System.currentTimeMillis()): List<String> {
        val a = s.active(now)
        val items = menu.categories.flatMap { it.items }.associateBy { it.id }
        val out = mutableListOf<String>()
        for (l in order.lines) {
            val item = items[l.id]
            if (a.productOff(l.id, now, item?.name)) out += withoutNumber(item?.name ?: "#${l.id}")
            // The chosen extras, by the indexes into the product's option groups.
            val groups = ProductOptions.parse(item?.options)
            l.choices.forEachIndexed { gi, picks ->
                picks.mapNotNull { groups.getOrNull(gi)?.choices?.getOrNull(it)?.name }.filter { a.extraOff(it, now) }.forEach { out += it }
            }
        }
        return out.distinct()
    }

    /** The message a customer sees when something in the order ran out. */
    fun message(names: List<String>, en: Boolean): String =
        if (en) "Sorry, sold out now: ${names.joinToString(", ")}. Please remove it from the order."
        else "Omlouváme se, právě je vyprodáno: ${names.joinToString(", ")}. Odeberte to prosím z objednávky."

    /** The menu with each sold-out dish marked, for the QR menu page and the website. */
    fun applyTo(menu: MenuData, s: SoldOut, now: Long = System.currentTimeMillis()): MenuData {
        val a = s.active(now)
        return menu.copy(
            categories = menu.categories.map { c -> c.copy(items = c.items.map { i ->
                i.copy(soldOut = a.productOff(i.id, now, i.name) || a.webDishOff(number(i.name) ?: 0, i.name, now))
            }) },
            soldOutExtras = a.extras.map { it.name },
        )
    }

}
