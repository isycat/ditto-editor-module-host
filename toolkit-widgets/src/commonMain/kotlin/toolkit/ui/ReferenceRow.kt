package toolkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import toolkit.text.loc

/**
 * A reference's field, alike whatever it points at: what it points at, by its icon and [name] ([none] while unset);
 * a way to it, [locate], with what that does; clearing it while it is set; and the picker [onOpen] opens. It is edged
 * while [open], and warns while a reference that must be set is not. Ctrl+click (Cmd+click on macOS) goes to what it
 * points at, as a code editor goes to a definition: [goTo], by default [locate]'s way.
 */
@Composable
fun ReferenceRow(
    icon: ImageVector,
    name: String?,
    none: String,
    open: Boolean,
    warn: Boolean,
    locate: Pair<() -> Unit, String>?,
    onClear: (() -> Unit)?,
    onOpen: () -> Unit,
    goTo: (() -> Unit)? = locate?.first,
) {
    val colors = Theme.colors
    val hover = rememberHover()
    Row(
        Modifier.fillMaxWidth().height(Metrics.fieldHeight).clip(Shape)
            .ctrlClick(goTo)
            .background(if (hover.hovered || open) colors.fieldHover else colors.field)
            .border(
                1.dp,
                when {
                    open -> colors.focus
                    warn -> colors.warning.copy(alpha = 0.6f)
                    else -> colors.border
                },
                Shape,
            )
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, onClick = onOpen)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(start = 6.dp, end = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, size = 13.dp, tint = if (name == null) colors.textMuted else colors.textSecondary)
        Spacer(Modifier.width(5.dp))
        Label(name ?: none, Modifier.weight(1f), color = if (name == null) colors.textMuted else colors.text, maxLines = 1)
        locate?.let { (go, tip) -> IconButton(Icons.Search, tip, size = 18.dp, onClick = go) }
        onClear?.let { IconButton(Icons.Close, "Clear it".loc, size = 18.dp, tint = colors.textMuted, onClick = it) }
        Icon(Icons.ChevronDown, size = 13.dp)
    }
}

/**
 * Ctrl+click (Cmd+click on macOS) runs [go], as a code editor goes to a definition with it; a plain click is left to
 * what else the element does. Seen before that, which then never gets the click.
 */
fun Modifier.ctrlClick(go: (() -> Unit)?): Modifier = composed {
    val going = rememberUpdatedState(go)
    pointerInput(Unit) {
        awaitEachGesture {
            val (event, down) = awaitPress(pass = PointerEventPass.Initial)
            val action = going.value ?: return@awaitEachGesture
            if (!event.buttons.isPrimaryPressed || !(event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed)) return@awaitEachGesture
            down.consume()
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                change.consume()
                if (!change.pressed) {
                    action()
                    break
                }
            }
        }
    }
}
