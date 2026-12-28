package toolkit.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.PanelHeading
import com.isycat.compose.ditto.PropertyRow
import toolkit.text.loc
import com.isycat.compose.ditto.Section as DittoSection

/** How tall a document's toolbar is, under its tab. */
val DOCUMENT_TOOLBAR_HEIGHT = 36.dp

/** How wide a preferences page's names are in English ([forWords]). */
private val LABELS = 214.dp

/** What a row's unit takes at least, so the fields of rows in m, ° and × end in one line. */
private val UNIT = 16.dp

/**
 * The top of a preferences page: what it holds, or its search, then "Restore defaults" at the right, enabled only while
 * something on the page differs from the defaults.
 */
@Deprecated("What puts a page back stands at its end: a page of settings (PreferencesPage.of) places it itself")
@Composable
fun PreferencesPageHeader(resetTip: String, enabled: Boolean, onReset: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        content()
        Spacer(Modifier.width(8.dp))
        Tip(resetTip) { Button("Restore defaults".loc, icon = Icons.Reset, enabled = enabled, onClick = onReset) }
    }
}

/**
 * A preference's row: its name, its control, and, while it differs from the defaults ([defaultName]), a way
 * back to that, as the inspector's rows have.
 */
@Composable
fun PreferenceRow(
    label: String,
    tooltip: String,
    changed: Boolean,
    defaultName: String,
    onReset: () -> Unit,
    content: @Composable RowScope.() -> Unit,
) = PreferenceRow(label, tooltip, changed, defaultName, onReset, wraps = false, content)

/** As the other [PreferenceRow], growing taller for content that [wraps], as a sentence beside its name, which stands beside the first line. */
@Composable
fun PreferenceRow(
    label: String,
    tooltip: String,
    changed: Boolean,
    defaultName: String,
    onReset: () -> Unit,
    wraps: Boolean,
    content: @Composable RowScope.() -> Unit,
) {
    FieldRow(label, tooltip, labelWidth = LABELS.forWords(), wraps = wraps, reset = RowReset(defaultName, changed, onReset), content = content)
}

/** How wide the names of a panel's rows stand, which dragging the line after one changes for all of them. */
typealias LabelColumn = com.isycat.compose.ditto.LabelColumn

/** The column the rows here stand their names in; the design's own width where there is none. */
val LocalLabelColumn get() = com.isycat.compose.ditto.LocalLabelColumn

/** A row of the inspector: a label column, then the editor. */
@Composable
fun FieldRow(
    label: String,
    tooltip: String? = null,
    modifier: Modifier = Modifier,
    /** What the row's values are measured in, greyed after them, for rows whose fields have no room for it. */
    unit: String? = null,
    /** Called with where in the window a right-click on the label landed, for [PopupMenu]'s `at`, to open a menu there. */
    onMenu: ((IntOffset) -> Unit)? = null,
    /**
     * The label column's width: the panel's ([LocalLabelColumn]), which its edge drags, or the default, wider in a
     * language of longer words ([forWords]); given where labels are sentences, as in Preferences.
     */
    labelWidth: Dp? = null,
    /** Whether the row grows taller for content that wraps, as a long path's crumbs, its label beside the first line. */
    wraps: Boolean = false,
    /** Its value's way back to its default, where it has one, shown while the value is moved from it. */
    reset: RowReset? = null,
    content: @Composable RowScope.() -> Unit,
) {
    CompositionLocalProvider(LocalLabelColumn provides rowColumn(labelWidth), LocalFieldName provides label) {
        PropertyRow(
            label, modifier, changed = reset?.takeIf { it.moved }?.let { it.default.ifEmpty { "none".loc } }, onBack = { reset?.onReset?.invoke() },
            label = if (onMenu == null) Modifier else Modifier.rightPress(onMenu), tip = tooltip.orEmpty(), wraps = wraps, onPage = labelWidth != null,
        ) {
            content()
            if (unit != null) Label(unit, Modifier.widthIn(min = UNIT), style = Theme.type.small, color = Theme.colors.textMuted)
        }
    }
}

