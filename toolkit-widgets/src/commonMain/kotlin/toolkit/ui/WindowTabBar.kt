package toolkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import toolkit.text.loc

/**
 * The program's own icon, which a window's title bar shows where the window names none of its own: given by the
 * program as it starts its interface (a product's logo); none where it gives none.
 */
val LocalAppIcon = staticCompositionLocalOf<Painter?> { null }

/**
 * Whether, of a window's tab bar ([WindowTabBar]), only the window's own parts act: its buttons, and a press anywhere
 * else on the bar, which then moves the window as a press on its empty part does. The menu, the tabs and the actions
 * take no press meanwhile. For a program that still opens what the window shows: the window is the person's to move,
 * put away or close all the same.
 */
val LocalWindowBarOwnOnly = androidx.compose.runtime.compositionLocalOf { false }

/**
 * The window a title bar stands in for the system's: what its buttons and empty part do to it. Each system's window
 * gives its own ([maximised] read in composition, so the buttons follow it).
 */
interface WindowControls {
    val maximised: Boolean

    fun minimise()

    fun toggleMaximised()

    /** Starts the system's own move of the window from the pointer, as a press on a caption does. */
    fun move()
}

/**
 * A window's tab bar as the editor draws its own, for the editor's window, an app's and the IDE's alike:
 * the [menu] behind its hamburger at its start, its [startTab] first where there is one, then its [tabs], and its
 * [actions] at its end. Given the [controls] of the window whose
 * caption came off, it is the window's title bar too: its logo and [title] first, its own buttons last ([wideButtons]
 * spaced as Windows spaces its own), a press on its empty part moving the window and a double-click maximising it, its
 * top edge the window's top border to the system.
 */
@Composable
fun WindowTabBar(
    controls: WindowControls?,
    title: String,
    wideButtons: Boolean,
    menu: @Composable () -> Unit,
    tabs: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit,
    /** What stands beside the [title] in place of the program's icon ([LocalAppIcon]), in the accent, as an app's own icon. */
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    /** The colour [icon] is drawn in: the interface's accent unless the app has its own. */
    iconTint: Color = Theme.colors.accent,
    /** The app's start as its first tab, always there; none without it. */
    startTab: StartTab? = null,
    /** The [tabs]' drags ([TabStrip]), where they drag. */
    strip: TabStrip? = null,
    onClose: () -> Unit,
) = WindowTabBar(
    controls, androidx.compose.ui.text.AnnotatedString(title), wideButtons, menu, tabs, actions,
    icon, iconTint, startTab, strip, onClose,
)

@Composable
fun WindowTabBar(
    controls: WindowControls?,
    title: androidx.compose.ui.text.AnnotatedString,
    wideButtons: Boolean,
    menu: @Composable () -> Unit,
    tabs: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit,
    /** What stands beside the [title] in place of the program's icon ([LocalAppIcon]), in the accent, as an app's own icon. */
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    /** The colour [icon] is drawn in: the interface's accent unless the app has its own. */
    iconTint: Color = Theme.colors.accent,
    /** The app's start as its first tab, always there; none without it. */
    startTab: StartTab? = null,
    /** The [tabs]' drags ([TabStrip]), where they drag. */
    strip: TabStrip? = null,
    onClose: () -> Unit,
) {
    val ownOnly = LocalWindowBarOwnOnly.current
    // Where the window's own buttons lie in the bar, which a press reaches whatever else takes none.
    val bar = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(2) }
    val buttons = {
        val (whole, own) = bar
        if (whole != null && own != null && whole.isAttached && own.isAttached) whole.localBoundingBoxOf(own) else null
    }
    TabBar(
        menu, tabs, actions,
        modifier = if (controls != null || ownOnly) Modifier.onGloballyPositioned { bar[0] = it }.windowMoves(controls, ownOnly, buttons) else Modifier,
        startTab = startTab,
        tabsArea = if (strip != null) Modifier.tabStripArea(strip) else Modifier,
        leading = {
            if (controls != null) {
                Spacer(Modifier.width(6.dp))
                if (icon != null) Icon(icon, tint = iconTint, size = 18.dp) else LocalAppIcon.current?.let { androidx.compose.foundation.Image(it, null, Modifier.size(18.dp)) }
                Spacer(Modifier.width(8.dp))
                Label(title, Modifier.widthIn(max = 320.dp), style = Theme.type.small, color = Theme.colors.textSecondary, maxLines = 1)
                Spacer(Modifier.width(6.dp))
            }
        },
        trailing = if (controls != null) {
            {
                Row(Modifier.fillMaxHeight().onGloballyPositioned { bar[1] = it }) {
                    WindowButtons(controls, if (wideButtons) WIDE_WINDOW_BUTTON else WINDOW_BUTTON, onClose)
                }
            }
        } else {
            null
        },
    )
}


private const val NO_CLICK = Long.MIN_VALUE

