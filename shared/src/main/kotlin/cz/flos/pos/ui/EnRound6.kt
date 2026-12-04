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
        "Rozvoz a objednávky – čeká na platbu" to "Delivery and orders – waiting for payment",
        "Bez účtenky a bez EET, dokud se nezaplatí. QR platba z lístku se zavře sama, jakmile ji potvrdí banka." to "No receipt and no EET until paid. A QR payment from the ticket closes by itself once the bank confirms it.",
        "Zaplaceno hotově" to "Paid in cash",
        "Zaplaceno QR" to "Paid by QR",
        "Jiná platba…" to "Other payment…",
        " Nezaplaceno – zrušit" to " Not paid – cancel",
        "Hotovo z kuchyně" to "Ready from the kitchen",
        "Připravuje se" to "Being prepared",
        "Obsluha: %s" to "Staff: %s",
        "QR na lístku – čeká na banku" to "QR on the ticket – waiting for the bank",
        "Čeká na platbu" to "Waiting for payment",
        "Objednávka č. %d zaplacena QR platbou, účtenka vystavena" to "Order no. %d paid by QR, receipt issued",
        "objednávka č. %d" to "order no. %d",
        "Ztlumit" to "Mute",
        "Bez tisku" to "Without printing",
        "%s a tisknout" to "%s and print",
        "Připomenout ztlumenou objednávku" to "Remind me of a muted order",
        "Nikdy" to "Never",
        "po 1 min" to "after 1 min",
        "po 2 min" to "after 2 min",
        "po 5 min" to "after 5 min",
        "Zvoní, dokud obsluha objednávku nepřijme nebo neodmítne, nebo nestiskne „Ztlumit“. Vypnuto: jedno krátké pípnutí." to "Rings until the staff accept or decline the order, or press “Mute”. Off: one short beep.",
    )
}
