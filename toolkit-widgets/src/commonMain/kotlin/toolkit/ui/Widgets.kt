package toolkit.ui

import toolkit.text.Languages
import androidx.compose.ui.layout.layout
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.focusable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.round
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import kotlin.math.abs
import kotlin.math.roundToInt

val Shape = RoundedCornerShape(Metrics.radius)

@Composable
fun Label(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = Theme.type.body,
    color: Color = Theme.colors.text,
    maxLines: Int = 1,
) {
    // Its words are laid out once for every label of the theme that shows the same in the same room (EDITOR-5). Words a
    // person can select are Compose's own text, which selecting works on; very long ones, seldom shown twice, are not kept.
    val words = if (text.length <= SHARED_LABEL && !selectable()) sharedWords() else null
    if (words != null) {
        SharedText(SharedWords.OfLabel(text, style.copy(color = color), words, maxLines), modifier)
        return
    }
    val signed = remember(text) { signed(text) }
    if (signed == null) BasicText(text, modifier, style.copy(color = color), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    else BasicText(signed, modifier, style.copy(color = color), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

/** The longest text, in characters, a [Label] shares the layout of. */
private const val SHARED_LABEL = 1000

@Composable
fun Label(
    text: androidx.compose.ui.text.AnnotatedString,
    modifier: Modifier = Modifier,
    style: TextStyle = Theme.type.body,
    color: Color = Theme.colors.text,
    maxLines: Int = 1,
) {
    BasicText(text, modifier, style.copy(color = color), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

/**
 * Remembers whether the pointer is over the element this modifier goes on: noted as the element says so on [source],
 * with nothing started to listen for it.
 */
class Hover {
    /** How many times the pointer has come over it and not yet left. */
    private var over by mutableIntStateOf(0)

    val source: MutableInteractionSource = object : MutableInteractionSource {
        private val said = MutableInteractionSource()
        override val interactions get() = said.interactions

        override suspend fun emit(interaction: androidx.compose.foundation.interaction.Interaction) {
            note(interaction)
            said.emit(interaction)
        }

        override fun tryEmit(interaction: androidx.compose.foundation.interaction.Interaction): Boolean {
            note(interaction)
            return said.tryEmit(interaction)
        }
    }

    private fun note(interaction: androidx.compose.foundation.interaction.Interaction) {
        when (interaction) {
            is androidx.compose.foundation.interaction.HoverInteraction.Enter -> over++
            is androidx.compose.foundation.interaction.HoverInteraction.Exit -> over = (over - 1).coerceAtLeast(0)
        }
    }

    /** Whether it is, read where it is drawn as well as where it is composed. */
    internal val isHovered: Boolean get() = over > 0

    val hovered: Boolean @Composable get() = isHovered
}

@Composable
fun rememberHover() = remember { Hover() }

/**
 * What this holds or is does not take the keyboard as the mouse presses it, as a toolbar's buttons in a desktop program:
 * typing goes on where it was, and what it opens (quick search, a menu) gives the keyboard back there as it closes. Tab
 * still stops at it.
 */
fun Modifier.leavesKeyboard(): Modifier = composed {
    // Asked as the keyboard is asked for, never drawn: no state of the composition's.
    val pressed = remember { booleanArrayOf(false) }
    focusProperties { if (pressed[0]) canFocus = false }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                // Before the button hears the press, and until it has heard the last release.
                if (awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }) pressed[0] = true
                if (awaitPointerEvent(PointerEventPass.Final).changes.none { it.pressed }) pressed[0] = false
            }
        }
    }
}

/**
 * The chosen row of a list a picker shows, as the pointer and the keys choose it. The pointer points at a row that is
 * in view already, so choosing by pointing never scrolls the list, which would move it under the pointer; the keys,
 * and typing a search, choose rows that may be out of view, and [KeepChoiceInView] brings each into view.
 */
@Stable
class ListChoice(initial: Int) {
    var index by mutableIntStateOf(initial)
        private set

    /** Counts the choices made by keys or typing, each of which the list brings into view. */
    var stepped by mutableIntStateOf(0)
        private set

    /** Chooses row [index], as the pointer resting on it does. */
    fun point(index: Int) {
        this.index = index
    }

    /** Chooses row [index], as a key or a search does, bringing it into view. */
    fun step(index: Int) {
        this.index = index
        stepped++
    }
}

/**
 * Keeps [list]'s chosen row in view as the keys move it, scrolling by as little as brings it in; as the list opens,
 * the row chosen then shows with a few rows above it. Only the wheel, and the keys, scroll the list.
 */
@Composable
fun KeepChoiceInView(list: androidx.compose.foundation.lazy.LazyListState, choice: ListChoice) {
    LaunchedEffect(choice.stepped) {
        val index = choice.index
        if (choice.stepped == 0) {
            list.scrollToItem(maxOf(0, index - OPENING_CONTEXT_ROWS))
            return@LaunchedEffect
        }
        list.showWhole(index)
    }
}

/** Scrolls by as little as shows row [index] whole, one cut off at an edge too; not at all where it shows whole already. */
internal suspend fun androidx.compose.foundation.lazy.LazyListState.showWhole(index: Int) {
    val info = layoutInfo
    val row = info.visibleItemsInfo.firstOrNull { it.index == index }
    when {
        row == null -> scrollToItem(if (index < (info.visibleItemsInfo.firstOrNull()?.index ?: 0)) index else maxOf(0, index - info.visibleItemsInfo.size + 2))
        row.offset < info.viewportStartOffset -> scrollBy((row.offset - info.viewportStartOffset).toFloat())
        row.offset + row.size > info.viewportEndOffset -> scrollBy((row.offset + row.size - info.viewportEndOffset).toFloat())
    }
}

/** How many rows show above a picker's chosen row as it opens. */
private const val OPENING_CONTEXT_ROWS = 3

/**
 * [value] as a person writes it, to at most [decimals] places, with the decimal mark of the language in use: "0.25", not
 * "0.2500000003"; "0,25" in German. It reads back as it is ([parseNumber]), so a field has it to type over, and a copy; where
 * it is only looked at, [readableNumber] is the design's. Files keep numbers as Kotlin writes them.
 */
fun formatNumber(value: Double, integer: Boolean = false, decimals: Int = 4): String {
    if (integer) return value.roundToInt().toString()
    // Dust from floating-point arithmetic, such as a transform's round trip, reads as the nought it stands for.
    if (abs(value) < 1e-9) return "0"
    val written = if (abs(value) >= 1e6 || abs(value) < 1e-4) fourFigures(value) else roundedPlain(value, decimals)
    val decimal = Languages.current.decimal
    return if (decimal == '.') written else written.replace('.', decimal)
}

/** [formatNumber], with a space between thousands as the design has every amount that is looked at: "10 000", "1 482.6". */
fun readableNumber(value: Double, integer: Boolean = false, decimals: Int = 4): String {
    val written = formatNumber(value, integer, decimals)
    val from = written.indexOfFirst(Char::isDigit)
    val whole = written.drop(from).takeWhile(Char::isDigit)
    val apart = whole.reversed().chunked(3).joinToString(THOUSANDS).reversed()
    return written.take(from) + apart + written.drop(from + whole.length)
}

/** A no-break space, as wide as the design draws it: the design's typeface has a thin space (U+2009) of half a pixel, which nobody sees. */
private const val THOUSANDS = "\u00A0"

/** The spaces between a number's thousands, thin or not, as in a number copied from where it is read. */
private val BETWEEN_THOUSANDS = Regex("""(?<=\d)[ \u00A0\u2009\u202F](?=\d{3}(?!\d))""")

/** The number a person typed, with the decimal mark of the language in use or a point, as either is on a keyboard, its thousands apart or not: null for none. */
fun parseNumber(text: String): Double? =
    text.trim().replace(BETWEEN_THOUSANDS, "").replace(Languages.current.decimal, '.').replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

/** A thin rule between groups. */
@Composable
fun Separator(modifier: Modifier = Modifier, vertical: Boolean = false) {
    Box(
        (if (vertical) modifier.width(1.dp).fillMaxHeight() else modifier.height(1.dp).fillMaxWidth())
            .background(Theme.colors.border),
    )
}

/** Requests focus once, as a dialog's first field does. */
@Composable
fun AutoFocus(requester: FocusRequester) {
    LaunchedEffect(requester) { requester.requestFocus() }
}

/** A box filling the space with the panel background and a muted centred message. */
@Composable
fun EmptyMessage(text: String, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit = {}) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Label(text, style = Theme.type.body, color = Theme.colors.textMuted, maxLines = 3)
        content()
    }
}

