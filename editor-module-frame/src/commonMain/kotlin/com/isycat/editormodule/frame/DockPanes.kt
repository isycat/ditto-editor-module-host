package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.host.Dock
import com.isycat.editormodule.host.DockGeometry
import com.isycat.editormodule.host.DockPanel
import com.isycat.editormodule.host.Docks
import com.isycat.editormodule.host.Pane
import com.isycat.editormodule.host.TabDrag
import kotlin.math.roundToInt
import toolkit.text.inSentence
import toolkit.text.loc
import toolkit.ui.EditorPopup
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalPanelMenu
import toolkit.ui.MenuItem
import toolkit.ui.Metrics
import toolkit.ui.PopupMenu
import toolkit.ui.Splitter
import toolkit.ui.Theme
import toolkit.ui.awaitPress
import toolkit.ui.rememberHover

// The panes a program docks its panels in, drawn over its docks ([Docks]): the docks round the documents, their tabs,
// a tab dragged to a new place, and a panel floating in a window of its own.

/**
 * The four panes with splitters between them: the documents in the middle ([centre] draws the one in front), and the
 * panes round them, each showing only while something in it does, split in two where something docks in its second
 * half. Each dock says where it lies in [geometry], for tabs dragged between them. A dock holding one panel draws
 * its tab above it where [loneTabs], as the game editor's docks do; else that panel alone, with no strip above it.
 */
@Composable
fun <P : DockPanel> androidx.compose.foundation.layout.ColumnScope.DockedPanels(
    layout: Docks<P>,
    geometry: DockGeometry<P>,
    centre: @Composable () -> Unit,
    loneTabs: Boolean = true,
    content: @Composable (P) -> Unit,
) = DockedPanels(layout, geometry, centre, loneTabs, keeps = { false }, content)

/** [DockedPanels], where a panel that [keeps] says stays composed in its dock while that shows another or nothing, out of sight. */
@Composable
internal fun <P : DockPanel> androidx.compose.foundation.layout.ColumnScope.DockedPanels(
    layout: Docks<P>,
    geometry: DockGeometry<P>,
    centre: @Composable () -> Unit,
    loneTabs: Boolean,
    keeps: (P) -> Boolean,
    content: @Composable (P) -> Unit,
) {
    val density = LocalDensity.current
    fun Dp.plus(pixels: Float) = this + with(density) { pixels.toDp() }
    Row(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { geometry.workspace = it.boundsInRoot() }) {
        SidePane(Pane.LEFT, layout, geometry, loneTabs, keeps, Modifier.width(layout.leftWidth).fillMaxHeight(), content)
        if (layout.paneShown(Pane.LEFT)) {
            Splitter(vertical = true) { layout.leftWidth = layout.leftWidth.plus(it).coerceIn(140.dp, 900.dp) }
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Box(Modifier.weight(1f).fillMaxWidth().background(Theme.colors.window).onGloballyPositioned { geometry.docks[Dock.CENTER] = it.boundsInRoot() }) {
                centre()
            }
            if (layout.paneShown(Pane.BOTTOM)) {
                Splitter(vertical = false) { layout.bottomHeight = layout.bottomHeight.plus(-it).coerceIn(90.dp, 900.dp) }
            }
            SidePane(Pane.BOTTOM, layout, geometry, loneTabs, keeps, Modifier.height(layout.bottomHeight).fillMaxWidth(), content)
        }
        if (layout.paneShown(Pane.RIGHT)) {
            Splitter(vertical = true) { layout.rightWidth = layout.rightWidth.plus(-it).coerceIn(180.dp, 900.dp) }
        }
        SidePane(Pane.RIGHT, layout, geometry, loneTabs, keeps, Modifier.width(layout.rightWidth).fillMaxHeight(), content)
    }
}

/**
 * A pane round the documents, where it shows: its dock, or its two halves with a splitter between them wherever both
 * have something to show, the left and right panes' one over the other, the bottom pane's side by side. Each half has
 * its own place in the composition whatever shows, so the panels it keeps ([keeps]) stay as they are through it all.
 */
