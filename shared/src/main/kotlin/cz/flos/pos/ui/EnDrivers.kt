package cz.flos.pos.ui

/** English texts of Řidiči (drivers and when they are back), keyed by the Czech original. */
internal object EnDrivers {
    val strings: Map<String, String> = mapOf(
        "Řidiči" to "Drivers",
        "Volný" to "Free",
        "Čeká na odjezd" to "Ready to leave",
        "Rozváží" to "Delivering",
        "Vrací se" to "Returning",
        "zpět za %d min" to "back in %d min",
        "odhad" to "estimate",
        "Řidiči jsou vypnutí" to "Drivers are switched off",
        "Zapněte je v back office → Řidiči. Tam také přidáte řidiče a pošlete jim odkaz do telefonu." to
            "Switch them on in the back office → Drivers. There you also add drivers and send them their link.",
        "Kdy se řidiči vrátí. %d min před návratem pípne pokladna, aby kuchyně stihla další pizzy." to
            "When the drivers are back. %d min before, the till beeps so the kitchen can make the next pizzas in time.",
        "Zatím žádní řidiči. Přidejte je v back office → Řidiči." to "No drivers yet. Add them in the back office → Drivers.",
        "Vzít zpět" to "Take back",
        "Je zpět" to "Is back",
        "„odhad“ = bez polohy z telefonu, podle adresy doručení." to "“estimate” = without the phone's location, from the delivery address.",
        "%s je zpět?" to "Is %s back?",
        "Jízda skončí. Nedoručené objednávky zůstanou řidiči na další jízdu." to "The trip ends. Orders not delivered stay with the driver for the next trip.",
        "Zpět" to "Back",
        "%s bude každou chvíli zpět" to "%s is about to be back",
        "%s bude zpět za %d min" to "%s will be back in %d min",
        "Můžete připravit další pizzy." to "You can make the next pizzas.",
        "Předat řidiči" to "Hand to a driver",
        "Adresa doručení" to "Delivery address",
        "Zrušit" to "Cancel",
        "Předáno řidiči %s" to "Handed to driver %s",
        "Řidiči se nepodařilo předat: %s" to "Could not hand it to the driver: %s",
        "Nepodařilo se: %s" to "Failed: %s",
        " Řidič…" to " Driver…",
        "%d na cestě" to "%d on the road",
    )
}
