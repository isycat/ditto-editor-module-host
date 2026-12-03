package toolkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

/** A collapsible group with a header row; a right-click on the header calls [onMenu] with where it landed, for its menu. */
@Composable
fun Section(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    collapsed: Boolean,
    onToggle: (Boolean) -> Unit,
    leading: @Composable () -> Unit = {},
    actions: @Composable () -> Unit = {},
    onMenu: ((IntOffset) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val hover = rememberHover()
    val place = remember { WindowPlace() }
    val menu = if (onMenu == null) Modifier else Modifier.windowPlace(place).pointerInput(onMenu) {
        awaitEachGesture {
            val (event, down) = awaitPress(pass = PointerEventPass.Initial)
            if (event.buttons.isSecondaryPressed) {
                down.consume()
                onMenu(place.at(down.position))
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().height(28.dp).background(if (hover.hovered) Theme.colors.hover else Theme.colors.panelRaised)
                .then(menu).hoverable(hover.source).clickable(hover.source, indication = null) { onToggle(collapsed) }
                .padding(start = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // As Unity's headers run: what it is, then the box turning it on, then its name; the transform has no box.
            Icon(if (collapsed) Icons.ChevronRight else Icons.ChevronDown, size = 14.dp)
            Spacer(Modifier.width(4.dp))
            Icon(icon, size = 14.dp, tint = Theme.colors.textSecondary)
            Spacer(Modifier.width(6.dp))
            leading()
            Label(title, Modifier.weight(1f), style = Theme.type.heading)
            actions()
        }
        if (!collapsed) {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp)) { content() }
        }
    }
}
