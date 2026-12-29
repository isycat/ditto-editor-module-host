package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import com.isycat.editormodule.host.Dock
import com.isycat.editormodule.host.DockGeometry
import com.isycat.editormodule.host.DockPanel
import com.isycat.editormodule.host.Docks
import com.isycat.editormodule.host.Pane
import toolkit.text.loc
import toolkit.ui.EditorPopup
import toolkit.ui.LocalPanelMenu
import toolkit.ui.MenuItem
import toolkit.ui.Splitter
import toolkit.ui.Theme

// The panes a program docks its panels in, drawn over its docks ([Docks]): the docks round the documents, their tabs,
// a tab dragged to a new place, and a panel floating in a window of its own.

/**
 * The four panes with splitters between them: the documents in the middle ([centre] draws the one in front), and the
 * panes round them, each showing only while something in it does, split in two where something docks in its second
 * half. Each dock says where it lies in [geometry], for tabs dragged between them. A dock holding one panel draws
 * its tab above it where [loneTabs] and that panel has one alone ([Docks.loneTab]), as the game editor's docks do, or where that panel says what its heading holds
 * ([Docks.namedThing], [Docks.headingActions], [Docks.heldThings]); else that panel alone, with no strip above it. The
 * bottom pane's tabs stand down its left edge instead where [DockLook.sideTabs]. [content] draws a panel's own top row
 * ([Docks.topRow]) by [PanelTopRow], over the rest of it.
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
    val underLeft = DockLook.bottomUnderLeft
    SideEffect { geometry.bottomUnderLeft = underLeft }
    val left = @Composable {
        SidePane(Pane.LEFT, layout, geometry, loneTabs, keeps, Modifier.width(layout.leftWidth).fillMaxHeight(), content)
        if (layout.paneShown(Pane.LEFT)) {
            Splitter(vertical = true, onReset = { layout.resetSize(Pane.LEFT) }) { layout.leftWidth = layout.leftWidth.plus(it).coerceIn(140.dp, 900.dp) }
        }
    }
    Row(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { geometry.workspace = it.boundsInRoot() }) {
        if (!underLeft) left()
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (underLeft) left()
                Box(Modifier.weight(1f).fillMaxHeight().background(Theme.colors.window).onGloballyPositioned { geometry.docks[Dock.CENTER] = it.boundsInRoot() }) {
                    centre()
                }
            }
            if (layout.paneShown(Pane.BOTTOM)) {
                Splitter(vertical = false, onReset = { layout.resetSize(Pane.BOTTOM) }) { layout.bottomHeight = layout.bottomHeight.plus(-it).coerceIn(90.dp, 900.dp) }
            }
            SidePane(Pane.BOTTOM, layout, geometry, loneTabs, keeps, Modifier.height(layout.bottomHeight).fillMaxWidth(), content)
        }
        if (layout.paneShown(Pane.RIGHT)) {
            Splitter(vertical = true, onReset = { layout.resetSize(Pane.RIGHT) }) { layout.rightWidth = layout.rightWidth.plus(-it).coerceIn(180.dp, 900.dp) }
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
    val area = when (pane) {
        Pane.LEFT -> WindowArea.LEFT
        Pane.RIGHT -> WindowArea.RIGHT
        else -> WindowArea.BOTTOM
    }
    InSight(shown, sized.windowArea(area)) {
        // A folded half is its heading alone, and the other has the rest; never both ([Docks.folds]).
        val firstFolds = showsFirst && layout.folds(first)
        val secondFolds = showsSecond && layout.folds(second) && !firstFolds
        val split = showsFirst && showsSecond && !firstFolds && !secondFolds
        if (across) Row(Modifier.fillMaxSize()) {
            @Composable fun heading(dock: Dock) = Modifier.width(if (DockLook.sideTabs) sideTabsWidth else FOLDED_TAB * layout.shownTabs(dock).size).fillMaxHeight()
            val rest = Modifier.weight(1f).fillMaxHeight()
            DockArea(first, showsFirst, firstFolds, layout, geometry, loneTabs, keeps, if (firstFolds) heading(first) else if (split) Modifier.fillMaxWidth(share()).fillMaxHeight() else if (secondFolds) rest else Modifier.fillMaxSize(), content)
            if (split) Splitter(vertical = true, onReset = { layout.resetSplit(pane) }) { drag(it) }
            DockArea(second, showsSecond, secondFolds, layout, geometry, loneTabs, keeps, if (secondFolds) heading(second) else rest, content)
        } else Column(Modifier.fillMaxSize()) {
            val heading = Modifier.height(headingHeight).fillMaxWidth()
            val rest = Modifier.weight(1f).fillMaxWidth()
            DockArea(first, showsFirst, firstFolds, layout, geometry, loneTabs, keeps, if (firstFolds) heading else if (split) Modifier.fillMaxHeight(share()).fillMaxWidth() else if (secondFolds) rest else Modifier.fillMaxSize(), content)
            if (split) Splitter(vertical = false, onReset = { layout.resetSplit(pane) }) { drag(it) }
            DockArea(second, showsSecond, secondFolds, layout, geometry, loneTabs, keeps, if (secondFolds) heading else rest, content)
        }
    }
}

/** The room each tab of a folded half of the bottom pane has. */
private val FOLDED_TAB = 160.dp

