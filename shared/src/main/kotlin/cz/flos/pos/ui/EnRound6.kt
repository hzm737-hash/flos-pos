package cz.flos.pos.ui

/** English texts of the round-6 changes (Flos change backlog), keyed by the Czech original. */
internal object EnRound6 {
    val strings: Map<String, String> = mapOf(
        "Zaplaceno + tisk" to "Paid + print",
        "Tisk s QR (počkat na banku)" to "Print with QR (wait for the bank)",
        "Zrušit" to "Cancel",
        "Platba přijata" to "Payment received",
        "Platba přijata %s" to "Payment received %s",
        "Účtenka %s" to "Receipt %s",
        "Zvuk při přijetí platby" to "Sound when a payment arrives",
        "Hlasitost zvuku platby: %d %%" to "Payment sound volume: %d %%",
        "Vyzkoušet zvuk" to "Try the sound",
        "Banka se ptá jen tehdy, když se čeká na platbu (QR na obrazovce, nezaplacená účtenka nebo objednávka): nejdřív každých 30 s, pak řidčeji; jinak jednou za hodinu." to
            "The bank is asked only while a payment is expected (QR on screen, an unpaid receipt or order): every 30 s at first, then less often; otherwise once an hour.",
    )
}