/**
 * A popup drawn at the interface size, as the window it opens from is. [below] places it under its anchor, its left
 * edges together, or above where there is no room below; [at] places it at that point of the window, kept inside it,
 * whatever its anchor; [beside] places it beside its anchor as a submenu lies beside its entry, on the side with room;
 * otherwise it lies at [offset] from the anchor's corner, [alignment] saying which part of it lines up there. Where it
 * is drawn is the platform's ([WidgetPlatform.Popup]): on the desktop a window of its own or a layer of the one window,
 * in a browser a layer of the page.
 */
@Composable
fun EditorPopup(
    onDismissRequest: (() -> Unit)? = null,
    below: Boolean = false,
    offset: IntOffset = IntOffset(0, 0),
    alignment: Alignment = Alignment.TopStart,
    focusable: Boolean = false,
    onPreviewKeyEvent: ((androidx.compose.ui.input.key.KeyEvent) -> Boolean)? = null,
    at: IntOffset? = null,
    beside: Boolean = false,
    content: @Composable () -> Unit,
) {
    val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 2.dp.roundToPx() }
    val placement = remember(below, offset, alignment, gap, at, beside) {
        when {
            at != null -> AtPoint(at)
            beside -> BesideAnchor(offset.y)
            below -> BelowAnchor(gap)
            else -> AtAnchor(alignment, offset)
        }
    }
    widgetPlatform.Popup(placement, onDismissRequest, focusable, onPreviewKeyEvent, content)
}