/** What marks the place lit while a tab is dragged. */
internal const val DROP_TAG = "dock-drop"

/** How wide the band along an empty side pane's edge is, which takes a tab dropped there. */
internal val DROP_BAND = 72.dp

/**
 * Where the tab being dragged would go, lit over the docks: a separate window, as popups are, so a program's
 * native child windows (its views) do not hide it. It stands where the docks lie in the window, wherever this is called.
 */
@Composable
fun <P : DockPanel> DockDropHighlight(layout: Docks<P>, geometry: DockGeometry<P>) {
    val drag = geometry.dragging ?: return
    val density = LocalDensity.current
    val heading = headingHeight
    val drop = with(density) { layout.dropAt(drag.pointer, geometry, DROP_BAND.toPx(), heading.toPx(), drag.panel) }
    if (drop.dock != null) DropHighlight(drop.zone)
}

/** Lights [area] of the window, in its pixels, as where what is dragged would go. */
@Composable
internal fun DropHighlight(area: Rect) {
    val density = LocalDensity.current
    // To whole pixels at each edge: one more than the window has, and the popup would go to the other side of its point.
    val zone = area.roundToIntRect()
    if (zone.isEmpty) return
    Box {
        EditorPopup(at = zone.topLeft) {
            val colors = Theme.colors
            with(density) {
                Box(
                    Modifier.size(zone.width.toDp(), zone.height.toDp())
                        .testTag(DROP_TAG).background(colors.accentStrong.copy(alpha = 0.16f))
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
        val side = dock.pane == Pane.BOTTOM && DockLook.sideTabs
        val column = with(LocalDensity.current) { sideTabsWidth.toPx() }
        DisposableEffect(geometry, dock, side, column) {
            if (side) geometry.columns[dock] = column
            onDispose { geometry.columns.remove(dock) }
        }
        // The same places in the composition wherever the tabs stand, so that a panel kept stays as it is.
        Row(Modifier.fillMaxSize()) {
            if (side && front != null && (folded || tabs.size > 1)) SideTabs(tabs, front, layout, geometry, Modifier.fillMaxHeight(), folded)
            Column(Modifier.weight(1f).fillMaxHeight()) {
                if (!side) DockHeadings(tabs, front, loneTabs, folded, layout, geometry)
                else if (active != null) SideHeading(active, tabs.size == 1, layout, geometry)
                OneShown(composed, active, Modifier.weight(1f).fillMaxWidth()) { panel ->
                    CompositionLocalProvider(
                        LocalPanelMenu provides remember(panel, layout, windows) { { panelMenu(panel, layout, windows) } },
                        LocalRowBeside provides remember(panel, layout, geometry, dock, side) { if (side) RowBeside(panel, dock, layout, geometry) else null },
                    ) { content(panel) }
                }
            }
        }
    }
}

/**
 * The headings of a dock's [tabs], where [front], one of them, shows: tabs where there are several or it is [folded], and
 * over a panel alone its tab where [loneTabs] or it says what its heading holds, or a plain heading where it has no tab alone.
 */
@Composable
private fun <P : DockPanel> DockHeadings(tabs: List<P>, front: P?, loneTabs: Boolean, folded: Boolean, layout: Docks<P>, geometry: DockGeometry<P>) {
    if (front == null) return
    val says = saysHeading(layout, front)
    val alone = tabs.size == 1 && !folded
    if (alone && !layout.loneTab(front) && layout.heldThings(front)?.things.isNullOrEmpty()) {
        if (says || layout.loneTitle(front)) LoneHeading(front, layout, geometry)
    } else if (!alone || loneTabs || says) PanelHeadings(tabs, front, layout, geometry, Modifier.fillMaxWidth(), acts = !folded)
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
 * right, Float, where the program opens [windows], and the panes' other halves.
 */
internal fun <P : DockPanel> panelMenu(panel: P, layout: Docks<P>, windows: Boolean): List<MenuItem> {
    val own = layout.headingEntries(panel)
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