@Composable
private fun <P : DockPanel> SidePane(
    pane: Pane, layout: Docks<P>, geometry: DockGeometry<P>, loneTabs: Boolean, keeps: (P) -> Boolean, modifier: Modifier, content: @Composable (P) -> Unit,
) {
    val (first, second) = Dock.of(pane)
    val shown = layout.paneShown(pane)
    if (!shown && Dock.of(pane).none { dock -> layout.tabs.getValue(dock).any(keeps) }) return
    val showsFirst = shown && layout.shownTabs(first).isNotEmpty()
    val showsSecond = shown && layout.shownTabs(second).isNotEmpty()
    val across = pane == Pane.BOTTOM
    // How long it is across its halves, as laid out last, in pixels.
    val length = remember { floatArrayOf(1f) }
    val sized = modifier.onSizeChanged { length[0] = (if (across) it.width else it.height).coerceAtLeast(1).toFloat() }
    fun share(): Float = when (pane) {
        Pane.LEFT -> layout.leftSplit
        Pane.RIGHT -> layout.rightSplit
        else -> layout.bottomSplit
    }
    fun drag(pixels: Float) {
        val next = (share() + pixels / length[0]).coerceIn(Docks.SPLITS)
        when (pane) {
            Pane.LEFT -> layout.leftSplit = next
            Pane.RIGHT -> layout.rightSplit = next
            else -> layout.bottomSplit = next
        }
    }
    InSight(shown, sized) {
        // A folded half is its heading alone, and the other has the rest; never both ([Docks.folds]).
        val firstFolds = showsFirst && layout.folds(first)
        val secondFolds = showsSecond && layout.folds(second) && !firstFolds
        val split = showsFirst && showsSecond && !firstFolds && !secondFolds
        if (across) Row(Modifier.fillMaxSize()) {
            fun heading(dock: Dock) = Modifier.width(FOLDED_TAB * layout.shownTabs(dock).size).fillMaxHeight()
            val rest = Modifier.weight(1f).fillMaxHeight()
            DockArea(first, showsFirst, firstFolds, layout, geometry, loneTabs, keeps, if (firstFolds) heading(first) else if (split) Modifier.fillMaxWidth(share()).fillMaxHeight() else if (secondFolds) rest else Modifier.fillMaxSize(), content)
            if (split) Splitter(vertical = true) { drag(it) }
            DockArea(second, showsSecond, secondFolds, layout, geometry, loneTabs, keeps, if (secondFolds) heading(second) else rest, content)
        } else Column(Modifier.fillMaxSize()) {
            val heading = Modifier.height(Metrics.headerHeight).fillMaxWidth()
            val rest = Modifier.weight(1f).fillMaxWidth()
            DockArea(first, showsFirst, firstFolds, layout, geometry, loneTabs, keeps, if (firstFolds) heading else if (split) Modifier.fillMaxHeight(share()).fillMaxWidth() else if (secondFolds) rest else Modifier.fillMaxSize(), content)
            if (split) Splitter(vertical = false) { drag(it) }
            DockArea(second, showsSecond, secondFolds, layout, geometry, loneTabs, keeps, if (secondFolds) heading else rest, content)
        }
    }
}

/** The room each tab of a folded half of the bottom pane has. */
private val FOLDED_TAB = 160.dp

/** How wide the band along an empty side pane's edge is, which takes a tab dropped there. */
private val DROP_BAND = 72.dp

/**
 * Where the tab being dragged would go, lit over the docks: a separate window, as popups are, so a program's
 * native child windows (its views) do not hide it. It lies at the window's corner, where the docks' places are measured from.
 */
@Composable
fun <P : DockPanel> DockDropHighlight(layout: Docks<P>, geometry: DockGeometry<P>) {
    val drag = geometry.dragging ?: return
    val density = LocalDensity.current
    val drop = with(density) { layout.dropAt(drag.pointer, geometry, DROP_BAND.toPx(), Metrics.headerHeight.toPx(), drag.panel) }
    val zone = drop.zone
    if (drop.dock == null || zone.isEmpty) return
    Box {
        EditorPopup(offset = IntOffset(zone.left.roundToInt(), zone.top.roundToInt())) {
            val colors = Theme.colors
            with(density) {
                Box(
                    Modifier.size(zone.width.toDp(), zone.height.toDp())
                        .background(colors.accentStrong.copy(alpha = 0.16f))
                        .border(2.dp, colors.accent.copy(alpha = 0.8f)),
                )
            }
        }
    }
}

