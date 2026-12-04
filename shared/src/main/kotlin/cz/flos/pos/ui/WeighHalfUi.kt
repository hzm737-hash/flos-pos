package cz.flos.pos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.flos.core.Availability
import cz.flos.core.Money
import cz.flos.core.VatRate
import cz.flos.pos.data.ProductEntity

/** Big keys 1–9, 0, 00 and ⌫ for typing grams with a finger. */
@Composable
internal fun BigNumpad(onKey: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("00", "0", "⌫")).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { k ->
                    FilledTonalButton(onClick = { onKey(k) }, shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.width(78.dp).height(52.dp)) {
                        Text(k, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

/**
 * "Prodej na váhu": a product (or a name typed in), the grams on a big numpad, the price per kilo
 * (from the product, can be changed) and the total live. "Přidat do účtu" or "Zaplatit hned".
 * The receipt shows "0,35 kg x 480,00".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeightSaleDialog(vm: PosViewModel, p: ProductEntity?, onDismiss: () -> Unit) {
    val products by vm.products.collectAsState()
    var product by remember { mutableStateOf(p) }
    var name by remember { mutableStateOf(p?.let { Availability.withoutNumber(it.name) }.orEmpty()) }
    var grams by remember { mutableStateOf("") }
    var perKgText by remember { mutableStateOf(p?.let { Money.format(it.price, "").trim() }.orEmpty()) }
    var per100 by remember { mutableStateOf(false) }
    val g = grams.toIntOrNull() ?: 0
    val typed = Money.parse(perKgText)
    val perKg = typed?.let { if (per100) it * 10 else it } ?: 0L
    val total = Math.round(g / 1000.0 * perKg)
    val ok = g > 0 && perKg > 0 && name.isNotBlank()
    fun add(): Boolean = vm.addWeighed(product, name, g, perKg, product?.vatRate ?: VatRate.REDUCED)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Prodej na váhu")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (p == null) {
                    val weighed = products.filter { it.active && it.byWeight }
                    if (weighed.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        weighed.forEach { w ->
                            FilterChip(selected = product?.id == w.id, shape = RoundedCornerShape(50), onClick = {
                                product = w; name = Availability.withoutNumber(w.name); perKgText = Money.format(w.price, "").trim(); per100 = false
                            }, label = { Text(Availability.withoutNumber(w.name)) })
                        }
                    }
                    OutlinedTextField(name, { name = it; product = null }, label = { Text(tr("Název (nebo vyberte produkt)")) },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text((if (g > 0) "%,d".format(g).replace(',', ' ') else "0") + " g", fontSize = 36.sp, fontWeight = FontWeight.Bold)
                        Text(tr("Celkem") + " " + Money.format(total), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    BigNumpad { k ->
                        grams = when (k) {
                            "⌫" -> grams.dropLast(1)
                            else -> (grams + k).trimStart('0').take(6)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(perKgText, { perKgText = it }, label = { Text(if (per100) tr("Cena za 100 g") else tr("Cena za kg")) },
                        singleLine = true, isError = perKgText.isNotBlank() && typed == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    FilterChip(selected = per100, onClick = { per100 = !per100 }, label = { Text("100 g") }, shape = RoundedCornerShape(50))
                }
                if (ok) Text("${cz.flos.core.Qty.format(g / 1000.0)} kg x ${Money.format(perKg)}/kg = ${Money.format(total)}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { if (add()) onDismiss() }, enabled = ok) { Text(tr("Přidat do účtu")) }
                Button(onClick = { if (add()) { onDismiss(); vm.payRequests.tryEmit(Unit) } }, enabled = ok,
                    colors = ButtonDefaults.buttonColors(containerColor = FlosColors.Success)) { Text(tr("Zaplatit hned")) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Zrušit")) } },
    )
}

/**
 * "Půl na půl": pick the first half, the second half, then extras, each on one half or the whole
 * pizza. One cart line; the receipt and the kitchen ticket print it as one block.
 * Price: half of each pizza, an extra on one half at half its price (as on the website).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HalfHalfDialog(vm: PosViewModel, onDismiss: () -> Unit) {
    val products by vm.products.collectAsState()
    val categories by vm.categories.collectAsState()
    var first by remember { mutableStateOf<ProductEntity?>(null) }
    var second by remember { mutableStateOf<ProductEntity?>(null) }
    var query by remember { mutableStateOf("") }
    // Pizzas first: categories whose name says pizza, otherwise everything with a fixed price.
    val pizzaCats = categories.filter { Availability.key(it.name).contains("pizz") }.map { it.id }.toSet()
    val pool = products.filter { it.active && !it.openPrice && !it.byWeight && (pizzaCats.isEmpty() || it.categoryId in pizzaCats) }
    val shown = pool.filter { query.isBlank() || Availability.key(it.name).contains(Availability.key(query)) || it.name.startsWith(query.trim() + ".") }
    // name, price, half (0 whole, 1 first, 2 second)
    val extras = remember { mutableStateListOf<Triple<String, Long, Int>>() }
    var note by remember { mutableStateOf("") }
    val offered = (listOfNotNull(first, second).flatMap { vm.optionGroupsFor(it) }.filter { it.multiple }.flatMap { it.choices })
        .distinctBy { Availability.key(it.name) }
    val a = first; val b = second
    val price = if (a != null && b != null) (a.price + b.price) / 2 + extras.sumOf { (_, pr, h) -> if (h != 0) pr / 2 else pr } else 0L
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Pizza půl na půl")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 620.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HalfSlot(tr("1. polovina"), a, active = a == null) { first = null; extras.removeAll { it.third == 1 } }
                    HalfSlot(tr("2. polovina"), b, active = a != null && b == null) { second = null; extras.removeAll { it.third == 2 } }
                }
                if (a == null || b == null) {
                    OutlinedTextField(query, { query = it }, label = { Text(tr("Hledat (název nebo číslo)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        shown.take(80).forEach { p ->
                            val off = vm.isSoldOut(p)
                            FilterChip(selected = false, enabled = !off, shape = RoundedCornerShape(50), onClick = {
                                if (first == null) first = p else second = p
                                query = ""
                            }, label = { Text(p.name + if (off) " · " + tr("vyprodáno") else "") })
                        }
                    }
                } else {
                    if (offered.isNotEmpty()) Text(tr("Přísady – klepněte a vyberte, kam patří"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    offered.forEach { c ->
                        val off = vm.isExtraSoldOut(c.name)
                        val at = extras.indexOfFirst { Availability.key(it.first) == Availability.key(c.name) }
                        val where = if (at >= 0) extras[at].third else -1
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(c.name + " (" + Money.format(c.price) + ")" + if (off) " · " + tr("vyprodáno") else "",
                                modifier = Modifier.weight(1f), color = if (off) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface)
                            listOf(1 to "½ 1", 2 to "½ 2", 0 to tr("celá")).forEach { (h, label) ->
                                FilterChip(selected = where == h, enabled = !off, shape = RoundedCornerShape(50), onClick = {
                                    if (at >= 0) extras.removeAt(at)
                                    if (where != h) extras += Triple(c.name, c.price, h)
                                }, label = { Text(label) })
                            }
                        }
                    }
                    OutlinedTextField(note, { note = it }, label = { Text(tr("Poznámka pro kuchyň")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text(tr("Cena: polovina každé pizzy, přísada na polovině za polovic."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            Button(onClick = { if (a != null && b != null) { vm.addHalfHalf(a, b, extras.toList(), note); onDismiss() } }, enabled = a != null && b != null) {
                Text(if (a != null && b != null) tr("Přidat") + " · " + Money.format(price) else tr("Přidat"))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Zrušit")) } },
    )
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.HalfSlot(label: String, p: ProductEntity?, active: Boolean, onClear: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (p != null) FlosColors.Gold.copy(alpha = 0.22f) else if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        onClick = { if (p != null) onClear() },
        modifier = Modifier.weight(1f),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(2.dp))
            Text(p?.let { Availability.withoutNumber(it.name) } ?: tr("vyberte…"), fontWeight = FontWeight.Bold, maxLines = 2)
            if (p != null) Text(tr("klepnutím změnit"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        }
    }
}
