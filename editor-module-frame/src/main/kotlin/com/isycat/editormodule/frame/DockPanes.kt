package com.isycat.editormodule.frame

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import kotlin.math.roundToInt
import toolkit.text.inSentence
import toolkit.text.loc
import toolkit.ui.EditorPopup
import toolkit.ui.EditorTheme
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.MenuItem
import toolkit.ui.OffScreen
import toolkit.ui.Metrics
import toolkit.ui.PanelHeader
import toolkit.ui.PopupMenu
import toolkit.ui.Splitter
import toolkit.ui.Theme
import toolkit.ui.TitleBar
import toolkit.ui.awaitPress
import toolkit.ui.host.AppWindow
import toolkit.ui.rememberHover
import toolkit.ui.scaled
import com.isycat.editormodule.host.Dock
import com.isycat.editormodule.host.DockGeometry
import com.isycat.editormodule.host.DockPanel
import com.isycat.editormodule.host.Docks
import com.isycat.editormodule.host.Pane
import com.isycat.editormodule.host.TabDrag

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
) {
    val density = LocalDensity.current
    fun Dp.plus(pixels: Float) = this + with(density) { pixels.toDp() }
    Row(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { geometry.workspace = it.boundsInRoot() }) {
        if (layout.paneShown(Pane.LEFT)) {
            SidePane(Pane.LEFT, layout, geometry, loneTabs, Modifier.width(layout.leftWidth).fillMaxHeight(), content)
            Splitter(vertical = true) { layout.leftWidth = layout.leftWidth.plus(it).coerceIn(140.dp, 900.dp) }
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Box(Modifier.weight(1f).fillMaxWidth().background(Theme.colors.window).onGloballyPositioned { geometry.docks[Dock.CENTER] = it.boundsInRoot() }) {
                centre()
            }
            if (layout.paneShown(Pane.BOTTOM)) {
                Splitter(vertical = false) { layout.bottomHeight = layout.bottomHeight.plus(-it).coerceIn(90.dp, 900.dp) }
                SidePane(Pane.BOTTOM, layout, geometry, loneTabs, Modifier.height(layout.bottomHeight).fillMaxWidth(), content)
            }
        }
        if (layout.paneShown(Pane.RIGHT)) {
            Splitter(vertical = true) { layout.rightWidth = layout.rightWidth.plus(-it).coerceIn(180.dp, 900.dp) }
            SidePane(Pane.RIGHT, layout, geometry, loneTabs, Modifier.width(layout.rightWidth).fillMaxHeight(), content)
        }
    }
}

/**
 * A pane round the documents: its dock, or its two halves with a splitter between them wherever both have something to
 * show, the left and right panes' one over the other, the bottom pane's side by side.
 */
@Composable
private fun <P : DockPanel> SidePane(pane: Pane, layout: Docks<P>, geometry: DockGeometry<P>, loneTabs: Boolean, modifier: Modifier, content: @Composable (P) -> Unit) {
    val (first, second) = Dock.of(pane)
    val showsFirst = layout.shownTabs(first).isNotEmpty()
    val showsSecond = layout.shownTabs(second).isNotEmpty()
    if (!(showsFirst && showsSecond)) {
        DockArea(if (showsFirst) first else second, layout, geometry, loneTabs, modifier, content)
        return
    }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val across = pane == Pane.BOTTOM
        val wide = maxWidth
        val tall = maxHeight
        val length = with(LocalDensity.current) { (if (across) wide else tall).toPx() }.coerceAtLeast(1f)
        fun share(): Float = when (pane) {
            Pane.LEFT -> layout.leftSplit
            Pane.RIGHT -> layout.rightSplit
            else -> layout.bottomSplit
        }
        fun drag(pixels: Float) {
            val next = (share() + pixels / length).coerceIn(Docks.SPLITS)
            when (pane) {
                Pane.LEFT -> layout.leftSplit = next
                Pane.RIGHT -> layout.rightSplit = next
                else -> layout.bottomSplit = next
            }
        }
        if (across) {
            Row(Modifier.fillMaxSize()) {
                DockArea(first, layout, geometry, loneTabs, Modifier.width(wide * share()).fillMaxHeight(), content)
                Splitter(vertical = true) { drag(it) }
                DockArea(second, layout, geometry, loneTabs, Modifier.weight(1f).fillMaxHeight(), content)
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                DockArea(first, layout, geometry, loneTabs, Modifier.height(tall * share()).fillMaxWidth(), content)
                Splitter(vertical = false) { drag(it) }
                DockArea(second, layout, geometry, loneTabs, Modifier.weight(1f).fillMaxWidth(), content)
            }
        }
    }
}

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

