package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.Ditto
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
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalCommandFailures
import toolkit.ui.MenuItem
import toolkit.ui.PopupMenu
import toolkit.ui.Theme
import toolkit.ui.Tip
import toolkit.ui.awaitPress
import toolkit.ui.rememberHover
import toolkit.ui.runCommand

// The headings over docked panels, as the ditto design draws them: a strip of the panels that share a place by their
// names, the one in front lit with a line under it, and at its end what that panel offers at once. What a panel shows,
// holds and offers is the panel's to say (EditorPanel.namedThing, heldThings, headingActions); how it looks is said here alone.

/** How high the headings over a dock are. */
internal val HEADINGS = 34.dp

/** The most room the name of a panel's thing has with its icon, and that of one held beside it. */
private val NAMED = 190.dp
private val HELD = 150.dp

/** The most room the word for a thing's kind has at the heading's end, so that a long one leaves the tabs theirs. */
private val KIND = 120.dp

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
 * it. The kind of thing it shows and what it offers stand at the end where the one in front [acts], and then [end]. They scroll where they have no
 * room, the chosen one in sight. [geometry] is where they are dragged among; null where they stay.
 */
@Composable
internal fun <P : DockPanel> PanelHeadings(
    tabs: List<P>, front: P, layout: Docks<P>, geometry: DockGeometry<P>?, modifier: Modifier = Modifier, acts: Boolean = true, end: @Composable RowScope.() -> Unit = {},
) {
    // No background of its own: the strip shows the panel's.
    Row(modifier.height(HEADINGS).padding(start = 2.dp, end = 6.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            for (panel in tabs) key(panel) {
                val held = layout.heldThings(panel)
                val shows = held?.shown()?.key
                PanelTab(panel, panel == front && shows == null, held, layout, geometry)
                for (thing in held?.things.orEmpty()) key(thing.key) { HeldTab(thing, panel == front && shows == thing.key, held!!) { layout.show(panel) } }
            }
        }
        if (acts) {
            HeadingKind(front, layout)
            HeadingActions(front, layout)
        }
        end()
    }
}

/** The thing held that shows in place of the panel's own, null while that shows. */
private fun HeldThings.shown(): HeldThing? = chosen?.let { chosen -> things.firstOrNull { it.key == chosen } }

/** The word for the kind of thing [panel] shows, its own or one it holds, quiet at the end of its heading. */
@Composable
private fun <P : DockPanel> HeadingKind(panel: P, layout: Docks<P>) {
    val held = layout.heldThings(panel)?.shown()
    val kind = (if (held != null) held.thing else layout.namedThing(panel))?.kind.orEmpty()
    if (kind.isNotEmpty()) Label(kind, Modifier.padding(end = 8.dp).widthIn(max = KIND), Theme.type.small, Ditto.colors.onSurfaceVariant)
}

/** What [panel] offers at once at the end of its heading. */
@Composable
private fun <P : DockPanel> HeadingActions(panel: P, layout: Docks<P>) {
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
    // Where in the window a right-click on the tab opened its menu, while it is open.
    var menu by remember { mutableStateOf<IntOffset?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val holds by rememberUpdatedState(held)
    val thing = layout.namedThing(panel)
    Box {
        TabFace(
            thing?.name ?: panel.title.loc, thing?.icon, thing?.about.orEmpty(), lit, if (thing == null) Dp.Unspecified else NAMED,
            Modifier
                .onGloballyPositioned {
                    origin = it.positionInRoot()
                    // Whole, also where the strip has scrolled it out of sight.
                    geometry?.tabs?.set(panel, Rect(origin, it.size.toSize()))
                }
                .alpha(if (geometry?.dragging?.panel == panel) 0.45f else 1f)
                .tabGestures(panel, layout, geometry, windows, { origin }, {
                    layout.show(panel)
                    holds?.let { if (it.chosen != null) it.choose(null) }
                }) { menu = it },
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
        TabFace(
            thing.thing.name, thing.thing.icon, thing.thing.about, lit, HELD,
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
            onClose = { now.close(thing.key) },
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
 * A tab as it is drawn: [name], after its [icon] where it has one, both cut to [most], and its cross where [onClose]
 * closes it. [lit], it has the line under it, as wide as what it says; it is as wide unlit, so choosing another moves
 * nothing. [about] is its tip.
 */
@Composable
private fun TabFace(name: String, icon: ImageVector?, about: String, lit: Boolean, most: Dp, modifier: Modifier, onClose: (() -> Unit)? = null) {
    val hover = rememberHover()
    val seen = remember { BringIntoViewRequester() }
    LaunchedEffect(lit) { if (lit) seen.bringIntoView() }
    val ink = if (lit) Ditto.colors.accentText else Ditto.colors.onSurfaceVariant
    Tip(about) {
        Box(
            modifier.fillMaxHeight().bringIntoViewRequester(seen).semantics(mergeDescendants = true) {
                role = Role.Tab
                selected = lit
            }.background(if (hover.hovered && !lit) Theme.colors.hover else Color.Transparent).hoverable(hover.source).padding(horizontal = 10.dp),
        ) {
            Row(Modifier.align(Alignment.Center).widthIn(max = most), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Icon(icon, size = 16.dp, tint = ink)
                    Spacer(Modifier.width(6.dp))
                }
                // Cut only where there is a most: a share of the strip's endless room is none.
                Box(if (most == Dp.Unspecified) Modifier else Modifier.weight(1f, fill = false)) {
                    val chosen = Theme.type.heading
                    Label(name, if (lit) Modifier else Modifier.alpha(0f).clearAndSetSemantics {}, chosen, ink)
                    if (!lit) Label(name, style = chosen.copy(fontWeight = FontWeight.Medium), color = ink)
                }
                if (onClose != null) {
                    Spacer(Modifier.width(8.dp))
                    // Drawn 12 wide, and pressed in the room of a small button.
                    Box(Modifier.size(12.dp), Alignment.Center) { IconButton(Icons.Close, "Close {what}".loc("what" to name), Modifier.requiredSize(20.dp), small = true, size = 20.dp, onClick = onClose) }
                }
            }
            if (lit) Box(Modifier.matchParentSize(), Alignment.BottomCenter) {
                Box(Modifier.fillMaxWidth().height(3.dp).background(Ditto.colors.primary, RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)))
            }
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
    /** Where the docks lie, for the tab to be dragged among them; null in a window of the panel's own, where it stays. */
    geometry: DockGeometry<P>?,
    /** Whether a panel let go outside the work area floats in a window of its own ([LocalOpensWindows]). */
    opensWindows: Boolean,
    origin: () -> Offset,
    onSelect: () -> Unit,
    onMenu: (IntOffset) -> Unit,
): Modifier = pointerInput(panel, opensWindows, geometry) {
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
                    val drop = layout.dropAt(finished.pointer, geometry, DROP_BAND.toPx(), HEADINGS.toPx(), panel)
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
