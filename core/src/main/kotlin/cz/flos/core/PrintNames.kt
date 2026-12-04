package cz.flos.core

/**
 * How item names look on paper. The data keeps the menu numbers ("25. Tutta Fresca") and the
 * half & half line names from [WebOrders.lineName]; printing leaves the numbers out and turns a
 * half & half pizza into one clear block (see [ReceiptLayout]).
 */
object PrintNames {
    private val NUMBER = Regex("""(^|½ |\(½ )\s*\d{1,4}\s*[.)]\s+""")

    /** "25. Tutta Fresca" → "Tutta Fresca", also inside half & half names ("½ 3. Diavola"). */
    fun clean(name: String): String = name.replace(NUMBER) { it.groupValues[1] }.ifBlank { name }

    data class HalfHalf(
        val first: String,
        val second: String,
        val firstExtras: List<String> = emptyList(),
        val secondExtras: List<String> = emptyList(),
        val wholeExtras: List<String> = emptyList(),
        val note: String = "",
    )

    /**
     * Reads a half & half line name: "½ Diavola + ½ Margherita + Burrata, + Rukola (½ Margherita) · bez cibule".
     * Null for any other name.
     */
    fun halfHalf(name: String): HalfHalf? {
        val (body, note) = LineNote.split(name)
        if (!body.startsWith("½ ")) return null
        val mid = body.indexOf(" + ½ ")
        if (mid < 0) return null
        val first = body.substring(2, mid).trim()
        val rest = body.substring(mid + 5)
        val cut = rest.indexOf(" + ")
        val second = (if (cut < 0) rest else rest.substring(0, cut)).trim()
        if (first.isEmpty() || second.isEmpty()) return null
        val extras = if (cut < 0) emptyList() else rest.substring(cut + 1).split(", + ").map { it.trim().removePrefix("+").trim() }.filter { it.isNotEmpty() }
        val a = mutableListOf<String>(); val b = mutableListOf<String>(); val whole = mutableListOf<String>()
        for (e in extras) when {
            e.endsWith(" (½ $first)") -> a += e.removeSuffix(" (½ $first)")
            e.endsWith(" (½ $second)") -> b += e.removeSuffix(" (½ $second)")
            else -> whole += e
        }
        return HalfHalf(first, second, a, b, whole, note)
    }

    /** A line sold by weight: its name ends with the price per kilo ("Prosciutto (480,00 Kč/kg)"). */
    fun byWeight(name: String): Boolean = LineNote.split(name).first.trimEnd().endsWith("/kg)")

    /** The kitchen's version of a line name: no number, half & half as indented lines, no prices. */
    fun kitchenLines(name: String, width: Int): List<String> {
        val n = clean(name)
        val h = halfHalf(n) ?: return ReceiptLayout.wrap(n, width)
        return listOf("PŮL NA PŮL") + ReceiptLayout(width).halfLines(h)
    }
}