/** One dock: the tabs that show now, and the panel in front below them. */
@Composable
private fun <P : DockPanel> DockArea(dock: Dock, layout: Docks<P>, geometry: DockGeometry<P>, loneTabs: Boolean, modifier: Modifier, content: @Composable (P) -> Unit) {
    val tabs = layout.shownTabs(dock)
    val active = layout.shown(dock) ?: return
    Column(modifier.background(Theme.colors.panel).onGloballyPositioned { geometry.docks[dock] = it.boundsInRoot() }) {
        // No background of its own: the strip shows the panel colour; the active tab is marked by its accent bar.
        if (loneTabs || tabs.size > 1) Row(Modifier.fillMaxWidth().height(Metrics.headerHeight), verticalAlignment = Alignment.Bottom) {
            for (panel in tabs) Tab(panel, panel == active, layout, geometry)
            Spacer(Modifier.weight(1f))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { content(active) }
    }
}

/** A tab's menu item that moves its panel to [dock]. */
private fun moveTo(dock: Dock): String = when (dock) {
    Dock.LEFT -> "Move to the left pane".loc
    Dock.LEFT_LOWER -> "Move to the left pane's lower half".loc
    Dock.CENTER -> "Move to the middle".loc
    Dock.RIGHT -> "Move to the right pane".loc
    Dock.RIGHT_LOWER -> "Move to the right pane's lower half".loc
    Dock.BOTTOM -> "Move to the bottom pane".loc
    Dock.BOTTOM_RIGHT -> "Move to the bottom pane's right half".loc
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
                .tabGestures(panel, layout, geometry, { origin }, { layout.show(panel) }) { menu = it }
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
                if (hover.hovered) IconButton(Icons.Detach, "Move {panel} into its own window".loc("panel" to inSentence(panel.title.loc)), size = 24.dp) { layout.detach(panel) }
            }
        }
        menu?.let { at ->
            val current = layout.dockOf(panel)
            PopupMenu(
                listOf(
                    MenuItem("Open in its own window".loc, icon = Icons.Detach) { layout.detach(panel) },
                    MenuItem.SEPARATOR,
                ) + Dock.entries.filter { it != current && it != Dock.CENTER }.map { dock ->
                    MenuItem(moveTo(dock)) { layout.moveTo(panel, dock) }
                },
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
    origin: () -> Offset,
    onSelect: () -> Unit,
    onMenu: (IntOffset) -> Unit,
): Modifier = pointerInput(panel) {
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
                    if (dock == null && drop.floats) {
                        // Out of the work area: the panel floats where it was let go, on the screen.
                        val screen = runCatching { java.awt.MouseInfo.getPointerInfo()?.location }.getOrNull()
                        layout.detach(panel, screen?.let { DpOffset(it.x.dp, it.y.dp) })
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

/** A panel in a window of its own; closing the window docks it back where it came from. */
@Composable
fun <P : DockPanel> DetachedPanel(panel: P, docks: Docks<P>, title: String, icon: Painter, content: @Composable () -> Unit) {
    // Where a tab dragged out of the main window was let go, its title bar under the pointer; else where the system puts it.
    val at = docks.floatingAt[panel]
    val state = rememberWindowState(
        position = OffScreen.position(at?.let { WindowPosition(it.x - 60.dp, it.y - 14.dp) } ?: WindowPosition.PlatformDefault),
        size = scaled(DpSize(720.dp, 480.dp)),
    )
    AppWindow(onCloseRequest = { docks.attach(panel) }, state = state, title = title, icon = icon) {
        EditorTheme {
            TitleBar(Theme.colors.header)
            Column(Modifier.fillMaxSize().background(Theme.colors.panel)) {
                PanelHeader(panel.title.loc, panel.icon) {
                    IconButton(Icons.Attach, "Dock this panel back into the main window".loc, size = 24.dp) { docks.attach(panel) }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) { content() }
            }
        }
    }
}