/**
 * A press on the title bar where nothing else takes it moves the window through the system's own move, which snaps to
 * the screen's edges, once the pointer moves while pressed; a double-click maximises it or puts it back. The move
 * starts only once the pointer moves: started on the press, the system's move took the pointer until the button went
 * up, and the second click of a double-click never reached the title bar, which took three or four clicks.
 *
 * With [ownOnly], every press on the bar but one on the window's own [buttons] is taken here, before what lies under
 * it sees it: it moves the window, or maximises it, wherever on the bar it falls, and nothing else in the bar acts. A
 * bar that is no window's title bar ([controls] null) then takes the presses and does nothing with them.
 */
private fun Modifier.windowMoves(controls: WindowControls?, ownOnly: Boolean, buttons: () -> androidx.compose.ui.geometry.Rect?): Modifier = pointerInput(controls, ownOnly) {
    // None yet: a time of 0 is a real time, the first moment of a native window's clock.
    var lastClick = NO_CLICK
    val pass = if (ownOnly) PointerEventPass.Initial else PointerEventPass.Main
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = true, pass = pass)
        if (ownOnly) {
            if (buttons()?.contains(down.position) == true) return@awaitEachGesture
            down.consume()
        }
        if (controls == null || !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
        if (lastClick != NO_CLICK && down.uptimeMillis - lastClick < viewConfiguration.doubleTapTimeoutMillis) {
            lastClick = NO_CLICK
            controls.toggleMaximised()
            return@awaitEachGesture
        }
        while (true) {
            val change = awaitPointerEvent(pass).changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            if (ownOnly) change.consume()
            if (!change.pressed) {
                lastClick = change.uptimeMillis
                return@awaitEachGesture
            }
            if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                lastClick = NO_CLICK
                controls.move()
                return@awaitEachGesture
            }
        }
    }
}

/** The window's own buttons at the end of its title bar: minimise, maximise or put back, and close, which turns red. */
@Composable
fun WindowButtons(controls: WindowControls, width: androidx.compose.ui.unit.Dp, onClose: () -> Unit) {
    val maximised = controls.maximised
    WindowButton(Icons.Minimise, "Minimise".loc, Theme.colors.hover, width) { controls.minimise() }
    WindowButton(if (maximised) Icons.Restore else Icons.Maximise, if (maximised) "Put back".loc else "Maximise".loc, Theme.colors.hover, width) {
        controls.toggleMaximised()
    }
    WindowButton(Icons.Close, "Close".loc, Color(0xFFC42B1C), width, onClose)
}

/** How wide each of the window's own buttons is: close together, or as far apart as Windows spaces its own. */
val WINDOW_BUTTON = 34.dp
val WIDE_WINDOW_BUTTON = 46.dp

/** How large their glyphs draw, whichever width they are: as large as the editor's other icons read. */
val WINDOW_GLYPH = 20.dp

@Composable
private fun WindowButton(icon: androidx.compose.ui.graphics.vector.ImageVector, tip: String, hoverColour: Color, width: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    val hover = rememberHover()
    Tip(tip) {
        Box(
            Modifier.width(width).fillMaxHeight().background(if (hover.hovered) hoverColour else Color.Transparent)
                .hoverable(hover.source).clickable(hover.source, indication = null, onClick = onClick)
                .semantics { contentDescription = tip },
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, size = WINDOW_GLYPH, tint = if (hover.hovered && hoverColour != Theme.colors.hover) Color.White else Theme.colors.textSecondary)
        }
    }
}

/**
 * A document's tab in a window's tab bar ([WindowTabBar]), taller than a pane's: the one in front lit, darker as what is
 * below it and joined to it. One that closes does so from its cross or a middle click, as browsers' and editors' tabs
 * close; an unsaved one wears a dot there until the pointer is on it. Given a [strip] and its [key] there, it drags
 * along the bar and off it ([TabStrip]). [modifier] goes on the tab before its shape; [gestures] take its presses in
 * place of a click selecting it, on a tab of no strip; [end] stands where the cross would, on a tab that does not close.
 * [iconAlone] shows its icon without its title ([BarTab]).
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun WindowTab(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    tip: String?,
    dirty: Boolean = false,
    onClose: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    gestures: Modifier? = null,
    end: (@Composable (hovered: Boolean) -> Unit)? = null,
    strip: TabStrip? = null,
    key: Any? = null,
    preview: Boolean = false,
    iconAlone: Boolean = false,
    onSelect: () -> Unit,
) {
    val colors = Theme.colors
    val dragging = if (strip != null && key != null) Modifier.stripTab(strip, key, onSelect) else null
    BarTab(
        title, icon, selected, tip, dirty, onClose,
        modifier = modifier.then(dragging ?: Modifier),
        // A tab that drags takes its presses through its drag; any other through [gestures], else a click.
        gestures = if (dragging != null) Modifier else gestures,
        hoverLit = strip?.dragged == null,
        preview = preview,
        end = end,
        iconAlone = iconAlone,
        onSelect = onSelect,
    )
    // Pulled off the bar, the tab is drawn under the pointer, as it would stand on a bar.
    if (strip != null && key != null) {
        LiftedTab(strip, key) {
            Row(
                Modifier.height(TAB_BAR_HEIGHT - 6.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                    .background(colors.window)
                    .border(1.dp, colors.border, androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                    .frontEdge(true, colors.accent)
                    .padding(start = 12.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) { TabFace(if (iconAlone) null else title, icon, true) {} }
        }
    }
}