/** A popup's shadow, where the platform draws popups so that one shows ([WidgetPlatform.popupShadows]). */
fun Modifier.popupShadow(elevation: Dp): Modifier = if (widgetPlatform.popupShadows) shadow(elevation, Shape) else this

/** Under its anchor, left edges together and kept on screen, or above it where there is no room below. */
internal class BelowAnchor(private val gap: Int) : androidx.compose.ui.window.PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: androidx.compose.ui.unit.IntRect,
        windowSize: androidx.compose.ui.unit.IntSize,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        popupContentSize: androidx.compose.ui.unit.IntSize,
    ): IntOffset {
        val x = anchorBounds.left.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
        val under = anchorBounds.bottom + gap
        val y = if (under + popupContentSize.height <= windowSize.height) under else maxOf(0, anchorBounds.top - gap - popupContentSize.height)
        return IntOffset(x, y)
    }
}

/** Beside its anchor, as [submenuPosition] places a submenu beside its entry, [lift] from the entry's top. */
private class BesideAnchor(private val lift: Int) : androidx.compose.ui.window.PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: androidx.compose.ui.unit.IntRect,
        windowSize: androidx.compose.ui.unit.IntSize,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        popupContentSize: androidx.compose.ui.unit.IntSize,
    ): IntOffset = submenuPosition(anchorBounds, popupContentSize, windowSize, lift)
}

/**
 * Where a submenu [size] large lies in a window [window] large, opened from the entry at [entry], which spans its
 * menu's width: to the right of the menu, or to its left where the right has no room for it, so it never lies over the
 * menu it opened from while either side has room; where neither has, on the side with more, against the window's
 * edge. Its top is [lift] from the entry's, moved up where the window ends before it does, so all of it shows.
 */
