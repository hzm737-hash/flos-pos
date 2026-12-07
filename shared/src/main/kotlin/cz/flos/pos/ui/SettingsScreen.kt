package cz.flos.pos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cz.flos.core.CzechBankAccount
import cz.flos.core.PaperWidth
import cz.flos.core.PrinterCharset
import cz.flos.core.PrintSpeed
import cz.flos.pos.LocalPlatform
import cz.flos.pos.PrinterDevice
import cz.flos.pos.print.PrinterType

/** A group of settings on the "Nastavení" list: it opens its own page. */
private data class SettingsGroup(val key: String, val title: String, val sub: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val color: androidx.compose.ui.graphics.Color)

/**
 * Nastavení: a clean list of groups, each opening its own page (company, till look and behaviour, prices,
 * documents, payments and bank, printers, back office, EET, advanced). Every setting is where it was
 * before, only sorted into pages.
 */
@Composable
fun SettingsScreen(vm: PosViewModel) {
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val groups = listOf(
        SettingsGroup("company", tr("Firemní údaje"), tr("Název, adresa, IČO, DIČ, patička"), androidx.compose.material.icons.Icons.Rounded.Storefront, FlosColors.Lapis),
        SettingsGroup("behavior", tr("Chování a vzhled pokladny"), tr("Jazyk, úvodní obrazovka, stoly, tlačítka prodeje"), androidx.compose.material.icons.Icons.Rounded.Palette, FlosColors.Turquoise),
        SettingsGroup("prices", tr("Ceny, služby a slevy"), tr("Ceníky, happy hour, typy služeb"), androidx.compose.material.icons.Icons.Rounded.Sell, FlosColors.GoldDeep),
        SettingsGroup("documents", tr("Účtenky, doklady a zprávy"), tr("Vzhled účtenky, platební metody, zprávy zákazníkům"), androidx.compose.material.icons.Icons.Rounded.ReceiptLong, FlosColors.Sky),
        SettingsGroup("payments", tr("Platby a banka"), tr("Číslo účtu, QR platba, potvrzení z banky, zvuk platby"), androidx.compose.material.icons.Icons.Rounded.AccountBalance, FlosColors.Basil),
        SettingsGroup("printers", tr("Tiskárny"), tr("Hlavní tiskárna, kuchyně, bar, zkušební tisk"), androidx.compose.material.icons.Icons.Rounded.Print, FlosColors.Tomato),
        SettingsGroup("backoffice", tr("Data a synchronizace"), tr("Back office, párování, aktualizace"), androidx.compose.material.icons.Icons.Rounded.CloudSync, FlosColors.Plum),
        SettingsGroup("eet", tr("Fiskalizace EET 2.0"), tr("Certifikát, provozovna, odesílání"), androidx.compose.material.icons.Icons.Rounded.VerifiedUser, FlosColors.LapisDeep),
        SettingsGroup("advanced", tr("Funkce a expert nastavení"), tr("Volitelné funkce, záloha, testovací data"), androidx.compose.material.icons.Icons.Rounded.Tune, androidx.compose.ui.graphics.Color(0xFF3A4A5C)),
    )
    val current = groups.firstOrNull { it.key == page }
    if (current == null) {
        FlosBackground(Modifier.fillMaxSize(), watermark = true) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tr("Nastavení"), style = MaterialTheme.typography.headlineSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    groups.forEach { g ->
                        androidx.compose.material3.Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f), shadowElevation = 1.dp, onClick = { page = g.key }) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconBadge(g.icon, g.color, 44.dp)
                                Spacer(Modifier.padding(6.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(g.title, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                                    Text(g.sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(androidx.compose.material.icons.Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
                            }
                        }
                    }
                    Text(tr("Flos 0.1.0"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.IconButton(onClick = { page = null }) {
                Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, tr("Zpět"))
            }
            IconBadge(current.icon, current.color, 32.dp)
            Spacer(Modifier.padding(4.dp))
            Text(current.title, style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        }
        if (current.key == "advanced") AdvancedScreen(vm) else SettingsPage(vm, current.key)
    }
}

@Composable
private fun SettingsPage(vm: PosViewModel, page: String) {
    val s by vm.settings.collectAsState()
    val platform = LocalPlatform.current
    var devices by remember(s.printerType) { mutableStateOf<List<PrinterDevice>?>(null) }
    val askPermission = platform.rememberPrinterPermission { devices = platform.localPrinters(s.printerType) }
    // A Bluetooth test print first asks for any missing permission, then prints.
    val askThenTest = platform.rememberPrinterPermission { vm.testPrint() }
    fun loadDevices() {
        if (platform.canUsePrinters()) devices = platform.localPrinters(s.printerType) else askPermission()
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (page == "behavior") {
            Section("Jazyk / Language")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Language.entries.forEach { l ->
                    FilterChip(selected = s.language == l, onClick = { vm.updateSettings { it.copy(language = l) } }, label = { Text(l.label) })
                }
            }

            Section(tr("Úvodní obrazovka a prodej"))
            SwitchRow(tr("Po spuštění ukázat úvodní obrazovku s dlaždicemi"), s.startOnHome) { v -> vm.updateSettings { it.copy(startOnHome = v) } }
            SwitchRow(tr("Tlačítko „Půl na půl“ na prodeji"), s.halfHalfButton) { v -> vm.updateSettings { it.copy(halfHalfButton = v) } }
            SwitchRow(tr("Tlačítko „Prodej na váhu“ na prodeji"), s.weightSaleButton) { v -> vm.updateSettings { it.copy(weightSaleButton = v) } }
            }

            if (page == "company") {
            Section(tr("Provozovna"))
            Field(tr("Název provozovny"), s.businessName) { v -> vm.updateSettings { it.copy(businessName = v) } }
            Field(tr("Adresa – ulice"), s.address1) { v -> vm.updateSettings { it.copy(address1 = v) } }
            Field(tr("Adresa – město a PSČ"), s.address2) { v -> vm.updateSettings { it.copy(address2 = v) } }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(tr("IČO"), s.ico, Modifier.weight(1f), KeyboardType.Number) { v -> vm.updateSettings { it.copy(ico = v) } }
                Field(tr("DIČ"), s.dic, Modifier.weight(1f)) { v -> vm.updateSettings { it.copy(dic = v) } }
            }
            SwitchRow(tr("Plátce DPH"), s.vatPayer) { v -> vm.updateSettings { it.copy(vatPayer = v) } }
            Field(tr("Patička účtenky"), s.footer) { v -> vm.updateSettings { it.copy(footer = v) } }
            Field(tr("Jméno obsluhy"), s.cashier) { v -> vm.updateSettings { it.copy(cashier = v) } }
            }

            if (page == "behavior") {
            Section(tr("Stoly"))
            Field(tr("Názvy stolů oddělené čárkou (prázdné = bez mapy stolů)"), s.tables) { v -> vm.updateSettings { it.copy(tables = v) } }
            Text(tr("Stolů: %d", s.tableList.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (page == "prices") PricingSettings(vm, s)

            if (page == "documents") AdminSettings(vm, s)

            if (page == "payments") {
            Section(tr("QR platba"))
            val iban = s.iban
            OutlinedTextField(
                value = s.bankAccount,
                onValueChange = { v -> vm.updateSettings { it.copy(bankAccount = v) } },
                label = { Text(tr("Číslo účtu (např. 19-2000145399/0800) nebo IBAN")) },
                singleLine = true,
                isError = s.bankAccount.isNotBlank() && iban == null,
                supportingText = {
                    Text(
                        when {
                            s.bankAccount.isBlank() -> tr("Bez čísla účtu nelze tisknout QR platbu.")
                            iban == null -> tr("Neplatné číslo účtu.")
                            else -> tr("IBAN: ") + CzechBankAccount.formatIban(iban)
                        }
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
            BankSettings(vm, s)
            }

            if (page == "printers") {
            Section(tr("Hlavní tiskárna (účtenky)"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                platform.printerTypes.forEach { t ->
                    FilterChip(selected = s.printerType == t, onClick = { vm.updateSettings { it.copy(printerType = t) } }, label = { Text(platform.printerTypeLabel(t)) })
                }
            }
            if (s.printerType != PrinterType.NETWORK) {
                Text(
                    if (s.printerAddress.isBlank()) tr("Není vybrána žádná tiskárna.") else tr("Vybraná tiskárna: %s (%s)", s.printerName, s.printerAddress),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    platform.printerHelp(s.printerType),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = { loadDevices() }) { Icon(Icons.Filled.Print, null); Text(tr("  Vybrat tiskárnu")) }
                devices?.let { list ->
                    if (list.isEmpty()) Text(tr("Nenalezena žádná tiskárna."))
                    list.forEach { d ->
                        FilterChip(
                            selected = d.address == s.printerAddress,
                            onClick = { vm.updateSettings { it.copy(printerAddress = d.address, printerName = d.name) } },
                            label = { Text("${d.name}  ${d.address}") },
                        )
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field(tr("IP adresa tiskárny (např. 192.168.1.50)"), s.printerHost, Modifier.weight(2f), KeyboardType.Uri) { v ->
                        vm.updateSettings { it.copy(printerHost = v.trim()) }
                    }
                    NumberField(tr("Port"), s.printerPort, 1..65535, Modifier.weight(1f)) { p -> vm.updateSettings { it.copy(printerPort = p) } }
                }
                Text(
                    tr("Tiskárna musí být ve stejné Wi-Fi síti jako telefon nebo tablet. IP adresu vytiskne většina tiskáren na samotestu (podržte tlačítko FEED při zapnutí). Port bývá 9100."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(tr("Šířka papíru"), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PaperWidth.entries.forEach { p ->
                    FilterChip(selected = s.paperWidth == p, onClick = { vm.updateSettings { it.copy(paperWidth = p) } }, label = { Text("${p.mm} mm") })
                }
            }
            Text(tr("Znaková sada (diakritika)"), style = MaterialTheme.typography.labelLarge)
            Column {
                PrinterCharset.entries.forEach { c ->
                    FilterChip(selected = s.charset == c, onClick = { vm.updateSettings { it.copy(charset = c) } }, label = { Text(tr(c.label)) })
                }
            }
            SwitchRow(tr("Tisknout účtenku automaticky po platbě"), s.autoPrint) { v -> vm.updateSettings { it.copy(autoPrint = v) } }
            SwitchRow(tr("Před každým tiskem se zeptat (Tisknout / Netisknout)"), s.askBeforePrint) { v -> vm.updateSettings { it.copy(askBeforePrint = v) } }
            SwitchRow(tr("Otevírat pokladní zásuvku při platbě hotově"), s.openDrawer) { v -> vm.updateSettings { it.copy(openDrawer = v) } }
            SwitchRow(tr("Rychlý QR kód (kreslí ho tiskárna)"), s.printerNativeQr) { v -> vm.updateSettings { it.copy(printerNativeQr = v) } }
            Text(tr("QR kód se tiskne mnohem rychleji. Zkuste zkušební tisk: když QR kód chybí, tiskárna to neumí a nechte vypnuté."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (s.printerType != PrinterType.NETWORK) {
                Text(tr("Rychlost tisku"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrintSpeed.entries.forEach { p ->
                        FilterChip(selected = s.printerSpeed == p, onClick = { vm.updateSettings { it.copy(printerSpeed = p) } }, label = { Text(tr(p.label)) })
                    }
                }
                Text(tr("Vyzkoušejte zkušební tisk. Když se místo QR kódu vytisknou náhodné znaky, vraťte rychlost o stupeň níž."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { if (s.printerType == PrinterType.BLUETOOTH && !platform.canUsePrinters()) askThenTest() else vm.testPrint() }, enabled = vm.printer.isConfigured(s)) {
                    Icon(Icons.Filled.Print, null); Text(tr("  Zkušební tisk"))
                }
                OutlinedButton(onClick = { vm.openDrawer() }, enabled = vm.printer.isConfigured(s)) { Text(tr("Otevřít zásuvku")) }
            }
            OutlinedButton(onClick = { vm.testCzech() }, enabled = vm.printer.isConfigured(s)) { Text(tr("Test češtiny")) }
            Text(tr("Když se místo č, ř, ů tisknou jiné znaky, zkuste jinou znakovou sadu výše."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            PrinterProfilesSection(vm)
            }

            if (page == "backoffice") BackOfficeSettings(vm, s)
            if (page == "eet") EetSettings(vm, s)
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
        }
    }
}

@Composable
internal fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp))
}

@Composable
internal fun Field(
    label: String,
    value: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    keyboard: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard), modifier = modifier,
    )
}

@Composable
internal fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Spacer(Modifier.padding(4.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
