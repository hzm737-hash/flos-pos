package cz.flos.pos.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.flos.core.Availability
import cz.flos.core.Money
import cz.flos.pos.data.CategoryEntity
import cz.flos.pos.data.ProductEntity

/** An icon in a soft coloured circle: the Flos style for categories, products and the icon picker. */
@Composable
fun IconBadge(icon: ImageVector, color: Color, size: androidx.compose.ui.unit.Dp = 36.dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(CircleShape).background(Brushes.soft(color)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(size * 0.56f)) }
}

/** Gentle two-tone fills, so a colour never looks flat or loud. */
object Brushes {
    fun soft(c: Color) = androidx.compose.ui.graphics.Brush.linearGradient(listOf(c.copy(alpha = 0.92f), c))
}

/**
 * A product on the sale screen: the full name (up to three lines, smaller letters for long names), the
 * menu number as a small badge, the icon in a coloured circle (or the photo) and the price. A sold-out
 * product is greyed out with "Vyprodáno". Long press: sold out today / until switched back / back on sale.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProductTileV2(
    p: ProductEntity,
    color: Color,
    icon: ImageVector?,
    photo: androidx.compose.ui.graphics.ImageBitmap?,
    soldOut: Boolean,
    onClick: () -> Unit,
    onSoldOut: (off: Boolean, today: Boolean) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val number = Availability.number(p.name)
    val name = Availability.withoutNumber(p.name)
    // Long names get smaller letters, so the whole name fits on the tile.
    val size = when {
        name.length <= 16 -> 16.sp
        name.length <= 26 -> 15.sp
        name.length <= 38 -> 13.5.sp
        else -> 12.5.sp
    }
    val tint = color.copy(alpha = 0.13f)
    Box {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 1.dp,
            modifier = Modifier.height(132.dp).fillMaxWidth()
                .alpha(if (soldOut) 0.55f else 1f)
                .combinedClickable(onClick = onClick, onLongClick = { menu = true }),
        ) {
            Box(Modifier.fillMaxSize().background(tint)) {
                Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.Top) {
                        if (number != null) Box(
                            Modifier.clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = 0.85f)).padding(horizontal = 7.dp, vertical = 2.dp),
                        ) { Text(number.toString(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                        Spacer(Modifier.weight(1f))
                        if (photo != null) androidx.compose.foundation.Image(
                            photo, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)),
                        ) else if (icon != null) IconBadge(icon, color, 30.dp)
                    }
                    Text(
                        name, fontSize = size, lineHeight = size * 1.18f, fontWeight = FontWeight.SemiBold, maxLines = 3,
                        overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (p.openPrice) tr("Cena?") else Money.format(p.price), style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold, color = color, modifier = Modifier.weight(1f))
                        if (soldOut) Text(tr("Vyprodáno"), color = MaterialTheme.colorScheme.error, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (soldOut) DropdownMenuItem(text = { Text(tr("Zpět v prodeji")) }, leadingIcon = { Icon(Icons.Rounded.Restore, null) },
                onClick = { menu = false; onSoldOut(false, false) })
            else {
                DropdownMenuItem(text = { Text(tr("Vyprodáno dnes")) }, leadingIcon = { Icon(Icons.Rounded.Today, null) },
                    onClick = { menu = false; onSoldOut(true, true) })
                DropdownMenuItem(text = { Text(tr("Vyprodáno do odvolání")) }, leadingIcon = { Icon(Icons.Rounded.Block, null) },
                    onClick = { menu = false; onSoldOut(true, false) })
            }
        }
    }
}

/**
 * The category chips. Hold a chip and drag it left or right to put the categories in another order;
 * the order is kept (and goes to the back office as the categories' sort order).
 */