fun submenuPosition(entry: androidx.compose.ui.unit.IntRect, size: androidx.compose.ui.unit.IntSize, window: androidx.compose.ui.unit.IntSize, lift: Int = 0): IntOffset {
    val x = when {
        entry.right + size.width <= window.width -> entry.right
        entry.left - size.width >= 0 -> entry.left - size.width
        window.width - entry.right >= entry.left -> maxOf(0, window.width - size.width)
        else -> 0
    }
    val y = (entry.top + lift).coerceIn(0, maxOf(0, window.height - size.height))
    return IntOffset(x, y)
}

/** At [point] in the window, as [contextMenuPosition] places it, wherever its anchor is. */
internal class AtPoint(private val point: IntOffset) : androidx.compose.ui.window.PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: androidx.compose.ui.unit.IntRect,
        windowSize: androidx.compose.ui.unit.IntSize,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        popupContentSize: androidx.compose.ui.unit.IntSize,
    ): IntOffset = contextMenuPosition(point, popupContentSize, windowSize)
}

/**
 * Where a menu [size] large that a right-click at [point] opens lies in a window [window] large, as desktop menus do:
 * its corner at the point, below and to the right of it, or above or to the left of it on a side with no room, and
 * against the window's edge where neither side has room, so all of it shows.
 */
fun contextMenuPosition(point: IntOffset, size: androidx.compose.ui.unit.IntSize, window: androidx.compose.ui.unit.IntSize): IntOffset {
    fun along(at: Int, length: Int, room: Int): Int {
        val from = at.coerceIn(0, maxOf(0, room))
        return when {
            from + length <= room -> from
            from - length >= 0 -> from - length
            else -> maxOf(0, room - length)
        }
    }
    return IntOffset(along(point.x, size.width, window.width), along(point.y, size.height, window.height))
}

/**
 * Where a layout lies in its window, kept by [Modifier.windowPlace] on it, to turn where a pointer lands in the layout
 * into where in the window a right-click's menu opens. Its place in the window is worked out only then: Compose asks
 * Windows for the window's place on the screen to work it out, which Windows answers through its own thread, and
 * rows asking as each moved held the interface.
 */
@Stable
class WindowPlace {
    private var layout: androidx.compose.ui.layout.LayoutCoordinates? = null
    private var origin = androidx.compose.ui.geometry.Offset.Zero

    internal fun moveTo(layout: androidx.compose.ui.layout.LayoutCoordinates) {
        this.layout = layout
    }

    /** The point in the window at [local], a pointer's position in the layout. */
    fun at(local: androidx.compose.ui.geometry.Offset): IntOffset {
        // Where it was last, should it no longer be laid out.
        layout?.takeIf { it.isAttached }?.let { origin = it.positionInWindow() }
        return IntOffset((origin.x + local.x).roundToInt(), (origin.y + local.y).roundToInt())
    }

    /** The point in the window at the layout's middle. */
    fun middle(): IntOffset {
        val size = layout?.size ?: androidx.compose.ui.unit.IntSize.Zero
        return at(androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f))
    }
}

/** Keeps [place] up to date with the layout, to say where it lies in its window; goes just before the pointer input it serves. */
fun Modifier.windowPlace(place: WindowPlace): Modifier = onGloballyPositioned(place::moveTo)

/** At [offset] from its anchor's corner, [alignment] lining the popup up with the anchor, as Compose's own does. */
internal class AtAnchor(private val alignment: Alignment = Alignment.TopStart, private val offset: IntOffset) : androidx.compose.ui.window.PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: androidx.compose.ui.unit.IntRect,
        windowSize: androidx.compose.ui.unit.IntSize,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        popupContentSize: androidx.compose.ui.unit.IntSize,
    ): IntOffset {
        val aligned = alignment.align(androidx.compose.ui.unit.IntSize.Zero, anchorBounds.size, layoutDirection)
        val anchored = alignment.align(popupContentSize, androidx.compose.ui.unit.IntSize.Zero, layoutDirection)
        return IntOffset(
            anchorBounds.left + aligned.x + anchored.x + offset.x,
            anchorBounds.top + aligned.y + anchored.y + offset.y,
        )
    }
}

