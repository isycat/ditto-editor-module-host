package toolkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import toolkit.text.loc

// The tab bar the editor, its apps and their web pages share: a menu, the start tab, a tab for each document, and
// actions at its end. A desktop window wraps it in its own title bar (WindowTitleBars' WindowTabBar), with its logo, its
// window buttons and tabs that drag off the bar; a page shows it as it is.

/** How tall the window's tab bar is: taller than a pane's, as the row of the window's documents. */
val TAB_BAR_HEIGHT = 40.dp

/**
 * The tab bar's first tab, the app's start, where a new document begins: always there, its icon alone, never closed or
 * moved. [onClick] brings it forward, [tip] says what it is with its key, and [shown] lights it while it is in front, as a
 * document's tab in front is lit.
 */
class StartTab(val tip: String, val shown: Boolean, val onClick: () -> Unit)

/**
 * A tab bar: [leading] first (a window's logo and title), the [menu], the [startTab] where there is one, the [tabs]
 * (scrolled sideways where they do not fit, [tabsArea] given the row they lie in), then the [actions] and [trailing] (a
 * window's buttons).
 */
@Composable
fun TabBar(
    menu: @Composable () -> Unit,
    tabs: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
    startTab: StartTab? = null,
    tabsArea: Modifier = Modifier,
    leading: @Composable RowScope.() -> Unit = {},
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Box(modifier.fillMaxWidth().height(TAB_BAR_HEIGHT).background(Theme.colors.header)) {
        Row(
            Modifier.fillMaxSize().padding(start = 4.dp, end = if (trailing != null) 0.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading()
            menu()
            Spacer(Modifier.width(6.dp))
            Row(
                Modifier.weight(1f).fillMaxHeight().horizontalScroll(rememberScrollState()).then(tabsArea),
                verticalAlignment = Alignment.Bottom,
            ) {
                if (startTab != null) StartTabFace(startTab)
                tabs()
            }
            Spacer(Modifier.width(8.dp))
            actions()
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                trailing()
            }
        }
    }
}

/** [tab] as a tab of the bar, drawn as a document's tab is but for its title and close button. */
@Composable
fun StartTabFace(tab: StartTab) {
    val colors = Theme.colors
    val hover = rememberHover()
    Tip(tab.tip) {
        Row(
            Modifier.height(TAB_BAR_HEIGHT - 6.dp)
                .clip(RoundedCornerShape(topStart = TAB_CORNER, topEnd = TAB_CORNER))
                .background(if (tab.shown) colors.window else if (hover.hovered) colors.hover else Color.Transparent)
                .hoverable(hover.source)
                .clickable(hover.source, indication = null, onClick = tab.onClick)
                .frontEdge(tab.shown, colors.accent)
                .semantics { contentDescription = tab.tip }
                .padding(horizontal = TAB_INSET),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Home, size = 14.dp, tint = if (tab.shown) colors.text else colors.textMuted)
        }
    }
}

/**
 * A document's tab: the one in front lit, joined to what is below it; it closes from its button or a middle click, an
 * unsaved one ([dirty]) wearing a dot there until the pointer is on it. [gestures], where given, take its presses in
 * place of a click selecting it (a tab that drags along its bar); [hoverLit] lets the pointer light it; [end] stands at
 * its end where it has no close button; a [preview] tab, one the next file opened replaces, is named in italics.
 * With [iconAlone] it shows its icon and no title, which its tip and what a screen reader says still name; where nothing
 * stands at its end it is as narrow as the start tab, its unsaved dot then on its icon's corner.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun BarTab(
    title: String,
    icon: ImageVector,
    selected: Boolean,
    tip: String?,
    dirty: Boolean = false,
    onClose: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    gestures: Modifier? = null,
    hoverLit: Boolean = true,
    preview: Boolean = false,
    end: (@Composable (hovered: Boolean) -> Unit)? = null,
    iconAlone: Boolean = false,
    onSelect: () -> Unit,
) {
    val colors = Theme.colors
    val hover = rememberHover()
    val close by rememberUpdatedState(onClose)
    val narrow = iconAlone && onClose == null && end == null
    Tip(if (iconAlone) titledTip(title, tip) else tip) {
        Row(
            modifier.height(TAB_BAR_HEIGHT - 6.dp)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.type == PointerEventType.Release && event.button == PointerButton.Tertiary) {
                                close?.let {
                                    event.changes.forEach { change -> change.consume() }
                                    it()
                                }
                            }
                        }
                    }
                }
                .clip(RoundedCornerShape(topStart = TAB_CORNER, topEnd = TAB_CORNER))
                .background(if (selected) colors.window else if (hover.hovered && hoverLit) colors.hover else Color.Transparent)
                .hoverable(hover.source)
                .then(gestures ?: Modifier.clickable(hover.source, indication = null, onClick = onSelect))
                .frontEdge(selected, colors.accent)
                .then(if (iconAlone) Modifier.semantics { contentDescription = title } else Modifier)
                .padding(start = TAB_INSET, end = if (narrow) TAB_INSET else 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (narrow) {
                Box {
                    Icon(icon, size = 14.dp, tint = if (selected) colors.text else colors.textMuted)
                    if (dirty) Box(Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-4).dp).size(6.dp).clip(CircleShape).background(colors.textSecondary))
                }
                return@Row
            }
            TabFace(if (iconAlone) null else title, icon, selected, preview = preview) {
                // The space stays, so tabs never shift as the pointer moves over them.
                Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                    when {
                        dirty && !hover.hovered -> Box(Modifier.size(8.dp).clip(CircleShape).background(colors.textSecondary))
                        onClose != null && (hover.hovered || selected) -> IconButton(Icons.Close, "Close {title}".loc("title" to title), size = 24.dp, onClick = onClose)
                        end != null -> end(hover.hovered)
                    }
                }
            }
        }
    }
}

/** How far a tab's icon stands from its edge. */
private val TAB_INSET = 12.dp

