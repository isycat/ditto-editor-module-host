package toolkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/**
 * The edge between two parts of a pane, dragged to give one more of the room: [onDrag] is told how far the pointer
 * went, in pixels, between [onStart] and [onEnd], and [onReset], where there is one, that the edge was
 * double-clicked, which puts it back where it stands by default.
 */
@Composable
fun Splitter(
    vertical: Boolean, modifier: Modifier = Modifier, onStart: () -> Unit = {}, onEnd: () -> Unit = {}, onReset: (() -> Unit)? = null, onDrag: (Float) -> Unit,
) {
    val hover = rememberHover()
    // The drag reads the newest callbacks, whose sizes are this frame's.
    val drag by androidx.compose.runtime.rememberUpdatedState(onDrag)
    val start by androidx.compose.runtime.rememberUpdatedState(onStart)
    val end by androidx.compose.runtime.rememberUpdatedState(onEnd)
    val reset by androidx.compose.runtime.rememberUpdatedState(onReset)
    Box(
        modifier.then(if (vertical) Modifier.width(4.dp).fillMaxHeight() else Modifier.height(4.dp).fillMaxWidth())
            .background(if (hover.hovered) Theme.colors.accentStrong.copy(alpha = 0.5f) else Theme.colors.window)
            .hoverable(hover.source)
            .pointerHoverIcon(if (vertical) widgetPlatform.acrossPointer else widgetPlatform.upDownPointer)
            .pointerInput(onReset != null) {
                if (onReset != null) detectTapGestures(onDoubleTap = { reset?.invoke() })
            }
            .pointerInput(vertical) {
                detectDragGestures(onDragStart = { start() }, onDragEnd = { end() }, onDragCancel = { end() }) { change, delta ->
                    change.consume()
                    drag(if (vertical) delta.x else delta.y)
                }
            },
    )
}