/**
 * Waits for a mouse button to go down, whichever it is, and returns the event and the pointer that went down.
 * Compose's `awaitFirstDown` waits for the primary button alone, so a right-click never reaches menus behind it.
 */
suspend fun AwaitPointerEventScope.awaitPress(
    requireUnconsumed: Boolean = true,
    pass: PointerEventPass = PointerEventPass.Main,
): Pair<PointerEvent, PointerInputChange> {
    while (true) {
        val event = awaitPointerEvent(pass)
        val down = event.changes.firstOrNull { if (requireUnconsumed) it.changedToDown() else it.changedToDownIgnoreConsumed() }
        if (down != null) return event to down
    }
}

/**
 * A column that scrolls. Where its content runs past its height, it says so at that edge: by a fade with an arrow, or by a
 * scrollbar once it is longer than three heights, as the ditto design has it. [contentModifier] shapes the content, such as its padding.
 */
@Composable
fun ScrollColumn(
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
    state: androidx.compose.foundation.ScrollState = androidx.compose.foundation.rememberScrollState(),
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) = com.isycat.compose.ditto.ScrollColumn(modifier, state) {
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().then(contentModifier), content = content)
}

/**
 * The ditto design's scrollbar for the lazy list [state], along the right edge of the box it is in. A list that may end within
 * three heights fades there instead, which only what holds the list can draw: [com.isycat.compose.ditto.ScrollHints] round it, with
 * no bar of its own, does both.
 */
@Composable
fun androidx.compose.foundation.layout.BoxScope.ListScrollbar(state: androidx.compose.foundation.lazy.LazyListState) =
    com.isycat.compose.ditto.Scrollbar(com.isycat.compose.ditto.scrolled(state), Modifier.align(Alignment.CenterEnd))

/**
 * Whether a text field in one window has the keys. A view that takes a plain key as a shortcut (Space to play) asks
 * here first, so a key typed into a field stays in the field. Each window has its own ([LocalTextFocus], made by the
 * window's [EditorTheme]): a field being typed in one window never takes the text keys of another.
 */
@Stable
class TextFocus {
    /**
     * The fields that have the window's text keys, the one that took them last at the end: a field in a layer over
     * another (quick search's, a menu's) has them while it shows, and the one under it, still being typed in, again
     * once it is gone.
     */
    private val fields = ArrayList<Field>()

    /** A field by its [token], with where it is and how it ends where it ends on a press outside it ([TextInput]'s `onLeave`). */
    private class Field(val token: Any, val leaving: Leaving?, val keep: (() -> Unit)? = null)

    /**
     * Whether a [TextInput] in this window is being typed in, or is about to be: one that takes the keyboard as it
     * shows claims it at once. While it is, the text keys belong to the field, never to the window's shortcuts.
     */
    val typing: Boolean get() = fields.isNotEmpty()

    private var dialogs = 0

    /** Whether a dialog is over the window ([OverWindow]): every key is its, none the window's or a command's. */
    val behindDialog: Boolean get() = dialogs > 0 || over?.any == true

    /** The dialogs drawn over the window outside its theme, as its file picker is; set by the theme. */
    internal var over: DialogsOver? = null

    internal fun dialogOpened() {
        dialogs++
    }

    internal fun dialogClosed() {
        dialogs--
    }

    /**
     * [token]'s field has the window's text keys from now: a [TextInput] as it takes the keyboard, or a view of its own
     * that edits text. [leaves] where it ends on a press outside it.
     */
    fun entered(token: Any, leaves: Leaving? = null) {
        left(token)
        fields += Field(token, leaves)
    }

    /** [token]'s text of the design's own parts has them too, under the others: the field it stands in says how it ends. [keep] has it kept and left. */
    internal fun enteredUnder(token: Any, keep: () -> Unit) {
        left(token)
        fields.add(0, Field(token, null, keep))
    }

    /** [token]'s field gave the text keys up, where it had them. */
    fun left(token: Any) {
        fields.removeAll { it.token === token }
    }

