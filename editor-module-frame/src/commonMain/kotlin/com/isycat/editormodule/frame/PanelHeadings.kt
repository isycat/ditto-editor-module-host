package com.isycat.editormodule.frame

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.PanelStrip
import com.isycat.compose.ditto.PanelTabFace
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.Tooltip
import com.isycat.editormodule.extension.HeldThing
import com.isycat.editormodule.extension.HeldThings
import com.isycat.editormodule.extension.PanelAction
import com.isycat.editormodule.host.DockGeometry
import com.isycat.editormodule.host.DockPanel
import com.isycat.editormodule.host.Docks
import com.isycat.editormodule.host.HeadingMenu
import com.isycat.editormodule.host.TabDrag
import kotlin.math.roundToInt
import toolkit.text.loc
import toolkit.ui.IconButton
import toolkit.ui.LocalCommandFailures
import toolkit.ui.MenuItem
import toolkit.ui.PopupMenu
import toolkit.ui.awaitPress
import toolkit.ui.runCommand

// The headings over docked panels, as the ditto design draws them: a strip of the panels that share a place by their
// names, the one in front lit with a line under it, and at its end what that panel offers at once. What a panel shows,
// holds and offers is the panel's to say (EditorPanel.namedThing, heldThings, headingActions); how it looks is the design's
// (PanelStrip, PanelTabFace), and what a press, a drag and a menu do is said here.

/** How high the headings over a dock are: as a [PanelStrip] is. */
internal val headingHeight: Dp @Composable @ReadOnlyComposable get() = if (Ditto.touch) 48.dp else 34.dp

/** The most room the name of a panel's thing has with its icon, and that of one held beside it. */
private val NAMED = 190.dp
private val HELD = 150.dp

/** Whether [panel] says what its heading holds, which then shows over it even where it is alone in its dock. */
@Composable
internal fun <P : DockPanel> saysHeading(layout: Docks<P>, panel: P): Boolean {
    val says by remember(layout, panel) {
        derivedStateOf { layout.namedThing(panel) != null || layout.heldThings(panel) != null || layout.headingActions(panel).isNotEmpty() }
    }
    return says
}

/**
 * The headings of [tabs], panels that share a place, [front] being the one that shows, with the things each holds after
 * it. The kind of thing it shows and what it offers stand at the end where the one in front [acts], and then [end]. They
 * scroll where they have no room, the chosen one in sight. [geometry] is where they are dragged among; null where they stay.
 */
@Composable
internal fun <P : DockPanel> PanelHeadings(
    tabs: List<P>, front: P, layout: Docks<P>, geometry: DockGeometry<P>?, modifier: Modifier = Modifier, acts: Boolean = true, end: @Composable RowScope.() -> Unit = {},
) {
    val kind = (layout.heldThings(front)?.shown()?.thing ?: layout.namedThing(front))?.kind.orEmpty()
    PanelStrip(modifier, if (acts) kind else "", {
        if (acts) HeadingActions(front, layout)
        end()
    }) {
        for (panel in tabs) key(panel) { PanelTabsOf(panel, panel == front, layout, geometry) }
    }
}

/**
 * The heading of [panel] alone in its dock without a tab ([Docks.loneTab]): the thing it shows by its icon, its name and,
 * right after that, its kind, or else its title; and what it offers at the end. It is dragged and has its menu as a tab does.
 */