@Composable
fun CategoryChips(
    categories: List<CategoryEntity>,
    selected: Long?,
    onSelect: (Long?) -> Unit,
    onReorder: (List<CategoryEntity>) -> Unit,
    extra: @Composable () -> Unit = {},
) {
    // The order while dragging; back to the stored one whenever it changes.
    val order = remember(categories) { mutableStateListOf<CategoryEntity>().apply { addAll(categories) } }
    val widths = remember { mutableStateMapOf<Long, Int>() }
    var dragged by remember { mutableStateOf<Long?>(null) }
    var offset by remember { mutableStateOf(0f) }
    val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.toPx() }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text(tr("Vše")) }, shape = RoundedCornerShape(50))
        // Keyed by the category: after a swap the dragged chip keeps its own gesture, so it can go on moving
        // past more neighbours in one drag (without the key the drag stopped after the first swap).
        order.forEach { c -> key(c.id) {
            val isDragged = dragged == c.id
            val lift by animateFloatAsState(if (isDragged) 1.08f else 1f)
            val chipColor = Color(c.color)
            Box(
                Modifier
                    .onSizeChanged { widths[c.id] = it.width }
                    .graphicsLayer { translationX = if (isDragged) offset else 0f; scaleX = lift; scaleY = lift }
                    .then(if (isDragged) Modifier.shadow(6.dp, RoundedCornerShape(50)) else Modifier)
                    // Restarted when the stored order changes, so a later drag works on the new list, not the old one.
                    .pointerInput(c.id, categories) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { dragged = c.id; offset = 0f },
                            onDragEnd = { dragged = null; offset = 0f; if (order.map { it.id } != categories.map { it.id }) onReorder(order.toList()) },
                            onDragCancel = { dragged = null; offset = 0f; if (order.map { it.id } != categories.map { it.id }) onReorder(order.toList()) },
                            onDrag = { change, amount ->
                                change.consume()
                                offset += amount.x
                                val i = order.indexOfFirst { it.id == c.id }
                                // Past half of the neighbour: swap places with it.
                                if (offset > 0 && i < order.lastIndex) {
                                    val w = (widths[order[i + 1].id] ?: 0) + gap
                                    if (offset > w / 2) { order.add(i + 1, order.removeAt(i)); offset -= w }
                                } else if (offset < 0 && i > 0) {
                                    val w = (widths[order[i - 1].id] ?: 0) + gap
                                    if (-offset > w / 2) { order.add(i - 1, order.removeAt(i)); offset += w }
                                }
                            },
                        )
                    },
            ) {
                FilterChip(
                    selected = selected == c.id, onClick = { onSelect(c.id) }, label = { Text(c.name) }, shape = RoundedCornerShape(50),
                    leadingIcon = ProductIcons.of(c.icon)?.let { icon -> { IconBadge(icon, chipColor, 22.dp) } },
                    border = if (isDragged) androidx.compose.foundation.BorderStroke(2.dp, chipColor) else null,
                )
            }
        } }
        extra()
    }
}

/** "Vyprodáno": everything switched off now, dishes and extras, with a switch each and a search. */
@Composable
fun SoldOutDialog(vm: PosViewModel, onDismiss: () -> Unit) {
    val soldOut by vm.soldOut.collectAsState()
    val products by vm.products.collectAsState()
    var query by remember { mutableStateOf("") }
    var today by remember { mutableStateOf(true) }
    val extras = remember(products) { vm.allExtraNames() }
    val q = Availability.key(query)
    val now = System.currentTimeMillis()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Vyprodáno")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Vypnuté položky nejdou prodat na pokladně a hned zešednou na webu i v QR menu; web je nedovolí objednat."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = today, onClick = { today = true }, label = { Text(tr("Jen dnes")) })
                    FilterChip(selected = !today, onClick = { today = false }, label = { Text(tr("Do odvolání")) })
                }
                OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text(tr("Hledat")) }, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    val shownProducts = products.filter { q.isEmpty() || Availability.key(it.name).contains(q) }
                        .sortedWith(compareByDescending<ProductEntity> { soldOut.productOff(it.id, now, it.name) }.thenBy { Availability.number(it.name) ?: Int.MAX_VALUE })
                    item { Text(tr("Jídla a nápoje"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp)) }
                    items(shownProducts, key = { "p" + it.id }) { p ->
                        val off = soldOut.productOff(p.id, now, p.name)
                        SoldOutRow(p.name, off, soldOut.items.firstOrNull { it.id == p.id }?.until) { vm.setSoldOut(p, it, today) }
                    }
                    val shownExtras = extras.filter { q.isEmpty() || Availability.key(it).contains(q) }
                    if (shownExtras.isNotEmpty()) item { Column { HorizontalDivider(Modifier.padding(vertical = 6.dp)); Text(tr("Přísady a extra"), style = MaterialTheme.typography.labelLarge) } }
                    items(shownExtras, key = { "e$it" }) { e ->
                        val off = soldOut.extraOff(e, now)
                        SoldOutRow(e, off, soldOut.extras.firstOrNull { Availability.key(it.name) == Availability.key(e) }?.until) { vm.setExtraSoldOut(e, it, today) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Hotovo")) } },
        dismissButton = {
            val any = soldOut.active(now).let { it.items.isNotEmpty() || it.extras.isNotEmpty() }
            if (any) TextButton(onClick = { vm.clearSoldOut() }) { Text(tr("Vše zpět v prodeji")) }
        },
    )
}

@Composable
private fun SoldOutRow(name: String, off: Boolean, until: Long?, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, fontWeight = if (off) FontWeight.Bold else FontWeight.Normal, color = if (off) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            if (off) Text(if (until != null) tr("Vyprodáno dnes") else tr("Vyprodáno do odvolání"), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // On = on sale; switching off marks it sold out.
        Switch(checked = !off, onCheckedChange = { onChange(!it) })
    }
}

/** The button on the sale screen with the number of sold-out items. */
@Composable
fun SoldOutButton(vm: PosViewModel, onClick: () -> Unit) {
    val s by vm.soldOut.collectAsState()
    val n = s.active().let { it.items.size + it.extras.size }
    FilterChip(
        selected = n > 0, onClick = onClick, shape = RoundedCornerShape(50),
        label = { Text(if (n > 0) tr("Vyprodáno (%d)", n) else tr("Vyprodáno")) },
        leadingIcon = { Icon(Icons.Rounded.Block, null, Modifier.size(18.dp)) },
    )
}