/** One dock: where it is [shown], or [folded] to its heading, the tabs that show now, and the panel in front below them; out of sight behind it, those it [keeps]. */
@Composable
private fun <P : DockPanel> DockArea(
    dock: Dock, shown: Boolean, folded: Boolean, layout: Docks<P>, geometry: DockGeometry<P>, loneTabs: Boolean, keeps: (P) -> Boolean, modifier: Modifier, content: @Composable (P) -> Unit,
) {
    val tabs = layout.shownTabs(dock)
    val front = if (shown) layout.shown(dock) else null
    val active = front.takeUnless { folded }
    val composed = layout.tabs.getValue(dock).filter { it == active || keeps(it) }
    if (composed.isEmpty() && !folded) return
    val windows = LocalOpensWindows.current
    InSight(front != null, modifier.background(Theme.colors.panel).onGloballyPositioned { geometry.docks[dock] = it.boundsInRoot() }) {
        Column(Modifier.fillMaxSize()) {
            // No background of its own: the strip shows the panel colour; the active tab is marked by its accent bar.
            if (front != null && (loneTabs || folded || tabs.size > 1)) Row(Modifier.fillMaxWidth().height(Metrics.headerHeight), verticalAlignment = Alignment.Bottom) {
                for (panel in tabs) Tab(panel, panel == front, layout, geometry)
                Spacer(Modifier.weight(1f))
            }
            OneShown(composed, active, Modifier.weight(1f).fillMaxWidth()) { panel ->
                CompositionLocalProvider(LocalPanelMenu provides remember(panel, layout, windows) { { panelMenu(panel, layout, windows) } }) { content(panel) }
            }
        }
    }
}

/** Where a panel can be moved to besides a side of the window, as its menu names it. */
private fun placeName(dock: Dock): String = when (dock) {
    Dock.LEFT -> "Left pane".loc
    Dock.LEFT_LOWER -> "Left pane, lower half".loc
    Dock.CENTER -> "Middle".loc
    Dock.RIGHT -> "Right pane".loc
    Dock.RIGHT_LOWER -> "Right pane, lower half".loc
    Dock.BOTTOM -> "Bottom pane".loc
    Dock.BOTTOM_RIGHT -> "Bottom pane, right half".loc
}

/**
 * What a right press on [panel]'s heading offers: its own entries ([Docks.headingEntries]), then Fold, Dock left or
 * right, Float, where the program opens [windows], and the panes' other halves; its own alone where it shows one named
 * thing ([Docks.showsNamed]).
 */
internal fun <P : DockPanel> panelMenu(panel: P, layout: Docks<P>, windows: Boolean): List<MenuItem> {
    val own = layout.headingEntries(panel)
    if (own.isNotEmpty() && layout.showsNamed(panel)) return own
    val dock = layout.dockOf(panel)
    val every = buildList {
        if (dock != null) add(MenuItem("Fold".loc) { layout.fold(panel) })
        if (dock?.pane != Pane.LEFT) add(MenuItem("Dock left".loc) { layout.moveTo(panel, Dock.LEFT) })
        if (dock?.pane != Pane.RIGHT) add(MenuItem("Dock right".loc) { layout.moveTo(panel, Dock.RIGHT) })
        if (dock != null && windows) add(MenuItem("Float".loc) { layout.detach(panel) })
        val others = Dock.entries.filter { it != dock && it != Dock.CENTER }.map { MenuItem(placeName(it)) { layout.moveTo(panel, it) } }
        add(MenuItem("Move to".loc, children = others))
    }
    return if (own.isEmpty()) every else own + MenuItem.SEPARATOR + every
}

/**
 * A panel's tab: a click brings the panel forward and a right-click offers its menu. Dragged, it shows where it
 * would go, another dock or another place among these tabs, a pane's far part splitting it, and moves there when let
 * go; let go outside the work area, the panel opens in a window of its own there.
 */