@Composable
internal fun <P : DockPanel> LoneHeading(panel: P, layout: Docks<P>, geometry: DockGeometry<P>) {
    val windows = LocalOpensWindows.current
    val strip = headingHeight
    var menu by remember(panel) { mutableStateOf<IntOffset?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val thing = layout.namedThing(panel)
    val height = if (Ditto.touch) 48.dp else if (thing != null) 36.dp else 34.dp
    Row(
        Modifier.fillMaxWidth().height(height).padding(start = 12.dp, end = if (thing != null) 6.dp else 8.dp),
        Arrangement.spacedBy(if (thing != null) 8.dp else 6.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).fillMaxHeight()) {
            Tooltip(thing?.about.orEmpty()) {
                Row(
                    Modifier
                        .fillMaxSize()
                        .onGloballyPositioned {
                            origin = it.positionInRoot()
                            geometry.tabs[panel] = Rect(origin, it.size.toSize())
                        }
                        .alpha(if (geometry.dragging?.panel == panel) 0.45f else 1f)
                        .tabGestures(panel, layout, geometry, windows, strip, { origin }, { layout.show(panel) }) { menu = it }
                        .semantics { heading() },
                    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
                ) {
                    if (thing == null) Text(panel.title.loc, style = Ditto.type.panelTitle, color = Ditto.colors.primary)
                    else {
                        thing.icon?.let { Icon(it, null, size = Ditto.sizes.smallIcon, tint = Ditto.colors.primary) }
                        val body = Ditto.type.body
                        Text(thing.name, style = body.copy(lineHeight = if (Ditto.touch) body.lineHeight else 20.sp, fontWeight = FontWeight.SemiBold), color = Ditto.colors.onSurface)
                        if (thing.kind.isNotEmpty()) Text(thing.kind, Modifier.weight(1f), Ditto.type.caption, Ditto.colors.onSurfaceVariant)
                    }
                }
            }
            menu?.let { at -> PopupMenu(panelMenu(panel, layout, windows), onDismiss = { menu = null }, at = at) }
        }
        HeadingActions(panel, layout)
    }
}

/** [panel]'s tab and those of the things it holds; one of them is lit where it is [inFront]. */
@Composable
internal fun <P : DockPanel> PanelTabsOf(panel: P, inFront: Boolean, layout: Docks<P>, geometry: DockGeometry<P>?) {
    val held = layout.heldThings(panel)
    val shows = held?.shown()?.key
    PanelTab(panel, inFront && shows == null, held, layout, geometry)
    for (thing in held?.things.orEmpty()) key(thing.key) { HeldTab(thing, inFront && shows == thing.key, held!!) { layout.show(panel) } }
}

/** The thing held that shows in place of the panel's own, null while that shows. */
private fun HeldThings.shown(): HeldThing? = chosen?.let { chosen -> things.firstOrNull { it.key == chosen } }

/** What [panel] offers at once at the end of its heading. */
@Composable
internal fun <P : DockPanel> HeadingActions(panel: P, layout: Docks<P>) {
    val failures = LocalCommandFailures.current
    for (action in layout.headingActions(panel)) key(panel, action.name) {
        val menu = action.menu
        if (menu == null) {
            ActionButton(action) { runCommand(action.name, failures, action.action) }
        } else {
            fun open() = layout.menuOpen?.takeIf { it.panel == panel && it.action == action.name }
            // Gone with its button, it does not open again as that comes back.
            DisposableEffect(layout) { onDispose { if (open() != null) layout.menuOpen = null } }
            Box {
                val open = open()
                ActionButton(action, menuShows = open != null) { layout.menuOpen = HeadingMenu(panel, action.name) }
                if (open != null) key(open) { PopupMenu(menu(), onDismiss = { if (layout.menuOpen === open) layout.menuOpen = null }, below = true, opened = open.opened) }
            }
        }
    }
}

/** The button of [action], by its icon or in words; [menuShows] while its menu is open. */
@Composable
private fun ActionButton(action: PanelAction, menuShows: Boolean = false, onClick: () -> Unit) {
    val icon = action.icon
    if (icon != null) IconButton(icon, action.name, selected = action.on || menuShows, enabled = action.enabled, opensMenu = action.menu != null, onClick = onClick)
    else Button(action.name, onClick, kind = ButtonKind.Text, enabled = action.enabled)
}

/**
 * A panel's tab, by the thing it shows ([Docks.namedThing]) or else its title: a press brings the panel forward, showing
 * its own again where it showed one it holds ([held]), and a right-click offers its menu. Dragged, it shows where it
 * would go, another dock or another place among these tabs, a pane's far part splitting it, and moves there when let
 * go; let go outside the work area, the panel opens in a window of its own there.
 */
