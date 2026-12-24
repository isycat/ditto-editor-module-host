package toolkit.ui

import com.isycat.compose.ditto.ReferenceField
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput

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
) = ReferenceField(
    name, onOpen, LocalFieldName.current, Modifier.ctrlClick(goTo), icon, none, open, warn,
    onGo = locate?.first, goes = locate?.second.orEmpty(), onClear = onClear,
)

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