@Composable
private fun <P : DockPanel> Tab(panel: P, active: Boolean, layout: Docks<P>, geometry: DockGeometry<P>) {
    val colors = Theme.colors
    val hover = rememberHover()
    // Where in the window a right-click on the tab opened its menu, while it is open.
    var menu by remember { mutableStateOf<IntOffset?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val dragged = geometry.dragging?.panel == panel
    Box {
        Row(
            Modifier.height(Metrics.headerHeight - 2.dp)
                .onGloballyPositioned {
                    origin = it.positionInRoot()
                    geometry.tabs[panel] = it.boundsInRoot()
                }
                .alpha(if (dragged) 0.45f else 1f)
                .background(if (active) colors.panel else if (hover.hovered) colors.hover else Color.Transparent)
                .hoverable(hover.source)
                .tabGestures(panel, layout, geometry, LocalOpensWindows.current, { origin }, { layout.show(panel) }) { menu = it }
                .padding(start = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The bar's space stays in every tab, so choosing one moves nothing.
            Box(Modifier.width(2.dp).height(14.dp).background(if (active) colors.accent else Color.Transparent))
            Spacer(Modifier.width(6.dp))
            Icon(panel.icon, size = 13.dp, tint = if (active) colors.text else colors.textMuted)
            Spacer(Modifier.width(6.dp))
            Label(panel.title.loc, style = Theme.type.label, color = if (active) colors.text else colors.textSecondary)
            Spacer(Modifier.width(4.dp))
            // Offered where the pointer is, so eight tabs do not each wear it; the space stays, so tabs never shift.
            Box(Modifier.size(24.dp)) {
                if (hover.hovered && LocalOpensWindows.current) IconButton(Icons.Detach, "Move {panel} into its own window".loc("panel" to inSentence(panel.title.loc)), size = 24.dp) { layout.detach(panel) }
            }
        }
        menu?.let { at ->
            PopupMenu(
                panelMenu(panel, layout, LocalOpensWindows.current),
                onDismiss = { menu = null },
                at = at,
            )
        }
    }
}

/**
 * A panel's tab's press, drag and right-click: a press brings it forward ([onSelect]); dragged, it shows where it would
 * go and moves there when let go, or floats in a window of its own when let go outside the work area; a right-click
 * opens its menu at the point in the window ([onMenu]). [origin] is where the tab lies in the window.
 */
private fun <P : DockPanel> Modifier.tabGestures(
    panel: P,
    layout: Docks<P>,
    geometry: DockGeometry<P>,
    /** Whether a panel let go outside the work area floats in a window of its own ([LocalOpensWindows]). */
    opensWindows: Boolean,
    origin: () -> Offset,
    onSelect: () -> Unit,
    onMenu: (IntOffset) -> Unit,
): Modifier = pointerInput(panel, opensWindows) {
    awaitEachGesture {
        val (event, down) = awaitPress()
        if (event.buttons.isSecondaryPressed) {
            onMenu(IntOffset((origin().x + down.position.x).roundToInt(), (origin().y + down.position.y).roundToInt()))
            return@awaitEachGesture
        }
        // The tab's own press: the title bar round it moves the window only from a press nothing else took.
        down.consume()
        onSelect()
        var travelled = Offset.Zero
        var drag: TabDrag<P>? = null
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                drag?.let { finished ->
                    // Where it was let go, which may lie past the last move.
                    finished.pointer = origin() + change.position
                    geometry.dragging = null
                    val drop = layout.dropAt(finished.pointer, geometry, DROP_BAND.toPx(), Metrics.headerHeight.toPx(), panel)
                    val dock = drop.dock
                    if (dock == null && drop.floats && opensWindows) {
                        // Out of the work area: the panel floats where it was let go, on the screen.
                        layout.detach(panel, pointerOnScreen())
                    } else if (dock != null) {
                        layout.moveTo(panel, dock, drop.index)
                    }
                }
                break
            }
            travelled += change.positionChange()
            if (drag == null && travelled.getDistance() > viewConfiguration.touchSlop) {
                drag = TabDrag(panel).also { geometry.dragging = it }
            }
            if (drag != null) {
                drag.pointer = origin() + change.position
                change.consume()
            }
        }
    }
}

/** Where the pointer is on the screen, in the system's units, where a panel let go out of the window floats; null where the platform does not say. */
internal expect fun pointerOnScreen(): DpOffset?

/**
 * Whether the program can open windows of its own, as a panel dragged out of its window or opened "in its own window"
 * needs: the desktop frame's windows can, a native program's too, in its [EditorWindow]; a page cannot, and offers none.
 * A native program that draws [Docks] of its own provides true and shows each panel out of them in a `DetachedPanel`.
 */
val LocalOpensWindows = androidx.compose.runtime.staticCompositionLocalOf { OPENS_WINDOWS }

/** Whether a panel out of its docks has a window wherever docks are drawn: on the JVM. A native program's has one in its [EditorWindow]; a page's none. */
internal expect val OPENS_WINDOWS: Boolean
