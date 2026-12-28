package com.isycat.editormodule.frame

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.Side
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.Tooltip
import com.isycat.editormodule.host.Dock
import com.isycat.editormodule.host.DockGeometry
import com.isycat.editormodule.host.DockPanel
import com.isycat.editormodule.host.Docks
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostPanel
import toolkit.text.loc
import toolkit.ui.InPanelHeading
import toolkit.ui.PopupMenu
import toolkit.ui.widgetPlatform

// Tabs down the side of the pane under the documents, as the ditto design has them where height is scarce: an icon for each
// panel in a column at the left, and over the panel in front its own top row alone. A panel by itself has no tab: its icon
// begins that row, and it is dragged by it.

/** How the frame draws the docks, for a program to choose as it starts. */
object DockLook {
    /**
     * Whether the bottom pane's tabs are icons in a column down its left edge, or down each half's where it is split, and
     * a panel alone there begins its top row with its icon, by which it is dragged. The other panes keep their tabs on top. A
     * panel gives what stands in its own top row in [com.isycat.editormodule.extension.EditorPanel.topRow].
     */
    var sideTabs: Boolean by mutableStateOf(false)

    /** Whether the bottom pane runs under the left one too, from the window's left edge, and the left one ends over it. */
    var bottomUnderLeft: Boolean by mutableStateOf(false)
}

/** How wide the column of side tabs is: a button, and [tabSide] at each side of it. */
internal val sideTabsWidth: Dp @Composable @ReadOnlyComposable get() = Ditto.sizes.control + tabSide * 2

private val tabSide: Dp @Composable @ReadOnlyComposable get() = if (Ditto.touch) 6.dp else 4.dp

/** The column of [tabs], [front] being the one that shows, with a line between it and what stands beside it; none of them where the dock is [folded] to it. They scroll where they have no room. */
@Composable
internal fun <P : DockPanel> SideTabs(tabs: List<P>, front: P, layout: Docks<P>, geometry: DockGeometry<P>, modifier: Modifier = Modifier, folded: Boolean = false) {
    Column(modifier.width(sideTabsWidth).verticalScroll(rememberScrollState()).padding(horizontal = tabSide, vertical = 5.dp).selectableGroup(), Arrangement.spacedBy(4.dp)) {
        for (panel in tabs) key(panel) {
            val lit = panel == front && !folded
            PanelIcon(panel, panel.title.loc, Side.Right, layout, geometry, Ditto.sizes.icon, if (lit) Ditto.colors.onSecondaryContainer else Ditto.colors.onSurfaceVariant, Modifier.ground(lit)) {
                role = Role.Tab
                selected = lit
            }
        }
    }
    if (!folded) Box(Modifier.width(1.dp).fillMaxHeight().background(Ditto.colors.outlineVariant))
}

/** A side tab's ground: the design's for the one chosen, and for another none but the pointer's light. */
@Composable
private fun Modifier.ground(lit: Boolean): Modifier {
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(8.dp)
    return clip(shape).then(if (lit) Modifier.background(Ditto.colors.secondaryContainer) else Modifier.hoverable(source).indication(source, LocalIndication.current))
}

/** The icon of [panel], alone in its place, by which it is dragged, and which offers its menu as its tab would. */
@Composable
private fun <P : DockPanel> PanelGrip(panel: P, layout: Docks<P>, geometry: DockGeometry<P>) = PanelIcon(
    panel, "{panel}: drag to move this panel".loc("panel" to panel.title.loc), Side.Above, layout, geometry, Ditto.sizes.smallIcon, Ditto.colors.onSurface, Modifier.pointerHoverIcon(widgetPlatform.grabPointer),
) { role = Role.Button }

