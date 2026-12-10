package cz.flos.pos.ui

import java.util.Locale

/** App languages. Czech is the default; receipts and EET data stay in Czech. */
enum class Language(val code: String, val label: String) {
    CS("cs", "Čeština"),
    EN("en", "English"),
}

/**
 * Tiny translation layer: the Czech text is the key, English comes from [En.strings].
 * Placeholders use String.format syntax (%s, %d).
 */
object I18n {
    @Volatile var language: Language = Language.CS

    private fun en(cs: String): String? = En.strings[cs] ?: EnRound6.strings[cs] ?: EnFixes.strings[cs] ?: EnDrivers.strings[cs]

    fun tr(cs: String, vararg args: Any?): String {
        if (language != Language.EN) return if (args.isEmpty()) cs else String.format(Locale.ROOT, cs, *args)
        val text = en(cs) ?: cs
        // A Czech message passed in (e.g. an error from the bank: "Kontrola selhala: %s") is translated too.
        val shown = args.map { a -> if (a is String) en(a) ?: a else a }.toTypedArray()
        return if (args.isEmpty()) text else String.format(Locale.ROOT, text, *shown)
    }
}

fun tr(cs: String, vararg args: Any?): String = I18n.tr(cs, *args)