/** How thick the line on the edge of the tab in front ([frontEdge]) is. */
private val EDGE = 2.dp

/** How round a tab's top corners are. */
private val TAB_CORNER = 6.dp

/**
 * The tab in front ([shown]) marked by a straight line in the accent against its left edge, from its foot to its top:
 * the tab's rounded corner cuts the line's top off at a slant, so it ends in a short point and never bends over the top.
 * It takes none of the tab's width. Goes after the tab's clip and background.
 */
internal fun Modifier.frontEdge(shown: Boolean, accent: Color): Modifier =
    if (!shown) this else drawBehind { drawRect(accent, size = Size(EDGE.toPx(), size.height)) }

/** The tip of a tab showing its icon alone: its title, then [tip] where that says more. */
internal fun titledTip(title: String, tip: String?): String = if (tip == null) title else if (title in tip) tip else "$title\n$tip"

/** What a tab shows: its icon and title (null for its icon alone), and what stands at its end. */
@Composable
fun RowScope.TabFace(title: String?, icon: ImageVector, selected: Boolean, preview: Boolean = false, end: @Composable () -> Unit) {
    val colors = Theme.colors
    Icon(icon, size = 14.dp, tint = if (selected) colors.text else colors.textMuted)
    if (title != null) Spacer(Modifier.width(7.dp))
    // A preview tab (the next click on a file replaces it) is named in italics.
    val face = if (preview) Theme.type.body.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic) else Theme.type.body
    if (title != null) Label(title, style = face, color = if (selected) colors.text else colors.textSecondary, maxLines = 1)
    Spacer(Modifier.width(4.dp))
    end()
}

/** What went wrong (or with [icon], what was done), across the top of the window's content, with a button putting it away. */
@Composable
fun ProblemBar(problem: String, modifier: Modifier, icon: ImageVector = Icons.Warning, onDismiss: () -> Unit) {
    Row(
        modifier.padding(top = 10.dp).background(Theme.colors.panelRaised).padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, tint = if (icon == Icons.Warning) Theme.colors.warning else Theme.colors.accent)
        Spacer(Modifier.width(8.dp))
        Label(problem, Modifier.weight(1f, fill = false), maxLines = 2)
        Spacer(Modifier.width(8.dp))
        IconButton(Icons.Close, "Put this away".loc) { onDismiss() }
    }
}

/**
 * Undo and redo for [undo], named for the steps they take and the keys that take them ([undoKeys], [redoKeys]). An undo
 * stack tells no one of its changes, so they are drawn again whenever what holds them is: never skipped.
 */
@Composable
@androidx.compose.runtime.NonSkippableComposable
fun UndoRedoButtons(undo: toolkit.ui.model.DocumentHistory?, undoKeys: String?, redoKeys: String?, onUndo: () -> Unit, onRedo: () -> Unit) {
    fun named(label: String, keys: String?) = if (keys == null) label else "$label ($keys)"
    IconButton(Icons.Undo, named(undo?.undoLabel ?: "Undo", undoKeys), enabled = undo?.canUndo == true) { onUndo() }
    IconButton(Icons.Redo, named(undo?.redoLabel ?: "Redo", redoKeys), enabled = undo?.canRedo == true) { onRedo() }
}