    /**
     * A press at [at], in the window's pixels: one outside a field that ends on such a press ends it, as a name being
     * given ends on a click elsewhere, wherever that lands, even where nothing there takes the keyboard.
     */
    fun pressed(at: androidx.compose.ui.geometry.Offset) {
        val field = fields.lastOrNull()?.leaving ?: return
        if (!field.area().contains(at)) field.end()
    }

    /** A field that ends on a press outside it: [area], where it is in its window, and [end], which takes the keyboard from it. */
    class Leaving(val area: () -> androidx.compose.ui.geometry.Rect, val end: () -> Unit)

    companion object {
        private val shown = ArrayList<TextFocus>()

        /** The window the keys are in: the last one a key was pressed in or that took the keyboard ([keysIn]). */
        private var keys: TextFocus? = null

        /**
         * Whether a field is being typed in, in the window the keys are in: for code that has a key but not its window,
         * as a module's key actions do. Before any key, whether one is in any window.
         */
        val typing: Boolean get() = keys?.typing ?: shown.any { it.typing }

        /** The keys are in [window]'s: each key pressed in a window says so before anything in it sees the key. */
        fun keysIn(window: TextFocus) {
            keys = window
        }

        /**
         * What is typed in any window's fields is kept, and they are left, as by a click elsewhere: before what depends on
         * it, as whether a document closing has work unsaved. A view that edits text of its own keeps the keyboard.
         */
        fun keepTyped() {
            for (window in shown.toList()) window.fields.mapNotNull { it.keep }.forEach { it() }
        }

        internal fun shows(window: TextFocus) {
            shown += window
        }

        internal fun hides(window: TextFocus) {
            shown -= window
            if (keys === window) keys = null
        }
    }
}

/** The dialogs of [OverWindow] drawn over one window from outside its content's theme, which knows nothing of the window's [TextFocus]. */
internal class DialogsOver {
    private var open = 0

    val any: Boolean get() = open > 0

    fun opened() {
        open++
    }

    fun closed() {
        open--
    }
}

/** The dialogs over the window composed here ([DialogsKeepKeys]); null where nothing outside its theme draws any. */
internal val LocalDialogsOver = androidx.compose.runtime.staticCompositionLocalOf<DialogsOver?> { null }

/**
 * [content], one window's, with what is drawn over it: a dialog ([OverWindow]) composed anywhere in it has the window's keys
 * to itself, though it is outside the [EditorTheme] of what it lies over ([TextFocus.behindDialog]), as the window's file
 * picker is.
 */
@Composable
fun DialogsKeepKeys(content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalDialogsOver provides remember { DialogsOver() }, content = content)
}

/**
 * The window's [TextFocus]: its root [EditorTheme] makes one unless what holds the window provides it, as a host's frame
 * does to route the window's keys.
 */
val LocalTextFocus = androidx.compose.runtime.staticCompositionLocalOf<TextFocus?> { null }

/**
 * Tells [TextFocus] of each press in it, before what is under the press sees it, so a field that ends on a press
 * elsewhere ends ([TextInput]'s `onLeave`). [EditorTheme] puts it round every window's interface.
 */
fun Modifier.pressesEndFields(text: TextFocus): Modifier = composed {
    var place by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    onGloballyPositioned { place = it }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type != PointerEventType.Press) continue
                val at = event.changes.firstOrNull()?.position ?: continue
                text.pressed(place?.takeIf { it.isAttached }?.localToWindow(at) ?: at)
            }
        }
    }
}

/** One step of a path or a list's contents, a click away: [current] marks the one shown, which is not a link. */
@Composable
fun Crumb(text: String, current: Boolean, onClick: () -> Unit) {
    val hover = rememberHover()
    Box(
        Modifier.clip(Shape).background(if (hover.hovered && !current) Theme.colors.hover else Color.Transparent)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, enabled = !current, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 3.dp),
    ) {
        Label(text, style = Theme.type.label, color = if (current) Theme.colors.text else Theme.colors.textSecondary)
    }
}