@Composable
private fun <P : DockPanel> PanelTab(panel: P, lit: Boolean, held: HeldThings?, layout: Docks<P>, geometry: DockGeometry<P>?) {
    val windows = LocalOpensWindows.current
    val height = headingHeight
    // Where in the window a right-click on the tab opened its menu, while it is open.
    var menu by remember { mutableStateOf<IntOffset?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val holds by rememberUpdatedState(held)
    val thing = layout.namedThing(panel)
    Box {
        PanelTabFace(
            thing?.name ?: panel.title.loc, lit,
            Modifier
                .onGloballyPositioned {
                    origin = it.positionInRoot()
                    // Whole, also where the strip has scrolled it out of sight.
                    geometry?.tabs?.set(panel, Rect(origin, it.size.toSize()))
                }
                .alpha(if (geometry?.dragging?.panel == panel) 0.45f else 1f)
                .tabGestures(panel, layout, geometry, windows, height, { origin }, {
                    layout.show(panel)
                    holds?.let { if (it.chosen != null) it.choose(null) }
                }) { menu = it },
            thing?.icon, thing?.about.orEmpty(), if (thing == null) Dp.Unspecified else NAMED,
        )
        menu?.let { at -> PopupMenu(panelMenu(panel, layout, windows), onDismiss = { menu = null }, at = at) }
    }
}

/** The tab of a [thing] a panel holds: a press shows it, the panel brought forward by [onFront]; its cross, a middle click or its menu closes it. */
@Composable
private fun HeldTab(thing: HeldThing, lit: Boolean, held: HeldThings, onFront: () -> Unit) {
    var menu by remember { mutableStateOf<IntOffset?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val now by rememberUpdatedState(held)
    val front by rememberUpdatedState(onFront)
    Box {
        PanelTabFace(
            thing.thing.name, lit,
            Modifier.onGloballyPositioned { origin = it.positionInRoot() }.pointerInput(thing.key) {
                awaitEachGesture {
                    val (event, down) = awaitPress()
                    down.consume()
                    when {
                        event.buttons.isSecondaryPressed -> menu = IntOffset((origin.x + down.position.x).roundToInt(), (origin.y + down.position.y).roundToInt())
                        event.buttons.isTertiaryPressed -> now.close(thing.key)
                        else -> {
                            front()
                            now.choose(thing.key)
                        }
                    }
                }
            },
            thing.thing.icon, thing.thing.about, HELD, onClose = { now.close(thing.key) },
        )
        menu?.let { at ->
            val own = thing.menu()
            PopupMenu(
                listOf(MenuItem("Close".loc) { now.close(thing.key) }) + if (own.isEmpty()) own else listOf(MenuItem.SEPARATOR) + own,
                onDismiss = { menu = null }, at = at,
            )
        }
    }
}

/**
 * A panel's tab's press, drag and right-click: a press brings it forward ([onSelect]); dragged, it shows where it would
 * go and moves there when let go, or floats in a window of its own when let go outside the work area; a right-click
 * opens its menu at the point in the window ([onMenu]). [origin] is where the tab lies in the window.
 */
internal fun <P : DockPanel> Modifier.tabGestures(
    panel: P,
    layout: Docks<P>,
    /** Where the docks lie, for the tab to be dragged among them; null in a window of the panel's own, where it stays. */
    geometry: DockGeometry<P>?,
    /** Whether a panel let go outside the work area floats in a window of its own ([LocalOpensWindows]). */
    opensWindows: Boolean,
    heading: Dp,
    origin: () -> Offset,
    onSelect: () -> Unit,
    onMenu: (IntOffset) -> Unit,
): Modifier = pointerInput(panel, opensWindows, geometry, heading) {
    awaitEachGesture {
        val (event, down) = awaitPress()
        if (event.buttons.isSecondaryPressed) {
            onMenu(IntOffset((origin().x + down.position.x).roundToInt(), (origin().y + down.position.y).roundToInt()))
            return@awaitEachGesture
        }
        // The tab's own press: the title bar round it moves the window only from a press nothing else took.
        down.consume()
        onSelect()
        if (geometry == null) return@awaitEachGesture
        var travelled = Offset.Zero
        var drag: TabDrag<P>? = null
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                drag?.let { finished ->
                    // Where it was let go, which may lie past the last move.
                    finished.pointer = origin() + change.position
                    geometry.dragging = null
                    val drop = layout.dropAt(finished.pointer, geometry, DROP_BAND.toPx(), heading.toPx(), panel)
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