/** [panel]'s icon in the room of a button, pressed, dragged and right-clicked as its tab is. */
@Composable
private fun <P : DockPanel> PanelIcon(
    panel: P, tip: String, side: Side, layout: Docks<P>, geometry: DockGeometry<P>, size: Dp, ink: Color, drawn: Modifier, says: SemanticsPropertyReceiver.() -> Unit,
) {
    val windows = LocalOpensWindows.current
    val heading = headingHeight
    val name = panel.title.loc
    var menu by remember { mutableStateOf<IntOffset?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box {
        Tooltip(tip, side = side) {
            // What takes the press comes first and stays as it is: a change before it, as of the ground as the tab is chosen,
            // would end the drag that began with that press.
            Box(
                Modifier.size(Ditto.sizes.control)
                    .onGloballyPositioned {
                        origin = it.positionInRoot()
                        geometry.tabs[panel] = Rect(origin, it.size.toSize())
                    }
                    .tabGestures(panel, layout, geometry, windows, heading, { origin }, { layout.show(panel) }) { menu = it }
                    .semantics(mergeDescendants = true) {
                        contentDescription = name
                        onClick {
                            layout.show(panel)
                            true
                        }
                        says()
                    }
                    .then(drawn)
                    .graphicsLayer { alpha = if (geometry.dragging?.panel == panel) 0.45f else 1f },
                Alignment.Center,
            ) { Icon(panel.icon, null, size = size, tint = ink) }
        }
        menu?.let { at -> PopupMenu(panelMenu(panel, layout, windows), onDismiss = { menu = null }, at = at) }
    }
}

/**
 * What stands over [panel], in front where the tabs are at the side, that has no top row of its own ([Docks.topRow]): the
 * thing it shows, what it holds and what it offers, where it says any; and where it is [alone], the icon it is dragged by first,
 * with its title where it says none. One with a row has it all there ([PanelTopRow]).
 */
@Composable
internal fun <P : DockPanel> SideHeading(panel: P, alone: Boolean, layout: Docks<P>, geometry: DockGeometry<P>) {
    if (layout.topRow(panel) != null) return
    val says = saysHeading(layout, panel)
    if (!alone && !says) return
    Row(Modifier.fillMaxWidth().height(headingHeight).padding(start = if (alone) 6.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
        if (alone) PanelGrip(panel, layout, geometry)
        if (says) PanelHeadings(listOf(panel), panel, layout, geometry = null, Modifier.weight(1f))
        else Text(panel.title.loc, Modifier.padding(start = 6.dp), Ditto.type.label, Ditto.colors.onSurface)
    }
}

/** What the frame puts in the top row of [panel], in front in [dock] with its tabs at the side: see [PanelTopRow]. */
@Stable
internal class RowBeside<P : DockPanel>(private val panel: P, private val dock: Dock, private val layout: Docks<P>, private val geometry: DockGeometry<P>) {
    // A panel kept behind another has its row still, out of sight, and nothing of the frame's in it.
    private val inFront get() = layout.shown(dock) == panel

    @Composable
    fun RowScope.Before() {
        if (!inFront) return
        if (layout.shownTabs(dock).size == 1) PanelGrip(panel, layout, geometry)
        if (layout.heldThings(panel)?.things?.isNotEmpty() == true) PanelTabsOf(panel, true, layout, geometry = null)
    }

    @Composable
    fun RowScope.After() {
        if (inFront) HeadingActions(panel, layout)
    }
}

/** What stands beside a panel's own in its top row; null where the tabs over it say it. Not static: what reads it alone composes again. */
internal val LocalRowBeside = compositionLocalOf<RowBeside<*>?> { null }

/**
 * [panel]'s own top row ([Docks.topRow]), where it has one, as high as a heading and with a line under it ([Docks.topRowLine]): over the panel's content, within what
 * the program draws for it in [DockedPanels]. Where the pane's tabs are at the side ([DockLook.sideTabs]) it begins with the
 * icon the panel is dragged by, if it is alone there, and ends with what its heading would offer ([Docks.headingActions]).
 */
@Composable
fun <P : DockPanel> PanelTopRow(layout: Docks<P>, panel: P, modifier: Modifier = Modifier) {
    val row = layout.topRow(panel) ?: return
    val beside = LocalRowBeside.current
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(headingHeight).padding(horizontal = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            beside?.run { Before() }
            Row(Modifier.weight(1f).fillMaxHeight(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { InPanelHeading { row() } }
            beside?.run { After() }
        }
        if (layout.topRowLine(panel)) Box(Modifier.fillMaxWidth().height(1.dp).background(Ditto.colors.outlineVariant.copy(alpha = 0.8f)))
    }
}

/** What a module's [panel] shows, docked or in a window of its own: its top row, and its content under it. */
@Composable
internal fun PanelWithRow(state: HostDocuments, panel: HostPanel) {
    Column(Modifier.fillMaxSize()) {
        PanelTopRow(state.docks, panel)
        panel.panel.Content(state.panelPlace, Modifier.weight(1f).fillMaxWidth())
    }
}
