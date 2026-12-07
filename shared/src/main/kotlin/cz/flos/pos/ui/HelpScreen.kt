package cz.flos.pos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.flos.core.Text as CoreText

/**
 * A help article in Czech and English: short steps for one task, and the screen it is done on
 * ("Otevřít tuto obrazovku"). Bundled in the app, so it works without internet.
 */
private class HelpArticle(
    val id: String,
    val groupCs: String, val groupEn: String,
    val titleCs: String, val titleEn: String,
    val stepsCs: List<String>, val stepsEn: List<String>,
    val screen: Screen? = null,
) {
    val en get() = I18n.language == Language.EN
    val group get() = if (en) groupEn else groupCs
    val title get() = if (en) titleEn else titleCs
    val steps get() = if (en) stepsEn else stepsCs
}

private const val G_DAY_CS = "Den v provozu"
private const val G_DAY_EN = "The working day"
private const val G_SELL_CS = "Prodej a platby"
private const val G_SELL_EN = "Selling and payments"
private const val G_ORDERS_CS = "Stoly, objednávky a rezervace"
private const val G_ORDERS_EN = "Tables, orders and reservations"
private const val G_RECEIPTS_CS = "Účtenky a přehledy"
private const val G_RECEIPTS_EN = "Receipts and reports"
private const val G_SETUP_CS = "Nastavení a problémy"
private const val G_SETUP_EN = "Settings and problems"

