package cz.flos.pos.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import cz.flos.pos.LocalPlatform
import kotlin.math.abs

/**
 * Back on a swipe that starts at the left edge and moves right. Only the edge counts, so scrolling
 * the category chips or a list sideways never goes back by mistake. The touch is only watched, never
 * taken, so buttons near the edge keep working.
 */
@Composable
fun Modifier.edgeSwipeBack(enabled: Boolean, onBack: () -> Unit): Modifier {
    if (!enabled) return this
    val back by rememberUpdatedState(onBack)
    val density = LocalDensity.current
    val edge = with(density) { 28.dp.toPx() }
    val distance = with(density) { 90.dp.toPx() }
    return this.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.position.x > edge) return@awaitEachGesture
            val start = down.position
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                val dx = change.position.x - start.x
                val dy = change.position.y - start.y
                if (abs(dy) > distance) break // a scroll down, not a swipe
                if (dx > distance && dx > abs(dy) * 2) { back(); break }
            }
        }
    }
}

/** A screen inside a screen (a report, an article): the system back gesture closes it first. */
@Composable
fun InnerBack(enabled: Boolean = true, onBack: () -> Unit) {
    LocalPlatform.current.BackHandler(enabled, onBack)
}
