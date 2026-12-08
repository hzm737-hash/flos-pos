package cz.flos.core

/** Table text for Excel: semicolons, Czech decimal comma, CRLF lines. */
internal class CsvTable {
    private val out = StringBuilder()

    fun line(vararg c: String) { out.append(c.joinToString(";") { cell(it) }).append("\r\n") }

    override fun toString(): String = out.toString()

    companion object {
        fun money(h: Long): String = Money.format(h, "").replace(" ", "").replace(" ", "")

        fun cell(raw: String): String {
            // A text starting like a formula (=, +, -, @) is kept as text, so Excel never runs it.
            val number = raw.replace(" ", "").replace(" ", "").matches(Regex("-?[0-9]+([,.][0-9]+)?"))
            val v = if (!number && raw.isNotEmpty() && raw[0] in "=+-@") "'$raw" else raw
            return if (v.any { it == ';' || it == '"' || it == '\n' }) "\"" + v.replace("\"", "\"\"") + "\"" else v
        }
    }
}
