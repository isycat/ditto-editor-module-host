package toolkit.ui

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/**
 * Autoscroll on the middle button, as compost's scrollables have it: a middle press on a view whose content is longer
 * than it starts it; the view scrolls towards the pointer at [autoScrollSpeed] of its distance from the press. Held and
 * moved, letting go ends it; a click (let go before the pointer has moved far enough to scroll) keeps it on until a
 * wheel turn or any other press, which it takes. The pointer shows the way it scrolls. A press something inside takes
 * first (a tab closing on it) is left to it.
 */
@Composable
fun Modifier.middleButtonAutoScroll(state: ScrollableState): Modifier {
    val scope = rememberCoroutineScope()
    var pointer by remember { mutableStateOf<PointerIcon?>(null) }
    val upDown = widgetPlatform.upDownPointer
    return this
        .then(pointer?.let { Modifier.pointerHoverIcon(it, overrideDescendants = true) } ?: Modifier)
        .pointerInput(state) {
            awaitPointerEventScope {
                while (true) {
                    val down = awaitPointerEvent(PointerEventPass.Main)
                    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
                    if (down.type != PointerEventType.Press || down.button != PointerButton.Tertiary) continue
                    val press = down.changes.firstOrNull() ?: continue
                    if (press.isConsumed || !(state.canScrollForward || state.canScrollBackward)) continue
                    press.consume()
                    val anchor = press.position
                    var at = anchor
                    var held = true
                    var draggedWhileHeld = false
                    pointer = upDown
                    val scrolling = scope.launch {
                        var last = 0L
                        while (isActive) {
                            val now = withFrameNanos { it }
                            val seconds = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.05f)
                            last = now
                            val speed = autoScrollSpeed(at.y - anchor.y, density)
                            if (speed != 0f && seconds > 0f) state.scrollBy(speed * seconds)
                        }
                    }
                    try {
                        // Set when a press ended it: its release is autoscroll's too.
                        var swallowRelease = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull() ?: continue
                            if (event.type == PointerEventType.Scroll) break
                            if (event.type == PointerEventType.Press) {
                                event.changes.forEach { it.consume() }
                                swallowRelease = true
                                break
                            }
                            at = change.position
                            val moved = autoScrollSpeed(at.y - anchor.y, density) != 0f
                            draggedWhileHeld = draggedWhileHeld || held && moved
                            @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
                            if (event.type == PointerEventType.Release && event.button == PointerButton.Tertiary) {
                                event.changes.forEach { it.consume() }
                                if (draggedWhileHeld) break
                                held = false
                            } else if (event.type == PointerEventType.Move) {
                                change.consume()
                            }
                        }
                        if (swallowRelease) {
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.type == PointerEventType.Release || event.type == PointerEventType.Press) event.changes.forEach { it.consume() }
                            } while (event.buttons.isPrimaryPressed || event.buttons.isSecondaryPressed || event.buttons.isTertiaryPressed)
                        }
                    } finally {
                        scrolling.cancel()
                        pointer = null
                    }
                }
            }
        }
}

/**
 * Autoscroll's speed, pixels a second, at [distance] pixels from where it started, as compost's: none within 4 dp, then
 * 9 dp a second for each dp beyond, and more the further the pointer goes.
 */
fun autoScrollSpeed(distance: Float, density: Float): Float {
    val travel = (abs(distance) / density - 4f).coerceAtLeast(0f)
    return sign(distance) * density * travel * (9f + travel * 0.09f)
}