private val ARTICLES = listOf(
    HelpArticle("open", G_DAY_CS, G_DAY_EN, "Otevřít pokladnu na začátku směny", "Open the cash box at the start of a shift",
        listOf(
            "Na úvodní obrazovce klepněte na Pokladna.",
            "Klepněte na Otevřít pokladnu.",
            "Zadejte drobné, které jsou v zásuvce na začátku (např. 2 000 Kč), a klepněte na Otevřít.",
            "Stav nahoře se změní na „Pokladna je otevřená“. Teď můžete prodávat.",
        ),
        listOf(
            "On the home screen tap Cash box.",
            "Tap Open the cash box.",
            "Type the change money in the drawer at the start (e.g. 2 000 Kč) and tap Open.",
            "The status on top changes to “The cash box is open”. You can sell now.",
        ), Screen.CASHBOX),
    HelpArticle("close", G_DAY_CS, G_DAY_EN, "Uzavřít pokladnu na konci směny", "Close the cash box at the end of a shift",
        listOf(
            "Spočítejte hotovost v zásuvce.",
            "Úvodní obrazovka → Pokladna → Uzavřít pokladnu.",
            "Zadejte spočítanou hotovost. Flos ukáže rozdíl proti očekávané částce.",
            "Do druhého pole napište, kolik necháte v zásuvce na další směnu (nebo nechte prázdné).",
            "Klepněte na Uzavřít. Vytiskne se uzávěrka směny a uloží se do Přehledů.",
        ),
        listOf(
            "Count the cash in the drawer.",
            "Home → Cash box → Close the cash box.",
            "Type the cash you counted. Flos shows the difference against the expected amount.",
            "In the second field write how much stays in the drawer for the next shift (or leave it empty).",
            "Tap Close. The shift report prints and is saved in Reports.",
        ), Screen.CASHBOX),
    HelpArticle("cashmove", G_DAY_CS, G_DAY_EN, "Vklad a výběr hotovosti", "Cash in and cash out",
        listOf(
            "Úvodní obrazovka → Pokladna (pokladna musí být otevřená).",
            "Vklad = peníze, které do zásuvky dáváte (např. drobné). Výběr = peníze, které berete ven (např. nákup, odvod).",
            "Zadejte částku a poznámku, proč (např. „nákup mléka“), a uložte.",
            "Pohyb uvidíte v Přehledech v kartě Pokladní pohyby.",
        ),
        listOf(
            "Home → Cash box (the cash box must be open).",
            "Cash in = money you put into the drawer (e.g. change). Cash out = money you take out (e.g. shopping, handing over).",
            "Type the amount and a note why (e.g. “milk”) and save.",
            "You will see it in Reports, in the card Cash movements.",
        ), Screen.CASHBOX),
    HelpArticle("drawer", G_DAY_CS, G_DAY_EN, "Otevřít zásuvku bez prodeje", "Open the drawer without a sale",
        listOf(
            "Úvodní obrazovka → Pokladna → Otevřít pokladní zásuvku.",
            "Zásuvka je připojená k tiskárně účtenek; když se neotevře, zkontrolujte tiskárnu (článek Tiskárna netiskne).",
        ),
        listOf(
            "Home → Cash box → Open the cash drawer.",
            "The drawer is connected to the receipt printer; if it does not open, check the printer (article The printer does not print).",
        ), Screen.CASHBOX),
    HelpArticle("sell", G_SELL_CS, G_SELL_EN, "Prodat a zaplatit", "Sell and take payment",
        listOf(
            "Dole klepněte na Prodej.",
            "Nahoře vyberte kategorii, pak klepejte na produkty. Každé klepnutí přidá 1 kus.",
            "Hledání: lupa vlevo nahoře; napište část názvu nebo naskenujte čárový kód.",
            "V košíku klepnutím na položku změníte počet, přidáte poznámku nebo ji smažete.",
            "Klepněte na Zaplatit, vyberte hotově, kartou, QR platbou… Při hotovosti zadejte, kolik zákazník dal, Flos spočítá, kolik vrátit.",
            "Účtenka se vytiskne sama (když je to zapnuté v Nastavení → Tiskárny).",
        ),
        listOf(
            "Tap Sell at the bottom.",
            "Choose a category on top, then tap products. Each tap adds 1 piece.",
            "Search: the magnifier on the top left; type part of the name or scan a barcode.",
            "In the cart tap an item to change the quantity, add a note or remove it.",
            "Tap Pay and choose cash, card, QR payment… For cash type what the customer gave; Flos shows the change.",
            "The receipt prints by itself (when switched on in Settings → Printers).",
        ), Screen.SELL),
    HelpArticle("quick", G_SELL_CS, G_SELL_EN, "Rychlý prodej – jen částka", "Quick sale – an amount only",
        listOf(
            "Na úvodní obrazovce klepněte na Rychlý prodej.",
            "Zadejte cenu (název můžete vynechat) a sazbu DPH, klepněte na Přidat.",
            "Pak klasicky Zaplatit.",
        ),
        listOf(
            "On the home screen tap Quick sale.",
            "Type the price (the name can stay empty) and the VAT rate, tap Add.",
            "Then Pay as usual.",
        ), Screen.SELL),
    HelpArticle("mixed", G_SELL_CS, G_SELL_EN, "Platba více způsoby (část hotově, část kartou)", "Paying in several ways (part cash, part card)",
        listOf(
            "V košíku klepněte na Zaplatit.",
            "Vyberte rozdělenou platbu a zadejte částku pro každý způsob (např. stravenka + hotovost).",
            "Pro QR platbu Flos ukáže kód jen na její část.",
        ),
        listOf(
            "In the cart tap Pay.",
            "Choose the split payment and type the amount for each method (e.g. meal voucher + cash).",
            "For QR payment Flos shows a code for its part only.",
        ), Screen.SELL),
    HelpArticle("parked", G_SELL_CS, G_SELL_EN, "Zaparkovat účet (Parkoviště QR a Parkoviště Hotově)", "Park a bill (QR parking and cash parking)",
        listOf(
            "V košíku klepněte na Zaplatit a dole zvolte parkoviště: Parkoviště QR (host asi zaplatí QR kódem) nebo Parkoviště Hotově (asi zaplatí hotově).",
            "Vytiskne se předúčet s číslem (Q-0007 nebo C-0007, každé parkoviště má své) a vždy s QR platbou, host může zaplatit jakkoli.",
            "Účet zatím nemá účtenku a nic se neposílá do EET. Najdete ho na Domů → Parkoviště QR / Parkoviště Hotově, i podle čísla z předúčtu.",
            "Když host zaplatí, klepněte na Zaplaceno hotově, Zaplaceno QR nebo Jiná platba. Teprve teď vznikne účtenka s dalším číslem a odešle se do EET.",
            "Zaplatí-li host QR kódem z předúčtu, Flos účet uzavře sám, jakmile platbu potvrdí banka.",
            "Když host nezaplatí, zvolte Zrušit účet. Nevznikne účtenka ani záznam v EET, čísla účtenek zůstanou bez mezery.",
            "Ve statistikách účtenek a na uzávěrce je každé parkoviště zvlášť. Na uzávěrce je vidět, ale do tržby se nepočítá.",
        ),
        listOf(
            "In the cart tap Pay and choose a parking at the bottom: QR parking (the guest will likely pay by QR code) or Cash parking (likely in cash).",
            "A pre-bill with a number (Q-0007 or C-0007, each parking has its own) is printed, always with a QR payment, so the guest can pay either way.",
            "The bill has no receipt yet and nothing goes to EET. Find it on Home → QR parking / Cash parking, also by the number on the pre-bill.",
            "When the guest pays, tap Paid in cash, Paid by QR or Other payment. Only now the receipt with the next number is made and sent to EET.",
            "If the guest pays with the QR code on the pre-bill, Flos closes the bill by itself once the bank confirms the payment.",
            "If the guest does not pay, choose Cancel bill. No receipt and no EET record are made, and receipt numbers have no gap.",
            "Receipt statistics and the closing reports show each parking on its own. On the closing it is shown but not counted in the takings.",
        ), Screen.PARKED),
    HelpArticle("half", G_SELL_CS, G_SELL_EN, "Půl porce a pizza půl na půl", "Half portion and half & half pizza",
        listOf(
            "Půl porce: na prodeji zapněte tlačítko ½ porce a pak klepněte na produkt. Přidá se 0,5 kusu za poloviční cenu.",
            "Půl na půl: klepněte na Půl na půl, vyberte první a druhou polovinu a přídavky ke každé. Na účtence i v kuchyni bude jako jedna pizza.",
            "Tlačítko Půl na půl zapnete v Nastavení → Chování a vzhled pokladny.",
        ),
        listOf(
            "Half portion: on the sell screen switch on ½ portion, then tap the product. It is added as 0.5 piece at half price.",
            "Half & half: tap Half & half, choose the first and second half and the extras for each. The receipt and the kitchen show one pizza.",
            "The Half & half button is switched on in Settings → Till behaviour and look.",
        ), Screen.SELL),
    HelpArticle("soldout", G_SELL_CS, G_SELL_EN, "Vyprodáno – dočasně vypnout produkt", "Sold out – switch a product off for now",
        listOf(
            "Na prodeji podržte prst na produktu.",
            "Vyberte Vyprodáno dnes (zítra se samo zapne) nebo Vyprodáno do odvolání.",
            "Produkt zešedne a na webu ani v QR menu ho zákazník neobjedná.",
            "Seznam vyprodaného a zpětné zapnutí: tlačítko Vyprodáno u kategorií.",
        ),
        listOf(
            "On the sell screen hold your finger on the product.",
            "Choose Sold out today (it comes back tomorrow) or Sold out until switched back.",
            "The product turns grey and customers cannot order it on the website or from the QR menu.",
            "The list of sold-out items and switching back on: the Sold out button next to the categories.",
        ), Screen.SELL),
    HelpArticle("tables", G_ORDERS_CS, G_ORDERS_EN, "Účet u stolu a přesun na jiný stůl", "A bill at a table and moving it",
        listOf(
            "Dole klepněte na Stoly a vyberte stůl. Otevře se prodej pro tento stůl.",
            "Přidejte položky; účet zůstane otevřený, dokud ho nezaplatíte.",
            "Doobjednání: znovu klepněte na stůl a přidejte další položky.",
            "Přesun účtu: podržte obsazený stůl a vyberte nový stůl (funkce Plán stolů v Pokročilém nastavení).",
            "Rozdělení účtu: v košíku tlačítko Rozdělit, vyberte, co platí kdo.",
        ),
        listOf(
            "Tap Tables at the bottom and choose a table. Selling opens for that table.",
            "Add items; the bill stays open until it is paid.",
            "More orders: tap the table again and add items.",
            "Moving a bill: hold the busy table and choose the new table (Table plan in Advanced settings).",
            "Splitting a bill: the Split button in the cart, choose who pays what.",
        ), Screen.TABLES),
    HelpArticle("weborders", G_ORDERS_CS, G_ORDERS_EN, "Objednávky z webu a z QR kódu", "Orders from the website and the QR code",
        listOf(
            "Nová objednávka zazvoní a ukáže okno s položkami a údaji zákazníka.",
            "Web: vyberte čas, kdy bude hotovo (nebo napište vlastní), a klepněte na Přijmout. Zákazník čas hned vidí na webu.",
            "Odmítnutí: vyberte nebo napište důvod; zákazník ho uvidí.",
            "Přijaté objednávky najdete dole v Objednávkách; tam je i zaplatíte.",
            "Zastavit příjem objednávek na chvíli: lišta nahoře → Zastavit.",
        ),
        listOf(
            "A new order rings and shows a window with the items and the customer's details.",
            "Website: choose when it will be ready (or type your own time) and tap Accept. The customer sees the time on the website at once.",
            "Declining: choose or type a reason; the customer will see it.",
            "Accepted orders are in Orders at the bottom; you take the payment there too.",
            "To stop taking orders for a while: the bar on top → Stop.",
        ), Screen.ORDERS),
    HelpArticle("reservations", G_ORDERS_CS, G_ORDERS_EN, "Rezervace", "Reservations",
        listOf(
            "Úvodní obrazovka → Rezervace. Tlačítkem přidáte rezervaci (jméno, telefon, čas, počet osob, stůl).",
            "Rezervace z webu přijde jako okno: Potvrdit (můžete vybrat stůl) nebo Odmítnout s důvodem.",
            "Když host přijde, u rezervace klepněte na Usadit – otevře se účet stolu.",
        ),
        listOf(
            "Home → Reservations. Add one with the button (name, phone, time, guests, table).",
            "A website reservation arrives as a window: Confirm (you can choose a table) or Decline with a reason.",
            "When the guest arrives, tap Seat on the reservation – the table's bill opens.",
        ), Screen.RESERVATIONS),
    HelpArticle("storno", G_RECEIPTS_CS, G_RECEIPTS_EN, "Storno, vrácení a oprava účtenky", "Cancel, refund and correct a receipt",
        listOf(
            "Úvodní obrazovka → Historie účtenek, najděte účtenku (hledání podle čísla, částky nebo položky) a otevřete ji.",
            "Storno: zruší celou účtenku. Vrátit položky: vrátí jen některé kusy.",
            "Špatný způsob platby: tlačítko Upravit → vyberte správný způsob. U účtenky v EET Flos vystaví novou.",
            "Špatné položky: Upravit → Opravit položky. Účtenka se stornuje a položky se vrátí do košíku k opravě.",
            "Kopie účtenky: Tisknout kopii.",
        ),
        listOf(
            "Home → Receipt history, find the receipt (search by number, amount or item) and open it.",
            "Void: cancels the whole receipt. Return items: returns only some pieces.",
            "Wrong payment method: Edit → choose the right one. For a receipt in EET Flos issues a new one.",
            "Wrong items: Edit → Correct items (storno + new receipt). The receipt is cancelled and the items go back to the cart to fix.",
            "Receipt copy: Print copy.",
        ), Screen.HISTORY),
    HelpArticle("reports", G_RECEIPTS_CS, G_RECEIPTS_EN, "Přehledy a uzávěrky", "Reports and closings",
        listOf(
            "Úvodní obrazovka → Přehledy. Nahoře měsíce, pod nimi každá směna (otevření a uzavření).",
            "Klepněte na směnu: prodej podle hodin, stavy pokladny, DPH, storna, pohyby, platby, položky a kategorie.",
            "Jiné období: ikona kalendáře (od–do) nebo ikona filtru (dnes, tento týden, minulý měsíc…).",
            "Nahoře v přehledu je Tisk a Export do Excelu.",
            "Denní uzávěrka (tržby jednoho dne) je samostatná dlaždice na úvodní obrazovce.",
        ),
        listOf(
            "Home → Reports. On top the months, below each shift (opening and closing).",
            "Tap a shift: sales by hour, cash box states, VAT, cancellations, cash movements, payments, items and categories.",
            "Another period: the calendar icon (from–to) or the filter icon (today, this week, last month…).",
            "On top of the report are Print and Export to Excel.",
            "The daily close (sales of one day) is its own tile on the home screen.",
        ), Screen.SHIFTS),
    HelpArticle("bank", G_RECEIPTS_CS, G_RECEIPTS_EN, "Platba převodem – přišla?", "Bank transfer – has it arrived?",
        listOf(
            "Účtenka zaplacená QR platbou čeká na peníze z banky; v Historii má značku Čeká na banku.",
            "Flos se banky ptá sám. Když platba přijde, ukáže velký zelený pruh a účtenka dostane ✓ Banka.",
            "Když platba přišla jinak (zákazník poslal bez VS), otevřete účtenku a klepněte na Platba přišla.",
            "Nastavení banky: Nastavení → Platby a banka.",
        ),
        listOf(
            "A receipt paid by QR payment waits for the money from the bank; in the History it shows Waiting for the bank.",
            "Flos asks the bank by itself. When the payment arrives, a big green bar appears and the receipt gets ✓ Bank.",
            "When the payment came another way (sent without the variable symbol), open the receipt and tap Payment received.",
            "Bank settings: Settings → Payments and bank.",
        ), Screen.HISTORY),
    HelpArticle("products", G_SETUP_CS, G_SETUP_EN, "Produkty a ceny", "Products and prices",
        listOf(
            "Úvodní obrazovka → Ceník. Klepnutím na produkt změníte název, cenu, DPH, kategorii nebo ikonu.",
            "Nový produkt: tlačítko + dole.",
            "Hromadná změna nebo import z Excelu: dlaždice Excel a štítky.",
            "Je-li pokladna propojená s back office, změny se pošlou i tam (platí poslední změna).",
        ),
        listOf(
            "Home → Price list. Tap a product to change its name, price, VAT, category or icon.",
            "A new product: the + button at the bottom.",
            "Bulk changes or import from Excel: the Excel & labels tile.",
            "When the till is connected to the back office, changes go there too (the last change wins).",
        ), Screen.PRODUCTS),
    HelpArticle("staff", G_SETUP_CS, G_SETUP_EN, "Obsluha a PIN", "Staff and PIN",
        listOf(
            "Jména obsluhy: Úvodní obrazovka → Obsluha → Další jména obsluhy.",
            "Když číšník odchází, předejte jeho otevřené účty jinému (tamtéž).",
            "Role a PINy se zakládají v back office; na pokladně se pak obsluha přepíná zadáním PINu.",
            "Co smí která role: Nastavení → Účtenky, doklady a zprávy → Role a oprávnění.",
        ),
        listOf(
            "Staff names: Home → Staff → More waiter names.",
            "When a waiter leaves, hand their open bills to someone else (same screen).",
            "Roles and PINs are created in the back office; on the till staff then switch by typing their PIN.",
            "What each role may do: Settings → Receipts, documents and messages → Roles & permissions.",
        ), Screen.WAITERS),
    HelpArticle("printer", G_SETUP_CS, G_SETUP_EN, "Tiskárna netiskne", "The printer does not print",
        listOf(
            "Zkontrolujte, že je tiskárna zapnutá, má papír a víko je zavřené.",
            "Bluetooth: v telefonu musí být zapnutý Bluetooth a tiskárna spárovaná. V Nastavení → Tiskárny ji vyberte znovu.",
            "Wi-Fi: tiskárna musí být ve stejné Wi-Fi. IP adresu vytiskne samotest (podržte FEED při zapnutí).",
            "Nastavení → Tiskárny → Zkušební tisk.",
            "Když QR kód tiskne rozsypaný, snižte rychlost tisku v nastavení tiskárny.",
            "Účtenku vytisknete znovu z Historie účtenek → Tisknout kopii.",
        ),
        listOf(
            "Check the printer is on, has paper and the lid is closed.",
            "Bluetooth: Bluetooth must be on and the printer paired. Choose it again in Settings → Printers.",
            "Wi-Fi: the printer must be on the same Wi-Fi. A self-test prints its IP address (hold FEED while switching on).",
            "Settings → Printers → Test print.",
            "If the QR code prints garbled, lower the printing speed in the printer settings.",
            "Print a receipt again from Receipt history → Print copy.",
        ), Screen.SETTINGS),
    HelpArticle("eet", G_SETUP_CS, G_SETUP_EN, "EET – stav a problémy", "EET – status and problems",
        listOf(
            "Když je s EET problém (chybí certifikát, špatné heslo, certifikát vypršel), úvodní obrazovka ukáže žlutý pruh s tlačítkem Nastavit.",
            "Certifikát nahrajete v Nastavení → Fiskalizace EET 2.0.",
            "Bez internetu se tržby uloží a odešlou samy později; zákonná lhůta je 48 hodin.",
        ),
        listOf(
            "When something is wrong with EET (no certificate, wrong password, expired certificate), the home screen shows a yellow bar with a Set up button.",
            "Upload the certificate in Settings → EET 2.0 fiscalisation.",
            "Without internet sales are stored and sent later by themselves; the legal limit is 48 hours.",
        ), Screen.SETTINGS),
    HelpArticle("backup", G_SETUP_CS, G_SETUP_EN, "Záloha dat", "Backing up the data",
        listOf(
            "Nastavení → Funkce a expert nastavení → Záloha a obnova.",
            "Zadejte heslo zálohy a uložte soubor mimo tablet (Disk Google, e-mail, počítač).",
            "Heslo si zapište; bez něj zálohu nikdo neotevře.",
            "Obnova na novém zařízení: tamtéž → Obnovit ze zálohy a vyberte soubor; pak Flos zavřete a otevřete znovu.",
        ),
        listOf(
            "Settings → Features and expert settings → Backup and restore.",
            "Type a backup password and save the file outside the tablet (Google Drive, e-mail, computer).",
            "Write the password down; without it nobody can open the backup.",
            "Restore on a new device: same place → Restore from backup and choose the file; then close Flos and open it again.",
        ), Screen.SETTINGS),
    HelpArticle("update", G_SETUP_CS, G_SETUP_EN, "Nová verze aplikace", "A new version of the app",
        listOf(
            "Když je v Google Play nová verze, nahoře se objeví modrý pruh Je dostupná nová verze → Aktualizovat.",
            "Stahuje se na pozadí, můžete dál prodávat. Pak klepněte na Restartovat; data zůstanou.",
            "Verze z back office (mimo Google Play) se nabídne v Nastavení → Data a synchronizace.",
        ),
        listOf(
            "When Google Play has a new version, a blue bar appears on top: A new version is available → Update.",
            "It downloads in the background while you keep selling. Then tap Restart; the data stay.",
            "A version from the back office (outside Google Play) is offered in Settings → Data and sync.",
        ), Screen.SETTINGS),
)

