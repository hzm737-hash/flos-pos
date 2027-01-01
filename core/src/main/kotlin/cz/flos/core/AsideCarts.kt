package cz.flos.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * An order somebody started and left without finishing ("Rozpracované"). It is not a sale: it is in no report and
 * the kitchen knows nothing about it. It waits here until someone continues or deletes it.
 */
@Serializable
data class AsideCart(
    val id: Long,
    /** When it was set aside (epoch ms). */
    val at: Long,
    /** The items, see [CartText]. */
    val items: String,
    val table: String? = null,
    val customerId: Long? = null,
    val service: String? = null,
    val priceList: String? = null,
    val cashier: String = "",
    /** The saved bill (open order, table, parked bill) whose unsaved changes these are; null = a new sale. */
    val orderId: Long? = null,
    /** What that bill held when it was opened in the cart, see [CartText]. */
    val base: String? = null,
    val label: String = "",
) {
    fun cart(): Cart = CartText.decode(items)

    /**
     * The cart to go on with when the bill itself now holds [stored] (null = it is paid, cancelled or deleted meanwhile).
     * Unchanged bill: exactly what was left. Changed or gone: what was added here, on top of what the bill holds now,
     * so nothing is lost and nothing already paid is charged again.
     */
    fun resume(stored: Cart?): Cart {
        val mine = cart()
        val before = base?.let(CartText::decode) ?: return mine
        if (stored != null && CartText.encode(stored) == CartText.encode(before)) return mine
        val added = mine.without(before)
        return if (stored == null) added else stored.copy(items = stored.items + added.items)
    }
}

object AsideCarts {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun parse(text: String?): List<AsideCart> =
        if (text.isNullOrBlank()) emptyList() else runCatching { json.decodeFromString<List<AsideCart>>(text) }.getOrDefault(emptyList())

    fun encode(list: List<AsideCart>): String = json.encodeToString(list)
}
