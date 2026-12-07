package cz.flos.pos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalTime

private val ROW = 44.dp

/**
 * A time picker like on a phone: two wheels (hours, minutes) to turn with a finger,
 * and quick buttons "+15 … +60 min" from now. [onPick] gets the chosen time.
 */
@Composable
fun TimeWheelPicker(value: LocalTime, onPick: (LocalTime) -> Unit, modifier: Modifier = Modifier) {
    // Every minute, so the wheels show exactly the time that will be confirmed.
    val minutes = remember { (0 until 60).toList() }
    val hours = remember { (0 until 24).toList() }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(15, 20, 30, 45, 60).forEach { m ->
                AssistChip(onClick = { onPick(roundUp5(LocalTime.now().plusMinutes(m.toLong()))) }, label = { Text("+$m min") })
            }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            // The band in the middle marks the chosen row.
            Box(Modifier.width(196.dp).height(ROW).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(14.dp)))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Wheel(hours, hours.indexOf(value.hour)) { onPick(LocalTime.of(hours[it], value.minute)) }
                Text(":", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Wheel(minutes, value.minute) { onPick(LocalTime.of(value.hour, minutes[it])) }
            }
        }
    }
}

/** The next 5-minute step at or after [t] (19:32 → 19:35). */
fun roundUp5(t: LocalTime): LocalTime {
    val m = t.hour * 60 + t.minute
    val up = ((m + 4) / 5 * 5) % (24 * 60)
    return LocalTime.of(up / 60, up % 60)
}

/** One wheel: five rows visible, the middle one is chosen; it snaps to a row after a swipe. */
@Composable
private fun Wheel(items: List<Int>, selected: Int, onSelected: (Int) -> Unit) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = selected.coerceAtLeast(0))
    val fling = rememberSnapFlingBehavior(state)
    // The row in the middle while turning.
    val centre by remember { derivedStateOf {
        val first = state.firstVisibleItemIndex
        val offset = state.firstVisibleItemScrollOffset
        val rowPx = state.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 1
        (first + if (offset > rowPx / 2) 1 else 0).coerceIn(0, items.lastIndex)
    } }
    // Turned by hand: report the row it stopped on (always to the newest callback and value).
    val report by androidx.compose.runtime.rememberUpdatedState(onSelected)
    val current by androidx.compose.runtime.rememberUpdatedState(selected)
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collect { moving -> if (!moving && centre != current) report(centre) }
    }
    // Set from outside (a quick button): turn to it.
    LaunchedEffect(selected) { if (!state.isScrollInProgress && centre != selected && selected >= 0) state.animateScrollToItem(selected) }
    LazyColumn(
        state = state, flingBehavior = fling, modifier = Modifier.width(88.dp).height(ROW * 5),
        contentPadding = PaddingValues(vertical = ROW * 2), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(items.size) { i ->
            val distance = kotlin.math.abs(i - centre)
            Box(Modifier.height(ROW).width(88.dp).alpha(when (distance) { 0 -> 1f; 1 -> 0.55f; else -> 0.25f }), contentAlignment = Alignment.Center) {
                Text(
                    items[i].toString().padStart(2, '0'),
                    textAlign = TextAlign.Center,
                    style = if (distance == 0) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                    fontWeight = if (distance == 0) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}
