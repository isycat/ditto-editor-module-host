package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.Tooltip
import com.isycat.compose.ditto.TooltipSurface
import com.isycat.compose.ditto.opensMenu
import com.isycat.compose.ditto.Button as DittoButton
import com.isycat.compose.ditto.Checkbox as DittoCheckbox
import com.isycat.compose.ditto.IconButton as DittoIconButton
import com.isycat.compose.ditto.Switch as DittoSwitch
import com.isycat.compose.ditto.Text as DittoText

// The toolkit's names for the ditto design's buttons, ticks and tips, as programs built on it call them. What they look
// like and do is the design's (com.isycat.compose.ditto); new code calls that.

/** A short explanation after a hover pause, with the shortcut if there is one. */
@Composable
fun Tip(text: String?, modifier: Modifier = Modifier, content: @Composable () -> Unit) = Tooltip(text.orEmpty(), modifier, content = content)

/** Shows [tip] once the pointer has rested on [content] for [delayMillis], until it leaves or presses; none where not [enabled]. */
@Composable
fun HoverTip(tip: @Composable () -> Unit, modifier: Modifier = Modifier, delayMillis: Long = TIP_DELAY, enabled: Boolean = true, content: @Composable () -> Unit) =
    Tooltip(tip, modifier, shows = enabled, wait = delayMillis, content = content)

/**
 * A tip's words, in its box, for a view that shows them itself: broken into lines where they are long, at a width they
 * read well at, or where [wrap], as wide as the room they are given, as a compiler's long message is.
 */
@Composable
fun TipText(text: String, wrap: Boolean = false) {
    if (wrap) TooltipSurface { DittoText(text, style = Ditto.type.small, lines = Int.MAX_VALUE) } else TooltipSurface(text)
}

/** A square icon button, known by its [tooltip]; [selected] shows it as an active toggle, and [small] is one inside a field, a row or a [Section]'s heading.
 * While it is not [enabled], [why] says so after its name. */
@Composable
fun IconButton(
    icon: ImageVector,
    tooltip: String?,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    tint: Color? = null,
    small: Boolean = false,
    /** About how large it is: it has the nearest of the design's sizes. */
    size: Dp = if (small) 24.dp else Metrics.fieldHeight,
    /** Whether a press opens a menu, which it then has the mark of. */
    opensMenu: Boolean = false,
    why: String = "",
    onClick: () -> Unit,
) = DittoIconButton(
    icon, tooltip.orEmpty(), onClick, modifier, if (size <= 24.dp) IconSize.Small else if (size > 34.dp) IconSize.Tool else IconSize.Normal, on = selected, enabled = enabled, opensMenu = opensMenu, tint = tint ?: Color.Unspecified, why = why,
)

@Deprecated("Kept for modules built against 0.49.0", level = DeprecationLevel.HIDDEN)
@Composable
fun IconButton(
    icon: ImageVector, tooltip: String?, modifier: Modifier = Modifier, selected: Boolean = false, enabled: Boolean = true, tint: Color? = null, small: Boolean = false,
    size: Dp = if (small) 24.dp else Metrics.fieldHeight, opensMenu: Boolean = false, onClick: () -> Unit,
) = IconButton(icon, tooltip, modifier, selected, enabled, tint, small, size, opensMenu, "", onClick)

/** A text button; [primary] is the one action a dialog suggests. While it is not [enabled], [why] says so in a tooltip. */
@Composable
fun Button(text: String, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true, icon: ImageVector? = null, why: String = "", onClick: () -> Unit) =
    DittoButton(text, onClick, modifier, if (primary) ButtonKind.Main else ButtonKind.Plain, icon, enabled, tip = if (enabled) "" else why)

@Deprecated("Kept for modules built against 0.49.0", level = DeprecationLevel.HIDDEN)
@Composable
fun Button(text: String, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true, icon: ImageVector? = null, onClick: () -> Unit) = Button(text, modifier, primary, enabled, icon, "", onClick)

/** Marks some of many, called [name]. One thing that is on or off by itself is a [Switch]. */
@Composable
fun Checkbox(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, name: String = "") = DittoCheckbox(checked, onChange, name, modifier)

/** Turns one thing, called [name], on or off, at once. While it is not [enabled], [why] says so in a tooltip. */
@Composable
fun Switch(on: Boolean, onChange: (Boolean) -> Unit, name: String, modifier: Modifier = Modifier, enabled: Boolean = true, why: String = "") = DittoSwitch(on, onChange, name, modifier, enabled, why = why)

@Deprecated("Kept for modules built against 0.49.0", level = DeprecationLevel.HIDDEN)
@Composable
fun Switch(on: Boolean, onChange: (Boolean) -> Unit, name: String, modifier: Modifier = Modifier, enabled: Boolean = true) = Switch(on, onChange, name, modifier, enabled, "")

/** A toolbar button named by its icon and [text], opening a menu of [items], made when it opens so checks show the current state. */
@Composable
fun MenuButton(icon: ImageVector, text: String, tooltip: String?, items: () -> List<MenuItem>) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.opensMenu()) {
        Tip(tooltip) { DittoButton(text, { open = true }, kind = ButtonKind.Plain, icon = icon) }
        if (open) PopupMenu(items(), onDismiss = { open = false }, below = true)
    }
}

/**
 * The + on a list's heading that adds to that list, opening a menu of what can be added ([items], made as it opens).
 * Every editor's lists add this one way (docs/ux-standards.md I5, W7): an icon on the heading, its words in [tooltip].
 * It is as large as the design has buttons where it stands: 32 in a panel's heading ([PanelHeader]) or its own top row ([InPanelHeading]), 20 in a [Section]'s.
 */
@Composable
fun AddMenu(tooltip: String, modifier: Modifier = Modifier, items: () -> List<MenuItem>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(Icons.Plus, tooltip, modifier, selected = open, small = !LocalInPanelHeader.current, opensMenu = true) { open = true }
        if (open) PopupMenu(items(), onDismiss = { open = false }, below = true)
    }
}

/** Whether this is among a panel's heading's actions ([PanelHeader]), whose buttons are larger than a [Section]'s. */
internal val LocalInPanelHeader = staticCompositionLocalOf { false }

/** [content] is in a row over a panel that is no [PanelHeader], as the panel's own top row: its buttons are a heading's ([AddMenu]). */
@Composable
fun InPanelHeading(content: @Composable () -> Unit) = CompositionLocalProvider(LocalInPanelHeader provides true, content)

/** How long the pointer rests on a thing before its tip shows, in milliseconds. */
const val TIP_DELAY: Long = com.isycat.compose.ditto.DittoMotion.TIP