/** The column a row's name stands in: the panel's, or one of its own, [labelWidth] wide where that is given. */
@Composable
internal fun rowColumn(labelWidth: Dp? = null): LabelColumn {
    val panels = LocalLabelColumn.current
    val width = (labelWidth ?: Metrics.labelWidth.forWords()).coerceAtLeast(Metrics.labelMinWidth)
    return if (labelWidth == null && panels != null) panels else remember(width) { LabelColumn(width, range = width..width) }
}

/** Calls [onPress] with where in the window a right press on this landed, for [PopupMenu]'s `at`. */
internal fun Modifier.rightPress(onPress: (IntOffset) -> Unit): Modifier = composed {
    val place = remember { WindowPlace() }
    val press by rememberUpdatedState(onPress)
    windowPlace(place).pointerInput(Unit) {
        awaitEachGesture {
            val (event, down) = awaitPress(pass = PointerEventPass.Initial)
            if (event.buttons.isSecondaryPressed) {
                down.consume()
                press(place.at(down.position))
            }
        }
    }
}

/**
 * A value's default, [default] as it reads, whether the value is [moved] from it, and [onReset], which puts it back: a
 * [FieldRow]'s way back.
 */
class RowReset(val default: String, val moved: Boolean, val onReset: () -> Unit)

/**
 * Whether [value] is moved from [default]: by more than a float's precision, so a value kept as a float and read as
 * a double (0.3f is 0.30000001192…) stands at its default.
 */
fun moved(value: Double, default: Double): Boolean = kotlin.math.abs(value - default) > 1e-6 * maxOf(1.0, kotlin.math.abs(default))

/** What a right press on a panel's heading ([PanelHeader]) offers there: what docks the panel says it, as an editor's docks do; nothing by default. */
val LocalPanelMenu = androidx.compose.runtime.staticCompositionLocalOf<() -> List<MenuItem>> { { emptyList() } }

/** A panel's title bar with actions on the right; a right press opens the panel's menu ([LocalPanelMenu]). */
@Composable
fun PanelHeader(title: String, icon: ImageVector?, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    val menu = LocalPanelMenu.current
    val failures = LocalCommandFailures.current
    PanelHeading(title, modifier, icon, { menu().inDitto(failures) }) { CompositionLocalProvider(LocalInPanelHeader provides true) { actions() } }
}

/**
 * A collapsible group under its [title]; a right press on that calls [onMenu] with where it landed, for its menu. An [icon]
 * stands before the title in the few panels whose groups are told apart by one.
 */
@Composable
fun Section(
    title: String,
    collapsed: Boolean,
    onToggle: (Boolean) -> Unit,
    /** Stands before its title: the box that turns on what it holds. */
    leading: (@Composable () -> Unit)? = null,
    actions: @Composable () -> Unit = {},
    onMenu: ((IntOffset) -> Unit)? = null,
    icon: ImageVector? = null,
    content: @Composable () -> Unit,
) {
    val heading = if (onMenu == null) Modifier else Modifier.rightPress(onMenu)
    if (icon == null) DittoSection(title, !collapsed, onToggle, lead = leading, actions = { actions() }, heading = heading) { content() }
    else DittoSection(title, icon, !collapsed, onToggle, lead = leading, actions = { actions() }, heading = heading) { content() }
}

@Deprecated("Kept for modules built against 0.45.0", level = DeprecationLevel.HIDDEN)
@Composable
fun Section(
    title: String, collapsed: Boolean, onToggle: (Boolean) -> Unit, leading: (@Composable () -> Unit)? = null, actions: @Composable () -> Unit = {}, onMenu: ((IntOffset) -> Unit)? = null, content: @Composable () -> Unit,
) = Section(title, collapsed, onToggle, leading, actions, onMenu, null, content)