/** "Nápověda": search on top, topics grouped, a tap opens the steps and a button to the screen. */
@Composable
fun HelpScreen(open: (Screen) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var articleId by rememberSaveable { mutableStateOf<String?>(null) }
    val article = ARTICLES.firstOrNull { it.id == articleId }
    InnerBack(enabled = article != null) { articleId = null }

    FlosBackground(Modifier.fillMaxSize(), watermark = false) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (article != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { articleId = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Zpět")) }
                        Text(article.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    }
                    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            article.steps.forEachIndexed { i, step ->
                                Row {
                                    Text("${i + 1}.", fontWeight = FontWeight.Bold, color = FlosColors.Lapis, modifier = Modifier.width(28.dp))
                                    Text(step, style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                        }
                    }
                    article.screen?.let { s ->
                        Button(onClick = { open(s) }) { Text(tr("Otevřít tuto obrazovku") + " – " + tr(s.label)) }
                    }
                    return@Column
                }

                Text(tr("Nápověda"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    query, { query = it }, singleLine = true, shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(tr("Co hledáte? Např. storno, tiskárna, uzávěrka")) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, tr("Vymazat")) } },
                )
                val q = CoreText.stripDiacritics(query.trim()).lowercase()
                val shown = ARTICLES.filter { a ->
                    q.isEmpty() || CoreText.stripDiacritics(a.title + " " + a.steps.joinToString(" ") + " " + a.group).lowercase().contains(q)
                }
                if (shown.isEmpty()) Text(tr("Nic nenalezeno"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                shown.groupBy { it.group }.forEach { (group, list) ->
                    Text(group, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = FlosColors.Lapis,
                        modifier = Modifier.padding(top = 8.dp))
                    list.forEach { a ->
                        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp, onClick = { articleId = a.id }) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(a.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Spacer(Modifier.width(8.dp))
                                Icon(Icons.Rounded.ChevronRight, null)
                            }
                        }
                    }
                }
            }
        }
    }
}
