package toolkit.ui

import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.constrainHeight
import toolkit.text.Languages
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.focusable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.UnplacedAwareModifierNode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.unit.round
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlin.math.abs
import kotlin.math.roundToInt
import toolkit.text.SourceText
import toolkit.text.loc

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

/** A short explanation after a hover pause, with the shortcut if there is one. */
@Composable
fun Tip(text: String?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (text == null) {
        Box(modifier) { content() }
        return
    }
    HoverTip(tip = { TipText(text) }, modifier = modifier, content = content)
}

/**
 * A tip's words, in its box: on one line as far as [TIP_WIDTH], a longer tip broken into lines there; or where [wrap],
 * as wide as the room it is given, as a compiler's long message is where a view draws it in itself.
 */
@Composable
fun TipText(text: String, wrap: Boolean = false) {
    Box(
        Modifier.widthIn(max = if (wrap) Dp.Unspecified else TIP_WIDTH).shadow(6.dp, Shape).background(Theme.colors.panelRaised, Shape)
            .border(1.dp, Theme.colors.borderStrong, Shape).padding(horizontal = 8.dp, vertical = 5.dp),
    ) {
        val style = Theme.type.small.copy(color = Theme.colors.text)
        val signed = remember(text) { signed(text) }
        if (signed == null) BasicText(text, style = style) else BasicText(signed, style = style)
    }
}

/** How wide a tip is at most, its lines then still short enough to read; narrower in a window with less room. */
private val TIP_WIDTH = 480.dp

/**
 * Shows [tip] under the pointer, [offset] from it, once the pointer has rested on [content] for [delayMillis], until
 * it leaves or presses: as Compose's TooltipArea does, but in a [TipWindow] made the tip's size before it shows, so it
 * never lies under the pointer, at any interface size. It goes as well once [content] is no longer placed, as in a
 * document kept composed behind another, which hears nothing of the pointer going (EDITOR-73).
 */
@Composable
fun HoverTip(
    tip: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    delayMillis: Long = 550,
    offset: DpOffset = DpOffset(0.dp, 18.dp),
    /** Whether there is a tip to show now: false shows none, the content staying as it is, as a field's whole text is a tip only while the field cuts it short. */
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val resting = remember { TipRest() }
    Box(
        modifier.then(TipEndsUnplaced(resting)).pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val position = event.changes.firstOrNull()?.position
                    // A pressed pointer keeps sending here wherever it goes, as an asset dragged out and let go over a
                    // view: only where the pointer is over it counts as resting on it.
                    val over = position != null && position.x >= 0 && position.y >= 0 && position.x < size.width && position.y < size.height
                    with(resting) {
                        when (event.type) {
                            PointerEventType.Enter -> if (over) {
                                at = position
                                if (position != pressedAt) pressed = false
                                shown = false
                            }
                            PointerEventType.Move -> when {
                                !over -> {
                                    pressedAt = null
                                    at = null
                                    shown = false
                                }
                                !shown -> at = position
                            }
                            PointerEventType.Exit -> {
                                at = null
                                shown = false
                                if (pressedAt == null) pressed = false
                            }
                            // A press, and the release that ends it, put the tip away until the pointer comes again.
                            PointerEventType.Press, PointerEventType.Release -> {
                                shown = false
                                pressed = true
                                pressedAt = position.takeIf { over }
                                if (!over) at = null
                            }
                        }
                    }
                }
            }
        },
    ) {
        content()
        // It waits only while the pointer rests there: a tip nothing rests on starts nothing as it shows.
        if (enabled && resting.at != null && !resting.pressed) {
            LaunchedEffect(Unit) {
                try {
                    kotlinx.coroutines.delay(delayMillis)
                    resting.shown = true
                    kotlinx.coroutines.awaitCancellation()
                } finally {
                    resting.shown = false
                }
            }
        }
        val pointer = resting.at
        if (enabled && resting.shown && pointer != null) {
            // Where the platform shows it, beside the pointer: on the desktop a window of its own made the tip's size, or
            // a layer of the one window; in a browser, a layer of the page. It goes once the pointer strays from there.
            widgetPlatform.Tip(offset, pointer, onStray = resting::leave, tip)
        }
    }
}

/** The pointer resting on what a [HoverTip] is on. */
@Stable
private class TipRest {
    /** Where the pointer is over it, while it is. */
    var at by mutableStateOf<androidx.compose.ui.geometry.Offset?>(null)

    /** Whether a press put the tip away until the pointer comes again. */
    var pressed by mutableStateOf(false)

    var shown by mutableStateOf(false)

    /** The pointer is no longer over it, though it heard of no exit: its tip goes, and one still waited for never shows. */
    fun leave() {
        shown = false
        at = null
    }

    /**
     * Where it was pressed: a pointer that leaves and comes again there without moving (a popup the press opened came
     * and went over it) has not come again.
     */
    var pressedAt: androidx.compose.ui.geometry.Offset? = null
}

/**
 * Ends [resting]'s tip as the layout it is on stops being placed: from there on it gets no pointer events, so not the
 * exit either, while the tip, a layer over the window, would stay.
 */
private data class TipEndsUnplaced(val resting: TipRest) : ModifierNodeElement<TipEndsUnplacedNode>() {
    override fun create() = TipEndsUnplacedNode(resting)

    override fun update(node: TipEndsUnplacedNode) {
        node.resting = resting
    }
}

private class TipEndsUnplacedNode(var resting: TipRest) : Modifier.Node(), UnplacedAwareModifierNode {
    override fun onUnplaced() = resting.leave()
}

/** A square icon button; [selected] shows it as an active toggle. */
@Composable
fun IconButton(
    icon: ImageVector,
    tooltip: String?,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    tint: Color? = null,
    size: Dp = 26.dp,
    iconSize: Dp = Metrics.iconSize,
    onClick: () -> Unit,
) {
    val hover = rememberHover()
    val colors = Theme.colors
    val background = when {
        selected -> colors.selection
        hover.hovered && enabled -> colors.hover
        else -> Color.Transparent
    }
    // Its icon is drawn by the button's own element, at its middle.
    val painter = iconPainter(icon, iconSize)
    val shown = when {
        !enabled -> colors.textDisabled
        tint != null -> tint
        selected -> colors.accent
        hover.hovered -> colors.text
        else -> colors.textSecondary
    }
    Tip(tooltip, modifier) {
        Box(
            Modifier.size(size).clip(Shape).background(background)
                .hoverable(hover.source)
                .clickable(hover.source, indication = null, enabled = enabled, onClick = onClick)
                .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
                // What it does, for screen readers and tests: its tooltip.
                .let { if (tooltip != null) it.semantics { contentDescription = tooltip } else it }
                .drawBehind {
                    val wide = iconSize.roundToPx().coerceAtMost(this.size.width.toInt())
                    drawIcon(painter, shown, ((this.size.width.toInt() - wide) / 2f).roundToInt(), wide, iconSize.roundToPx().coerceAtMost(this.size.height.toInt()))
                },
        )
    }
}

/**
 * A toolbar button that names what it shows beside its icon, as a setting with two states does: "World" or "Local".
 * [selected] shows it as an active toggle.
 */
@Composable
fun LabelledIconButton(
    icon: ImageVector,
    text: String,
    tooltip: String?,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    trailing: ImageVector? = null,
    /** The widest its text draws, ending in an ellipsis past it; null for as wide as it is. */
    textWidth: Dp? = null,
    onClick: () -> Unit,
) {
    val hover = rememberHover()
    val colors = Theme.colors
    val lit = hover.hovered && enabled
    Tip(tooltip, modifier) {
        Row(
            Modifier.height(24.dp).clip(Shape)
                .background(if (selected) colors.selection else if (lit) colors.hover else Color.Transparent)
                .hoverable(hover.source)
                .clickable(hover.source, indication = null, enabled = enabled, onClick = onClick)
                .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
                .let { if (tooltip != null) it.semantics { contentDescription = tooltip } else it }
                .padding(start = 5.dp, end = if (trailing != null) 3.dp else 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tint = when {
                !enabled -> colors.textDisabled
                selected -> colors.accent
                lit -> colors.text
                else -> colors.textSecondary
            }
            Icon(icon, tint = tint, size = 15.dp)
            Spacer(Modifier.width(5.dp))
            Label(text, if (textWidth != null) Modifier.widthIn(max = textWidth) else Modifier, style = Theme.type.label, color = tint)
            if (trailing != null) {
                Spacer(Modifier.width(2.dp))
                Icon(trailing, tint = tint, size = 12.dp)
            }
        }
    }
}

/** A labelled toolbar button opening a menu of [items], made when it opens so checks show the current state. */
@Composable
fun MenuButton(icon: ImageVector, text: String, tooltip: String?, items: () -> List<MenuItem>) {
    var open by remember { mutableStateOf(false) }
    Box {
        LabelledIconButton(icon, text, tooltip, selected = open, trailing = Icons.ChevronDown) { open = true }
        if (open) PopupMenu(items(), onDismiss = { open = false }, below = true)
    }
}

/**
 * The + on a list's heading that adds to that list, opening a menu of what can be added ([items], made as it opens).
 * Every editor's lists add this one way (docs/ux-standards.md I5, W7): an icon on the heading, its words in [tooltip].
 */
@Composable
fun AddMenu(tooltip: String, modifier: Modifier = Modifier, items: () -> List<MenuItem>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(Icons.Plus, tooltip, modifier, selected = open) { open = true }
        if (open) PopupMenu(items(), onDismiss = { open = false }, below = true)
    }
}

/** A text button; [primary] is the one action a dialog suggests. */
@Composable
fun Button(text: String, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true, icon: ImageVector? = null, onClick: () -> Unit) {
    val hover = rememberHover()
    val colors = Theme.colors
    val background = when {
        !enabled -> colors.panelRaised
        primary -> if (hover.hovered) colors.accent else colors.accentStrong
        hover.hovered -> colors.pressed
        else -> colors.panelRaised
    }
    Row(
        modifier.height(28.dp).clip(Shape).background(background)
            .border(1.dp, if (primary && enabled) Color.Transparent else colors.border, Shape)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, enabled = enabled, onClick = onClick)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        val content = when {
            !enabled -> colors.textDisabled
            primary -> Color(0xFF0E1320)
            else -> colors.text
        }
        if (icon != null) {
            Icon(icon, tint = content, size = 14.dp)
            Spacer(Modifier.width(6.dp))
        }
        Label(text, style = Theme.type.label, color = content)
    }
}

/**
 * Whether fields that take no press until they have the keyboard are drawn as their text until it comes ([TextInput]):
 * false only where a test sets the text field's own drawing beside it, to compare them.
 */
internal val LocalFieldsDrawnUntilFocused = androidx.compose.runtime.staticCompositionLocalOf { true }

/**
 * A one-line text field that edits a draft and commits it on Enter or when focus leaves; Escape restores the
 * value. [live] commits on every keystroke instead, for fields such as names where typing should show at once.
 *
 * Text longer than the field ends in an ellipsis while the field does not have the keyboard, never cut off mid-letter
 * at its edge, and the pointer resting on it then shows all of it; with the keyboard the field shows its text round
 * the caret, as any field being typed in does.
 */
@Composable
fun TextInput(
    value: String,
    onCommit: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    live: Boolean = false,
    style: TextStyle = Theme.type.body,
    focusRequester: FocusRequester? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    /**
     * A control inside it at its right end, after [trailing], as a seed's die: laid over the field beside its text, not
     * in it, so pressing it is the control's alone and never gives the field the keyboard.
     */
    control: (@Composable () -> Unit)? = null,
    /** How much of the field, from the left, is tinted behind the text, as a slider fills; null for none. */
    fill: Float? = null,
    onEscape: (() -> Unit)? = null,
    /** What of its text is selected as it shows, to type over, as a name being given is; null for the field as it comes. */
    selection: androidx.compose.ui.text.TextRange? = null,
    /** Names in its text that lead somewhere, drawn as links ([TextLinks]); null for none. */
    links: TextLinks? = null,
    /**
     * Colours its text as code is coloured: each span of a text, `[start, end, colour]` with the colour as ARGB, the
     * rest plain; null for none. It colours what is typed as it is typed.
     */
    coloured: ((String) -> IntArray)? = null,
    /** Whether taking the keyboard selects all it holds, to type over, as a value's field does; a click there selects too. */
    selectOnFocus: Boolean = false,
    /** Whether its text is a secret, as a password is: shown as dots, never in the clear. */
    secret: Boolean = false,
    /**
     * Where given, the field is one typed in once and then done with, as a name being given in a list is: it ends,
     * what was typed committed where it changed, on Enter, as the keyboard leaves it, or on a press anywhere outside it
     * ([pressesEndFields]), and then this runs, changed or not.
     */
    onLeave: (() -> Unit)? = null,
    /**
     * For a field whose text has no spaces (a number, a name): a space typed into it is not taken, and this is called
     * instead, so the key is whatever is round the field's to use. It hears the space however it is typed, as a key or
     * through a browser's or a phone's keyboard, which sends text and no key.
     */
    onSpace: (() -> Unit)? = null,
    /**
     * Whether it takes the keyboard as it shows, as a name being given does. The text keys (Ctrl+A, Ctrl+C...) are its
     * from then on, even pressed before the keyboard reaches it: they never fall through to the editor's commands.
     */
    autoFocus: Boolean = false,
    /** Hears the text as it is typed (every change of it, not only its commit), for a field that previews what is typed. */
    onDraft: ((String) -> Unit)? = null,
    /** Where given, how wide it is from the room its [control] takes (nought for none), as a value's box is sized to its value. */
    width: ((androidx.compose.ui.unit.Dp) -> androidx.compose.ui.unit.Dp)? = null,
    /** Where given, the hover it shows, for a field whose surroundings are its too, as a value's room is; its own otherwise. */
    hover: Hover? = null,
) = forSubject {
    Field(
        value = value, onCommit = onCommit, modifier = modifier, placeholder = placeholder, live = live, style = style, focusRequester = focusRequester, leading = leading, trailing = trailing, control = control, fill = fill, onEscape = onEscape, selection = selection, links = links, coloured = coloured, selectOnFocus = selectOnFocus, secret = secret, onLeave = onLeave, onSpace = onSpace, autoFocus = autoFocus, onDraft = onDraft, width = width, hover = hover,
        takesNoPress = false, unit = null,
    )
}

/**
 * A field that waits for the keyboard, as one element: its box, its [text] at its right end and its [unit] after it,
 * drawn exactly as [Field] lays the text field out with them, with none of the text field's rows, boxes and words
 * composed. It takes the keyboard as the text field would ([requester], Tab) and says so ([onFocused]), for the text
 * field to stand in its place. Text longer than its room ends in an ellipsis, and is said whole to a pointer resting there.
 */
@Composable
private fun DrawnField(
    text: String, unit: String?, fill: Float?, style: TextStyle, hover: Hover, modifier: Modifier, requester: FocusRequester, onFocused: () -> Unit,
) {
    val colors = Theme.colors
    val lines = fieldWords()
    val written = style.copy(color = colors.text)
    val unitStyle = Theme.type.small.copy(color = colors.textMuted)
    val wide = lines.line(text, written).size.width
    /**
     * Within a field [width] pixels wide: its unit laid out, if it has one, and the room left for its text. One too narrow
     * for both gives its unit the room, as a row does, and has none for its text.
     */
    fun Density.room(width: Int, laid: (TextLayoutResult, start: Int) -> Unit = { _, _ -> }): Int {
        val content = (width - 2 * FIELD_PADDING.roundToPx()).coerceAtLeast(0)
        if (unit == null) return content
        val gap = FIELD_GAP.roundToPx().coerceAtMost(content)
        // As wide as it is, so one layout serves fields of every width; within its room only where it is wider.
        val units = lines.layout(unit, unitStyle, Constraints.Infinity).takeIf { it.size.width <= content - gap } ?: lines.layout(unit, unitStyle, content - gap)
        return (content - gap - units.size.width).coerceAtLeast(0).also { laid(units, it + gap) }
    }
    // Known once it is laid out: a field cut short is then composed again under its tip, as few are.
    var cut by remember { mutableStateOf(false) }
    val box = Modifier.height(Metrics.fieldHeight).hoverable(hover.source)
        .focusRequester(requester)
        .onFocusChanged { if (it.isFocused) onFocused() }
        .focusable()
        .layout { measurable, constraints ->
            val placed = measurable.measure(constraints)
            cut = wide > room(placed.width)
            layout(placed.width, placed.height) { placed.place(0, 0) }
        }
        .semantics { this[androidx.compose.ui.semantics.SemanticsProperties.Text] = listOfNotNull(androidx.compose.ui.text.AnnotatedString(text), unit?.let { androidx.compose.ui.text.AnnotatedString(it) }) }
        .clip(Shape)
        .background(if (hover.hovered) colors.fieldHover else colors.field)
        .filled(fill, colors)
        .border(1.dp, colors.border, Shape)
        .drawBehind {
            // Each as a row centres it on the field's height, the text against the unit at the field's far end.
            val left = FIELD_PADDING.roundToPx()
            val room = room(size.width.toInt()) { units, start -> drawWords(units, left + start, label = true) }
            // With no room at all it draws nothing, never over its unit or its edge.
            if (room == 0) return@drawBehind
            if (wide > room) drawWords(lines.line(text, written, room), left)
            else lines.line(text, written).let { drawWords(it, left + room - it.size.width) }
        }
    if (cut) {
        HoverTip(tip = { TipText(text) }, modifier = modifier) { Box(Modifier.fillMaxWidth().then(box).testTag("cut short")) }
    } else {
        Box(modifier.then(box))
    }
}

/** A field's padding at each side of what it holds, and the gap before what follows its text. */
private val FIELD_PADDING = 6.dp
private val FIELD_GAP = 4.dp

/**
 * Draws [laid] words [start] pixels from the side the language starts at, at the middle of this element's height: as a
 * row places a text element there, which shows what of it fits where the element is shorter than its words. Those a [label]
 * would write are cut only as a label cuts them ([drawLabel]).
 */
private fun DrawScope.drawWords(laid: TextLayoutResult, start: Int, label: Boolean = false) {
    val left = fromStart(start, laid.size.width)
    val tall = laid.size.height.coerceAtMost(size.height.toInt())
    val top = ((size.height.toInt() - tall) / 2f).roundToInt()
    if (label) {
        translate(left.toFloat(), top.toFloat()) { drawLabel(laid, Size(laid.size.width.toFloat(), tall.toFloat())) }
        return
    }
    // Words that do not fit what they were laid out in are cut to it, as a text element cuts its own.
    if (tall == laid.size.height && !laid.hasVisualOverflow) drawText(laid, topLeft = androidx.compose.ui.geometry.Offset(left.toFloat(), top.toFloat()))
    else clipRect(left.toFloat(), top.toFloat(), (left + laid.size.width).toFloat(), (top + tall).toFloat()) { drawText(laid, topLeft = androidx.compose.ui.geometry.Offset(left.toFloat(), top.toFloat())) }
}

/** Where something [wide] pixels across is drawn that stands [start] pixels from the side the language starts at. */
internal fun DrawScope.fromStart(start: Int, wide: Int): Int = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width.toInt() - start - wide else start

/** A slider's [fill] behind a field: the part of its range its value has reached, and a rail under it. */
private fun Modifier.filled(fill: Float?, colors: EditorColors): Modifier = if (fill == null) this else drawBehind {
    val filled = size.width * fill.coerceIn(0f, 1f)
    val rail = 2.dp.toPx()
    drawRect(colors.text.copy(alpha = 0.075f), size = Size(filled, size.height))
    drawRect(colors.text.copy(alpha = 0.08f), topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - rail), size = Size(size.width, rail))
    drawRect(colors.textSecondary.copy(alpha = 0.7f), topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - rail), size = Size(filled, rail))
}

/**
 * A [TextInput], or a number's field ([NumberField]): one that [takesNoPress] of its own until it has the keyboard (a
 * press on a number is a click or a scrub, never the caret's), with its [unit] after its text, greyed.
 */
@Composable
private fun Field(
    value: String,
    onCommit: (String) -> Unit,
    modifier: Modifier,
    placeholder: String,
    live: Boolean,
    style: TextStyle,
    focusRequester: FocusRequester?,
    leading: (@Composable () -> Unit)?,
    trailing: (@Composable () -> Unit)?,
    control: (@Composable () -> Unit)?,
    fill: Float?,
    onEscape: (() -> Unit)?,
    selection: androidx.compose.ui.text.TextRange?,
    links: TextLinks?,
    coloured: ((String) -> IntArray)?,
    selectOnFocus: Boolean,
    secret: Boolean,
    onLeave: (() -> Unit)?,
    onSpace: (() -> Unit)?,
    autoFocus: Boolean,
    onDraft: ((String) -> Unit)?,
    width: ((androidx.compose.ui.unit.Dp) -> androidx.compose.ui.unit.Dp)?,
    hover: Hover?,
    takesNoPress: Boolean,
    unit: String?,
) {
    require(!secret || links == null && selection == null && !selectOnFocus) { "a secret field is a plain one" }
    // A field that takes no press of its own until it has the keyboard is drawn as its text until the keyboard comes,
    // the text field made only then: an inspector of many numbers composes a text field for none of them as it shows
    // (PERF-35).
    val drawnUntilFocused = takesNoPress && selectOnFocus && links == null && selection == null && LocalFieldsDrawnUntilFocused.current
    var engaged by remember { mutableStateOf(!drawnUntilFocused) }
    // With nothing in it but its text and unit, it is one element until then, which nothing of the text field is made for.
    if (drawnUntilFocused && !engaged && control == null && leading == null && trailing == null && coloured == null && placeholder.isEmpty() && !autoFocus) {
        DrawnField(
            value, unit, fill, style, hover ?: rememberHover(), if (width != null) modifier.width(width(0.dp)) else modifier,
            focusRequester ?: remember { FocusRequester() },
        ) { engaged = true }
        return
    }
    // What stands after its text: its unit, where it has one.
    require(trailing == null || unit == null) { "a field's unit stands where its trailing content would" }
    val after = trailing ?: unit?.let { { Label(it, style = Theme.type.small, color = Theme.colors.textMuted) } }
    /** Whether [next] is [before] with a space typed into a field that takes none: the space is handed on, not taken. */
    fun spaced(before: String, next: String): Boolean {
        if (onSpace == null || ' ' in before || ' ' !in next) return false
        onSpace()
        return true
    }
    var draft by remember(value) { mutableStateOf(value) }
    // The text with its selection, where it shows with some of it selected.
    var picked by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(value, selection ?: androidx.compose.ui.text.TextRange(value.length))) }
    // Selected anew only where the value is another than the field's own text: what a live field commits comes back as its
    // value at every letter, and its caret stays where the typing left it.
    remember(value) {
        if (picked.text != value) picked = androidx.compose.ui.text.input.TextFieldValue(value, selection ?: androidx.compose.ui.text.TextRange(value.length))
    }
    var focused by remember { mutableStateOf(false) }
    val typing = remember { Any() }
    val textFocus = checkNotNull(LocalTextFocus.current) { "a text field is drawn within an EditorTheme" }
    DisposableEffect(typing, textFocus) { onDispose { textFocus.left(typing) } }
    val colors = Theme.colors
    // A slider's fill is the text's grey, faint, and its rail along the bottom shows even at nought: blue means
    // focus and selection, never an amount.
    val ownHover = rememberHover()
    val hover = hover ?: ownHover
    val commit = rememberUpdatedState(onCommit)
    val leave = rememberUpdatedState(onLeave)
    // A field that ends on a press outside it: where it is in its window, and its window's keyboard to give up.
    var area by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val leaving = remember { TextFocus.Leaving({ area }) { focusManager.clearFocus() } }
    val ownFocus = if (autoFocus && focusRequester == null) remember { FocusRequester() } else null
    val ownRequester = if (drawnUntilFocused && focusRequester == null && ownFocus == null) remember { FocusRequester() } else null
    val requester = focusRequester ?: ownFocus ?: ownRequester
    if (autoFocus) {
        // Typed in from the moment it shows: the text keys are claimed now, not once the keyboard arrives a frame or
        // more later (after a menu closes and hands the keyboard back), so a quick Ctrl+A selects the name, never the world.
        DisposableEffect(typing) {
            textFocus.entered(typing, leaving.takeIf { leave.value != null })
            onDispose {}
        }
        LaunchedEffect(typing) { (focusRequester ?: ownFocus)!!.requestFocus() }
    }
    // Links: the one under the pointer while Ctrl is held, which a click goes to.
    var layout by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    var textLeft by remember { mutableStateOf(0f) }
    var fieldLeft by remember { mutableStateOf(0f) }
    var lit by remember { mutableStateOf<TextLink?>(null) }
    val linked = links?.let { remember(draft, it) { it.find(draft) } }.orEmpty()
    fun linkAt(offset: Int): TextLink? = linked.firstOrNull { offset in it.range.first..it.range.last + 1 }
    val linkInput = if (links == null) Modifier else Modifier
        .onGloballyPositioned { fieldLeft = it.positionInWindow().x }
        .pointerInput(links) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val ctrl = event.keyboardModifiers.isCtrlPressed
                    val at = event.changes.first().position
                    lit = layout?.takeIf { ctrl && event.type != PointerEventType.Exit }?.let { laid ->
                        linkAt(laid.getOffsetForPosition(androidx.compose.ui.geometry.Offset(at.x - (textLeft - fieldLeft), laid.size.height / 2f)))
                    }
                    // A Ctrl+press on a link goes to it, whether or not it moves the caret.
                    if (event.type == PointerEventType.Press && ctrl) lit?.let { links.go(it.name) }
                }
            }
        }
        .pointerHoverIcon(if (lit != null) PointerIcon.Hand else PointerIcon.Text, overrideDescendants = true)
    // With links, the field stands in a box of its own that its Go button shows above, which takes the field's modifier.
    // Selecting all as it takes the keyboard: a press that gave it the keyboard puts the caret down after, which is
    // passed over once, until the press ends.
    var pressing by remember { mutableStateOf(false) }
    var keepSelected by remember { mutableStateOf(false) }
    val pressWatch = if (!selectOnFocus) Modifier else Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                // Seen before the field takes the keyboard, and let go of only after the field has put its caret down.
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Press) pressing = true
            }
        }
    }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                if (event.type == PointerEventType.Release) {
                    pressing = false
                    keepSelected = false
                }
            }
        }
    }
    val sized = if (width != null && control == null) modifier.width(width(0.dp)) else modifier
    val fieldModifier = (if (links != null || control != null) Modifier.fillMaxWidth() else sized)
            .height(Metrics.fieldHeight)
            .then(linkInput)
            .then(pressWatch)
            .hoverable(hover.source)
            .let { m -> requester?.let { m.focusRequester(it) } ?: m }
            .let { if (onLeave != null) it.onGloballyPositioned { at -> area = at.boundsInWindow() } else it }
            .onFocusChanged {
                if (focused && !it.isFocused && draft != value && !live) commit.value(draft)
                if (focused && !it.isFocused) leave.value?.invoke()
                if (drawnUntilFocused && focused && !it.isFocused) engaged = false
                if (selectOnFocus && !focused && it.isFocused) {
                    picked = picked.copy(selection = androidx.compose.ui.text.TextRange(0, picked.text.length))
                    keepSelected = pressing
                }
                if (!it.isFocused) {
                    pressing = false
                    keepSelected = false
                }
                focused = it.isFocused
                if (it.isFocused) textFocus.entered(typing, leaving.takeIf { leave.value != null }) else textFocus.left(typing)
            }
            .onPreviewKeyEvent { event ->
                // Ctrl+Enter on a link goes to it.
                if (links != null && event.type == KeyEventType.KeyDown && event.key == Key.Enter && event.isCtrlPressed) {
                    return@onPreviewKeyEvent linkAt(picked.selection.start)?.let { links.go(it.name) } == true
                }
                if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                    if (draft != value) {
                        draft = value
                        picked = androidx.compose.ui.text.input.TextFieldValue(value, androidx.compose.ui.text.TextRange(value.length))
                        true
                    } else {
                        onEscape?.invoke()
                        onEscape != null
                    }
                } else {
                    false
                }
            }
    val textStyle = style.copy(color = colors.text)
    val transformation = when {
        links != null -> remember(linked, lit, colors.accent) { LinkStyles(linked, colors.accent, lit?.range) }
        secret -> androidx.compose.ui.text.input.PasswordVisualTransformation()
        coloured != null -> remember(coloured) { CodeColours(coloured) }
        else -> androidx.compose.ui.text.input.VisualTransformation.None
    }
    // Whether the text is wider than the room the field has for it, while the field is not being typed in.
    var room by remember { mutableIntStateOf(0) }
    val lines = fieldWords()
    val written = remember(draft, transformation) { transformation.filter(androidx.compose.ui.text.AnnotatedString(draft)).text }
    val wide = rememberUpdatedState(remember(written, textStyle, lines) { lines.line(written, textStyle).size.width })
    // Read as one answer: the field is composed again as it changes, not as the room it is first given is known.
    val cut by remember { derivedStateOf { !focused && room > 0 && wide.value > room } }
    // The field's look round its text, keeping [reserve] free at its right end for the control laid over it.
    fun decoration(reserve: androidx.compose.ui.unit.Dp): @Composable (@Composable () -> Unit) -> Unit = { inner ->
            Row(
                Modifier.fillMaxWidth().fillMaxHeight().clip(Shape)
                    .background(if (hover.hovered || focused) colors.fieldHover else colors.field)
                    .filled(fill, colors)
                    .border(1.dp, if (focused) colors.focus else colors.border, Shape)
                    .padding(horizontal = FIELD_PADDING),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (leading != null) {
                    leading()
                    Spacer(Modifier.width(5.dp))
                }
                // Its whole text, where it is cut short, on resting the pointer there; a secret is never shown.
                HoverTip(
                    tip = { TipText(draft) },
                    modifier = Modifier.weight(1f).onSizeChanged { room = it.width }
                        .let { box -> if (links == null) box else box.onGloballyPositioned { textLeft = it.positionInWindow().x } },
                    enabled = cut && !secret,
                ) {
                    if (draft.isEmpty() && placeholder.isNotEmpty()) Label(placeholder, style = style, color = colors.textMuted)
                    // Cut short, the field's own text steps aside for the same text ending in an ellipsis, drawn as it is styled.
                    val atEnd = style.textAlign == androidx.compose.ui.text.style.TextAlign.End
                    // Read here, not in the layer's block: derived state read there has the block of a layer round it run
                    // within it, and this one then takes on that layer's offset, its text drawn elsewhere.
                    val hidden = cut
                    Box(Modifier.graphicsLayer { alpha = if (hidden) 0f else 1f }.let { if (atEnd) it.fillMaxWidth() else it }, contentAlignment = if (atEnd) Alignment.CenterEnd else Alignment.TopStart) { inner() }
                    if (cut) SharedText(SharedWords.OfField(written, textStyle, lines, ellipsis = true), Modifier.testTag("cut short"))
                }
                if (after != null) {
                    Spacer(Modifier.width(FIELD_GAP))
                    after()
                }
                if (reserve > 0.dp) Spacer(Modifier.width(reserve))
            }
    }
    val keyboardActions = KeyboardActions(onDone = {
        // One done with gives up the keyboard, which commits what was typed and ends it, as leaving does.
        if (leave.value != null) focusManager.clearFocus() else if (draft != value) commit.value(draft)
    })
    // Drawn as its text, the keyboard's way in kept: it takes the keyboard as the text field would (a click on a number,
    // Tab) and, as it comes, the text field stands in its place and takes it on.
    if (drawnUntilFocused) LaunchedEffect(engaged) { if (engaged) requester!!.requestFocus() }
    val field: @Composable (androidx.compose.ui.unit.Dp) -> Unit = { reserve ->
        if (!engaged) {
            Box(
                (if (control != null) Modifier.fillMaxWidth() else sized).height(Metrics.fieldHeight).hoverable(hover.source)
                    .focusRequester(requester!!)
                    .onFocusChanged { if (it.isFocused) engaged = true }
                    .focusable(),
            ) {
                decoration(reserve)({ SharedText(SharedWords.OfField(written, textStyle, lines, ellipsis = false), Modifier) })
            }
        } else if (links != null) {
            Box(if (control != null) Modifier.fillMaxWidth() else sized) {
                BasicTextField(
                    value = picked,
                    onValueChange = {
                        if (spaced(picked.text, it.text)) return@BasicTextField
                        // The caret the press that gave it the keyboard puts down does not undo selecting all; a drag
                        // selecting some of it does.
                        if (keepSelected && it.text == picked.text) {
                            if (it.selection.collapsed) return@BasicTextField
                            keepSelected = false
                        }
                        picked = it
                        draft = it.text
                        onDraft?.invoke(it.text)
                        if (live) commit.value(it.text)
                    },
                    singleLine = true, textStyle = textStyle, cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = keyboardActions,
                    modifier = fieldModifier, decorationBox = decoration(reserve), visualTransformation = transformation,
                    onTextLayout = { layout = it },
                )
                // A link's name selected whole: a small Go beside the field goes to it, never taking the keyboard.
                val chosen = picked.selection.takeIf { focused && !it.collapsed }?.let { range ->
                    linked.firstOrNull { it.range.first == range.min && it.range.last + 1 == range.max }
                }
                if (chosen != null) GoTo(chosen.name) { links.go(chosen.name) }
            }
        } else if (selection != null || selectOnFocus) {
            BasicTextField(
                value = picked,
                onValueChange = {
                    if (spaced(picked.text, it.text)) return@BasicTextField
                    if (keepSelected && it.text == picked.text) {
                        if (it.selection.collapsed) return@BasicTextField
                        keepSelected = false
                    }
                    picked = it
                    draft = it.text
                    onDraft?.invoke(it.text)
                    if (live) commit.value(it.text)
                },
                singleLine = true, textStyle = textStyle, cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = keyboardActions,
                modifier = fieldModifier, decorationBox = decoration(reserve),
            )
        } else {
            BasicTextField(
                value = draft,
                onValueChange = {
                    if (spaced(draft, it)) return@BasicTextField
                    draft = it
                    onDraft?.invoke(it)
                    if (live) commit.value(it)
                },
                singleLine = true, textStyle = textStyle, cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, keyboardType = if (secret) androidx.compose.ui.text.input.KeyboardType.Password else androidx.compose.ui.text.input.KeyboardType.Text),
                keyboardActions = keyboardActions, modifier = fieldModifier, decorationBox = decoration(reserve),
                visualTransformation = transformation,
            )
        }
    }
    if (control == null) {
        field(0.dp)
    } else {
        // The control measured first, the field then keeping room for it at its right end, the control laid over that room.
        androidx.compose.ui.layout.SubcomposeLayout(modifier) { constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val placed = subcompose("control", control).map { it.measure(loose) }
            val wide = placed.maxOfOrNull { it.width } ?: 0
            val end = 6.dp.roundToPx()
            val room = (wide + 4.dp.roundToPx()).toDp()
            val fixed = width?.let { it(room).roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth) }
            val body = subcompose("field") { field(room) }.map { it.measure(if (fixed == null) constraints else constraints.copy(minWidth = fixed, maxWidth = fixed)) }
            val width = body.maxOfOrNull { it.width } ?: constraints.minWidth
            val height = body.maxOfOrNull { it.height } ?: constraints.minHeight
            layout(width, height) {
                body.forEach { it.place(0, 0) }
                placed.forEach { it.place(width - end - it.width, (height - it.height) / 2) }
            }
        }
    }
}

/**
 * Names in a field's text that lead somewhere, as a parameter's name in maths leads to the parameter, in the manner of
 * dittoCAD's value boxes: each is drawn as a link; with Ctrl held, the one under the pointer lights and a click goes to
 * it; Ctrl+Enter goes to the one the caret is in; one selected whole shows a small "Go to" beside the field. [find]
 * gives the names in a text, where they stand; [go] goes to one, true where it did.
 */
class TextLinks(val find: (String) -> List<TextLink>, val go: (String) -> Boolean) {
    companion object {
        /**
         * Links to [names] wherever maths names one: in single quotes (`'leaf size'`), or as a plain word where [bare]
         * says the name is written so, and not where the word reads as something else, as `height` reads as where a
         * part stands; [go] goes to one.
         */
        fun toNames(names: Collection<String>, bare: (String) -> Boolean = { true }, go: (String) -> Boolean): TextLinks {
            val set = names.toSet()
            return TextLinks({ text ->
                NAME.findAll(text).mapNotNull { match ->
                    val quoted = match.value.startsWith("'")
                    val name = if (quoted) match.value.substring(1, match.value.length - 1) else match.value
                    if (name in set && (quoted || bare(name))) TextLink(match.range, name) else null
                }.toList()
            }, go)
        }

        private val NAME = Regex("""'[^']*'|[A-Za-z_][A-Za-z0-9_]*""")
    }
}

/** A name at [range] of a field's text, leading to [name]. */
data class TextLink(val range: IntRange, val name: String)

/** A text coloured as code is, by [spans] of it: `[start, end, colour]` triples, the colour as ARGB. */
private class CodeColours(val spans: (String) -> IntArray) : androidx.compose.ui.text.input.VisualTransformation {
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): androidx.compose.ui.text.input.TransformedText {
        val found = spans(text.text)
        val styled = androidx.compose.ui.text.buildAnnotatedString {
            append(text)
            var i = 0
            while (i + 2 < found.size) {
                val start = found[i].coerceIn(0, text.length)
                val end = found[i + 1].coerceIn(start, text.length)
                if (end > start) addStyle(androidx.compose.ui.text.SpanStyle(color = Color(found[i + 2])), start, end)
                i += 3
            }
        }
        return androidx.compose.ui.text.input.TransformedText(styled, androidx.compose.ui.text.input.OffsetMapping.Identity)
    }

    override fun equals(other: Any?): Boolean = other is CodeColours && other.spans === spans
    override fun hashCode(): Int = spans.hashCode()
}

/** A text's [links] underlined in [colour], and the one at [lit] lit behind, as Ctrl over it shows. */
private data class LinkStyles(val links: List<TextLink>, val colour: Color, val lit: IntRange?) : androidx.compose.ui.text.input.VisualTransformation {
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): androidx.compose.ui.text.input.TransformedText {
        val styled = androidx.compose.ui.text.AnnotatedString.Builder(text).apply {
            for (link in links) if (link.range.last < text.length) {
                addStyle(androidx.compose.ui.text.SpanStyle(color = colour, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline), link.range.first, link.range.last + 1)
            }
            lit?.takeIf { it.last < text.length }?.let { addStyle(androidx.compose.ui.text.SpanStyle(background = colour.copy(alpha = LIT_LINK)), it.first, it.last + 1) }
        }.toAnnotatedString()
        return androidx.compose.ui.text.input.TransformedText(styled, androidx.compose.ui.text.input.OffsetMapping.Identity)
    }
}

/** A small button above the end of a field that goes to link [name]; it never takes the keyboard. */
@Composable
private fun GoTo(name: String, go: () -> Unit) {
    Popup(alignment = Alignment.TopEnd, offset = IntOffset(0, -(Metrics.fieldHeight.value * 1.1f).roundToInt()), properties = PopupProperties(focusable = false)) {
        Box(
            Modifier.shadow(4.dp, Shape).clip(Shape).background(Theme.colors.accent).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = go)
                .padding(horizontal = 8.dp, vertical = 3.dp),
        ) {
            Label("Go to {name}".loc("name" to name), style = Theme.type.small, color = Theme.colors.window)
        }
    }
}

/** How strongly a link under the pointer lights while Ctrl is held, as dittoCAD's. */
private const val LIT_LINK = 0.22f

/** A search box; Escape clears it, then hands Escape on through [onEscape] when it is already empty. */
@Composable
fun SearchField(
    query: String,
    onQuery: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search",
    focusRequester: FocusRequester? = null,
    onEscape: (() -> Unit)? = null,
    /** Drawn larger, as quick search's own field is. */
    large: Boolean = false,
    /** Whether it takes the keyboard as it shows, as a picker's search does ([TextInput]'s `autoFocus`). */
    autoFocus: Boolean = false,
) {
    TextInput(
        value = query,
        onCommit = onQuery,
        modifier = modifier.onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown && event.key == Key.Escape && query.isNotEmpty()) {
                onQuery("")
                true
            } else {
                false
            }
        },
        placeholder = placeholder,
        live = true,
        style = if (large) Theme.type.body.copy(fontSize = 14.sp, lineHeight = 18.sp) else Theme.type.body,
        focusRequester = focusRequester,
        leading = { Icon(Icons.Search, size = if (large) 15.dp else 13.dp, tint = Theme.colors.textMuted) },
        onEscape = onEscape,
        autoFocus = autoFocus,
    )
}

/**
 * A new seed for [current] to roll to: a whole number in [range], never [current] itself where the range holds
 * another, so every roll changes what the seed grows.
 */
fun rollSeed(current: Int, range: IntRange = 0..Int.MAX_VALUE, random: kotlin.random.Random = kotlin.random.Random.Default): Int {
    if (range.first >= range.last) return range.first
    while (true) {
        val next = random.nextInt(range.first, if (range.last == Int.MAX_VALUE) Int.MAX_VALUE else range.last + 1)
        if (next != current) return next
    }
}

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

/** A seed's die, inside its field at the right end: a click rolls a new one, from [rollSeed]. */
@Composable
fun DiceButton(onRoll: () -> Unit, modifier: Modifier = Modifier, size: Dp = 26.dp, iconSize: Dp = Metrics.iconSize) {
    IconButton(Icons.Dice, "Roll a new seed".loc, modifier.testTag("roll seed").focusProperties { canFocus = false }, size = size, iconSize = iconSize, onClick = onRoll)
}

/**
 * A seed: the whole number random parts draw from, typed or scrubbed as a [NumberField] is, with a die inside it at its
 * right end that rolls a new one in [range]. [onChange] gets each new seed; a scrub begins with [onScrubStart] and ends
 * with [onScrubEnd], so it undoes in one step.
 */
@Composable
fun SeedField(
    value: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    range: IntRange = 0..Int.MAX_VALUE,
    onScrubStart: (() -> Unit)? = null,
    onScrubEnd: (() -> Unit)? = null,
) {
    val current = rememberUpdatedState(value)
    NumberField(
        value.toDouble(), { onChange(it.toInt()) }, modifier, step = 1.0, integer = true, range = range.first.toDouble()..range.last.toDouble(),
        onScrubStart = onScrubStart, onScrubEnd = onScrubEnd,
        trailing = { DiceButton({ onChange(rollSeed(current.value, range)) }, size = 20.dp, iconSize = 12.dp) },
    )
}

/** The least and most a number's box is wide, sized to its value between them (V10). */
val NUMBER_LEAST = 56.dp
val NUMBER_MOST = 168.dp

/** What a number's box holds round its text: its padding and border on both sides, and a caret's room. */
private val NUMBER_FRAME = 18.dp

/**
 * How far sideways a press on a number moves and is still a click: past it, it scrubs (EDITOR-24). A mouse is held still
 * as it clicks, but for a pixel or two; a pen's tip slides a little as it taps, though less than a finger rolls.
 */
private val MOUSE_CLICK_SLOP = 3.dp
private val PEN_TAP_SLOP = 8.dp

private fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.scrubSlop(type: androidx.compose.ui.input.pointer.PointerType): Float = when (type) {
    androidx.compose.ui.input.pointer.PointerType.Mouse -> MOUSE_CLICK_SLOP.toPx()
    androidx.compose.ui.input.pointer.PointerType.Stylus, androidx.compose.ui.input.pointer.PointerType.Eraser -> PEN_TAP_SLOP.toPx()
    else -> viewConfiguration.touchSlop
}

/** How long a number typed waits for another key before it is previewed. */
const val PREVIEW_DELAY_MS = 300L

/**
 * A number field: click it and type a value, or drag sideways anywhere on it to scrub. [onChange] gets each new
 * value with whether it is the last of a drag, so a whole scrub undoes in one step; [onScrubStart] begins it. A
 * [unit] follows the number, greyed; a [fill] tints the field from the left, as a slider shows where it stands.
 * Only a click gives it the keyboard: dragged, it neither takes the keyboard nor selects its number, so the keys go
 * on to whatever had them. Enter, or a press anywhere else, sets what was typed and gives the keyboard up again.
 */
@Composable
fun NumberField(
    value: Double,
    onChange: (Double) -> Unit,
    modifier: Modifier = Modifier,
    step: Double = 0.1,
    range: ClosedFloatingPointRange<Double>? = null,
    integer: Boolean = false,
    accent: Color? = null,
    unit: String? = null,
    fill: Float? = null,
    /** The most decimal places it shows; typing keeps as many as are typed. */
    decimals: Int = 4,
    /**
     * Where both are given (a host that undoes a scrub whole), a number typed is previewed as it is typed, after
     * [PREVIEW_DELAY_MS] without a key so a half-typed number never rebuilds what it sets: Enter or leaving keeps it, Escape
     * puts the first value back, as one step (ux-standards V6). Text that is no number previews nothing, and a blank is no value.
     */
    onScrubStart: (() -> Unit)? = null,
    onScrubEnd: (() -> Unit)? = null,
    /** What typed text that is no number sets, as maths or a parameter's name where it may be one; false where it does not read. */
    onText: ((String) -> Boolean)? = null,
    /** Hears a space typed into it, which a number takes none of ([TextInput]'s onSpace); not where [onText] reads what is typed, as maths has spaces. */
    onSpace: (() -> Unit)? = null,
    /** A control inside it at its right end, after its unit, as a seed's die: its presses are its own, never a scrub. */
    trailing: (@Composable () -> Unit)? = null,
) = forSubject(keeps = trailing == null && LocalFieldsDrawnUntilFocused.current) { use ->
    val colors = Theme.colors
    val current = rememberUpdatedState(value)
    // Where the field and the control at its end are laid out, so a press on that control is left to it.
    val placed = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(2) }
    val change = rememberUpdatedState(onChange)
    // Read as it is needed: a scrub is watched for by what was composed first, for another object it may be ([FieldsOf]).
    val bounds = rememberUpdatedState(range)
    fun clamp(v: Double) = bounds.value?.let { v.coerceIn(it) } ?: v
    // Whether it has the keyboard, and what gives it: a click, never a drag.
    val focus = remember { FocusRequester() }
    var typing by remember { mutableStateOf(false) }
    // A number typed, previewed after a pause: the scrub it is bracketed in, and the value to go back to on Escape.
    val previewScope = rememberCoroutineScope()
    var previewJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var previewFrom by remember { mutableStateOf<Double?>(null) }
    val scrubStart = rememberUpdatedState(onScrubStart)
    val scrubEnd = rememberUpdatedState(onScrubEnd)
    fun endPreview() {
        previewJob?.cancel()
        if (previewFrom != null) { previewFrom = null; scrubEnd.value?.invoke() }
    }
    // Left without Enter or Escape (a click elsewhere), a preview ends as the keyboard goes.
    androidx.compose.runtime.LaunchedEffect(typing) { if (!typing) endPreview() }
    // Gone while it previews, as another object's field takes its place ([FieldsOf]), it leaves no preview open.
    DisposableEffect(Unit) { onDispose { endPreview() } }
    val shown = formatNumber(value, integer, decimals)
    // As wide as its value, between NUMBER_LEAST and NUMBER_MOST, at its room's right end (V10): the text, the field's
    // padding and border, its unit, a caret's room, and its control as measured. Held while typed in or scrubbed, so the
    // box never moves under the pointer or the caret. A slider (a fill) keeps its room's width: its length is how finely
    // it reads.
    val lines = fieldWords()
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Numbers stand against the unit at the field's right end, so a column of them reads down its digits (V10).
    val style = Theme.type.body.copy(textAlign = androidx.compose.ui.text.style.TextAlign.End)
    val written = style.copy(color = colors.text)
    val unitStyle = Theme.type.small.copy(color = colors.textMuted)
    // The width of its content but the control, and that width as scrubbing or typing began: its text as the field
    // writes it, laid out once for every field of the window that shows the same.
    val measured = remember(shown, unit, written, unitStyle, density, lines) {
        with(density) {
            val text = lines.line(shown, written).size.width.toDp()
            val units = unit?.let { lines.line(it, unitStyle).size.width.toDp() + FIELD_GAP } ?: 0.dp
            text + units + NUMBER_FRAME
        }
    }
    var scrubHeld by remember { mutableStateOf<androidx.compose.ui.unit.Dp?>(null) }
    var typedHeld by remember { mutableStateOf<androidx.compose.ui.unit.Dp?>(null) }
    val natural = scrubHeld ?: typedHeld ?: measured
    val content = rememberUpdatedState(natural)
    val hover = rememberHover()
    // The whole of its room takes the pointer, the box and the room left of it: a click there types, a drag scrubs,
    // as dragging a property's label scrubs in Unity, so a short value is no smaller a target.
    Row(
        modifier
            .hoverable(hover.source)
            .pointerHoverIcon(widgetPlatform.acrossPointer)
            .onPlaced { placed[0] = it }
            .pointerInput(step, integer) {
                // Watch before the text field does: a sideways drag past the slop scrubs, a click edits text.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    use.used = true
                    // A press on the control at its end is that control's.
                    val field = placed[0]
                    val end = placed[1]
                    if (field != null && end != null && end.isAttached && field.localBoundingBoxOf(end).contains(down.position)) return@awaitEachGesture
                    // While it is not being typed in, the press is kept from the text under it until it has ended
                    // as a click: a field takes the keyboard and selects its text as it is pressed, and a drag is
                    // to do neither. Being typed in, a press is the text's own, to put the caret down.
                    val kept = !typing && (down.type != androidx.compose.ui.input.pointer.PointerType.Mouse || currentEvent.buttons.isPrimaryPressed)
                    if (kept) down.consume()
                    // Being typed in, a drag selects some of its text first, and scrubs only once it goes well past that.
                    val slop = if (kept) scrubSlop(down.type) else viewConfiguration.touchSlop
                    val start = current.value
                    var travelled = 0f
                    var scrubbing = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!pointer.pressed) {
                                if (scrubbing) {
                                    pointer.consume()
                                    scrubEnd.value?.invoke()
                                } else if (kept) {
                                    // A click: now it takes the keyboard, its number selected to type over.
                                    pointer.consume()
                                    focus.requestFocus()
                                }
                                break
                            }
                            travelled += pointer.positionChange().x
                            if (!scrubbing && abs(travelled) > slop) {
                                scrubbing = true
                                // Its width is held from before the first scrubbed value shows.
                                scrubHeld = content.value
                                scrubStart.value?.invoke()
                            }
                            if (scrubbing || kept) pointer.consume()
                            if (scrubbing) {
                                // Shift scrubs ten times finer, so precise values stay reachable by hand.
                                val rate = if (event.keyboardModifiers.isShiftPressed) 0.1 else 1.0
                                var next = start + travelled / 4.0 * step * rate
                                if (integer) next = next.roundToInt().toDouble()
                                change.value(clamp(next))
                            }
                        }
                    } finally {
                        scrubHeld = null
                    }
                }
            },
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (accent != null) {
            Box(Modifier.width(3.dp).height(Metrics.fieldHeight).background(accent, RoundedCornerShape(topStart = Metrics.radius, bottomStart = Metrics.radius)))
        }
        // Its presses are the number's (a click or a scrub) until it has the keyboard: drawn as its text till then.
        Field(
            value = shown,
            onCommit = { text ->
                val number = parseNumber(text)
                if (number != null) change.value(clamp(if (integer) number.roundToInt().toDouble() else number)) else if (text.isNotBlank()) onText?.invoke(text)
                endPreview()
            },
            onDraft = if (onScrubStart == null || onScrubEnd == null) null else { text ->
                previewJob?.cancel()
                val number = parseNumber(text)?.let { clamp(if (integer) it.roundToInt().toDouble() else it) }
                // What is no number, a blank, or what is the value already previews nothing.
                if (number != null && number != current.value) previewJob = previewScope.launch {
                    kotlinx.coroutines.delay(PREVIEW_DELAY_MS)
                    if (previewFrom == null) { previewFrom = current.value; scrubStart.value?.invoke() }
                    change.value(number)
                }
            },
            onEscape = {
                previewJob?.cancel()
                previewFrom?.let { change.value(it) }
                endPreview()
            },
            // Clicked or tabbed into, its number is selected, to type over.
            selectOnFocus = true,
            onSpace = onSpace.takeIf { onText == null },
            // Typed in once and done with: Enter, or a press anywhere else, sets the number and gives the keyboard up.
            onLeave = {},
            focusRequester = focus,
            modifier = (if (fill != null) Modifier.weight(1f) else Modifier)
                .onFocusChanged {
                    // Typed in, its width is held from the value it had as the keyboard came.
                    if (it.isFocused) use.used = true
                    typedHeld = if (it.isFocused) content.value else null
                    typing = it.isFocused
                },
            width = if (fill != null) null else { room -> (natural + room).coerceIn(NUMBER_LEAST, NUMBER_MOST) },
            hover = hover,
            style = style,
            unit = unit,
            control = trailing?.let { end -> { Box(Modifier.onPlaced { placed[1] = it }) { end() } } },
            fill = fill,
            takesNoPress = true,
            placeholder = "", live = false, leading = null, trailing = null, selection = null, links = null, coloured = null, secret = false, autoFocus = false,
        )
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
 * "0.2500000003"; "0,25" in German. For a person to read only: files keep numbers as Kotlin writes them.
 */
fun formatNumber(value: Double, integer: Boolean = false, decimals: Int = 4): String {
    if (integer) return value.roundToInt().toString()
    // Dust from floating-point arithmetic, such as a transform's round trip, reads as the nought it stands for.
    if (abs(value) < 1e-9) return "0"
    val written = if (abs(value) >= 1e6 || abs(value) < 1e-4) fourFigures(value) else roundedPlain(value, decimals)
    val decimal = Languages.current.decimal
    return if (decimal == '.') written else written.replace('.', decimal)
}

/** The number a person typed, with the decimal mark of the language in use or a point, as either is on a keyboard: null for none. */
fun parseNumber(text: String): Double? =
    text.trim().replace(Languages.current.decimal, '.').replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

@Composable
fun Checkbox(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val colors = Theme.colors
    val hover = rememberHover()
    Box(
        modifier.size(16.dp).clip(Shape)
            .background(if (checked) colors.accentStrong else if (hover.hovered) colors.fieldHover else colors.field)
            .border(1.dp, if (checked) colors.accentStrong else colors.borderStrong, Shape)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null) { onChange(!checked) }
            .pointerHoverIcon(PointerIcon.Hand),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) Icon(Icons.Check, tint = Color(0xFF0E1320), size = 13.dp)
    }
}

/**
 * Where the rows inside a panel stand their names: a column [width] wide, which dragging the edge between a row's name
 * and its value moves for every row at once ([onWidth]), as Unity's inspector does. Rows outside one use the default.
 */
/** A panel's label column: its [width], told [onWidth] as it is dragged, within [range] (in dp). */
class LabelColumn(val width: Dp, val range: ClosedFloatingPointRange<Double>, val onWidth: (Dp) -> Unit)

val LocalLabelColumn = androidx.compose.runtime.compositionLocalOf<LabelColumn?> { null }

/** A row of the inspector: a label column, then the editor. */
@Composable
fun FieldRow(
    label: String,
    tooltip: String? = null,
    modifier: Modifier = Modifier,
    labelColor: androidx.compose.ui.graphics.Color? = null,
    /** What the row's values are measured in, greyed after its label, for rows whose fields have no room for it. */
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
    /**
     * Its value's way back to its default, where it has one: the row keeps room at its end for it ([ROW_END]) and
     * shows it while the value is moved from it (docs/ux-standards.md V9).
     */
    reset: RowReset? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val column = LocalLabelColumn.current.takeIf { labelWidth == null }
    val width = (labelWidth ?: column?.width ?: Metrics.labelWidth.forWords()).coerceAtLeast(Metrics.labelMinWidth)
    val height = Metrics.rowHeight + 2.dp
    // Its name and unit are drawn by the one element that says them, laid out once for every row that shows the same.
    val words = fieldWords()
    val named = Theme.type.label.copy(color = labelColor ?: Theme.colors.textSecondary)
    val unitStyle = Theme.type.small.copy(color = Theme.colors.textMuted)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val gap = with(density) { FIELD_GAP.roundToPx() }
    /** Within a column [room] pixels wide: the unit, if it has one, and the name in what is left, cut short where longer. */
    fun laid(room: Int): Pair<TextLayoutResult, TextLayoutResult?> {
        val units = unit?.let { words.within(it, unitStyle, room - gap) }
        return words.within(label, named, if (units == null) room else room - gap - units.size.width) to units
    }
    // A name too long for its column ends in an ellipsis and is said whole in the tooltip. The column is as wide as it
    // asks to be, but in a row narrower than it: the room it was given then, known once it is laid out.
    val asked = with(density) { width.roundToPx() }
    var given by remember { mutableIntStateOf(-1) }
    val cut = laid(if (given < 0) asked else given).first.hasVisualOverflow
    val tip = if (cut) listOfNotNull(label, tooltip).joinToString(": ") else tooltip
    val ends = reset == null && LocalRowEnds.current
    Row(
        modifier.fillMaxWidth().then(if (wraps) Modifier.heightIn(min = height) else Modifier.height(height)).then(if (ends) Modifier.padding(end = ROW_END) else Modifier),
        verticalAlignment = if (wraps) Alignment.Top else Alignment.CenterVertically,
    ) {
        val menu = if (onMenu == null) Modifier else {
            val place = remember { WindowPlace() }
            Modifier.windowPlace(place).pointerInput(onMenu) {
                awaitEachGesture {
                    val (event, down) = awaitPress(pass = PointerEventPass.Initial)
                    if (event.buttons.isSecondaryPressed) {
                        down.consume()
                        onMenu(place.at(down.position))
                    }
                }
            }
        }
        Tip(
            tip,
            Modifier.width(width).layout { measurable, constraints ->
                // As tall as its name and unit are, or the row's first line where the row wraps, as a row of them would be.
                val (name, units) = laid(constraints.maxWidth)
                val tall = if (wraps) height.roundToPx() else maxOf(name.size.height, units?.size?.height ?: 0)
                val placed = measurable.measure(Constraints.fixed(constraints.maxWidth, constraints.constrainHeight(tall)))
                given = if (constraints.maxWidth == asked) -1 else constraints.maxWidth
                layout(placed.width, placed.height) { placed.place(0, 0) }
            }.then(menu).semantics {
                this[androidx.compose.ui.semantics.SemanticsProperties.Text] = listOfNotNull(androidx.compose.ui.text.AnnotatedString(label), unit?.let { androidx.compose.ui.text.AnnotatedString(it) })
            }.drawBehind {
                // From the side its language starts at: the name, then its unit after a gap.
                val (name, units) = laid(size.width.toInt())
                drawWords(name, 0)
                if (units != null) drawWords(units, name.size.width + gap, label = true)
            },
        ) {}
        if (column != null) LabelEdge(column)
        Row(Modifier.weight(1f).fillMaxHeight().wrapContentSize(Alignment.CenterStart).widthIn(max = Metrics.inputMaxWidth), verticalAlignment = Alignment.CenterVertically) { content() }
        if (reset != null) BackToDefault(reset.default.takeIf { reset.moved }, reset.onReset)
    }
}

/** The room at a row's end for its way back to its default, so its control keeps its width as the value moves. */
val ROW_END = 20.dp

/**
 * Whether the [FieldRow]s inside keep the room at their end ([ROW_END]) even with no way back of their own, so that
 * in a panel where some rows have one, every row's field ends in line.
 */
val LocalRowEnds = androidx.compose.runtime.staticCompositionLocalOf { false }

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

/**
 * A row's end: room as wide on every row, so fields line up, with the way back to [default] (as it reads) while there
 * is one, null while the value stands at it.
 */
@Composable
fun BackToDefault(default: String?, onReset: () -> Unit) {
    Box(Modifier.width(ROW_END), contentAlignment = Alignment.Center) {
        if (default != null) IconButton(Icons.Reset, "Back to the default, {value}".loc("value" to default.ifEmpty { "none".loc }), Modifier.testTag("back to default"), size = 18.dp, tint = Theme.colors.textMuted, onClick = onReset)
    }
}

/**
 * The edge between a row's name and its value: dragged, it moves every row's in the panel ([column]), within its
 * range; it shows as the pointer comes to it.
 */
@Composable
private fun LabelEdge(column: LabelColumn) {
    val hover = rememberHover()
    val current = androidx.compose.runtime.rememberUpdatedState(column)
    val shown = Theme.colors.borderStrong
    Box(
        Modifier.width(6.dp).fillMaxHeight()
            .hoverable(hover.source)
            .pointerHoverIcon(widgetPlatform.acrossPointer)
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, amount ->
                    change.consume()
                    val next = current.value.width + amount.toDp()
                    val range = current.value.range
                    current.value.onWidth(next.value.toDouble().coerceIn(range.start, range.endInclusive).dp)
                }
            }
            .drawBehind {
                // A rule down its middle, as the pointer is over it.
                if (!hover.isHovered) return@drawBehind
                val wide = 2.dp.roundToPx()
                val tall = (size.height.toInt() * 0.7f).roundToInt()
                drawRect(shown, topLeft = androidx.compose.ui.geometry.Offset(((size.width.toInt() - wide) / 2f).roundToInt().toFloat(), ((size.height.toInt() - tall) / 2f).roundToInt().toFloat()), size = Size(wide.toFloat(), tall.toFloat()))
            },
    )
}

/** A thin rule between groups. */
@Composable
fun Separator(modifier: Modifier = Modifier, vertical: Boolean = false) {
    Box(
        (if (vertical) modifier.width(1.dp).fillMaxHeight() else modifier.height(1.dp).fillMaxWidth())
            .background(Theme.colors.border),
    )
}

/**
 * A menu entry: an action with an optional shortcut, or a separator when [label] is null. One with [children] opens
 * them as a menu beside it instead, as the pointer rests on it.
 */
class MenuItem(
    val label: String?,
    val shortcut: String? = null,
    val icon: ImageVector? = null,
    val enabled: Boolean = true,
    val checked: Boolean? = null,
    val children: List<MenuItem>? = null,
    /** What quick search finds it as, when its label leans on the submenu it is in: "Create cube" for Shape › Cube. */
    val searchAs: String? = null,
    /** A line saying more, shown on resting on it: why a greyed entry cannot run, as "Select something first". */
    val tip: String? = null,
    /** Dimmer words after the label telling it from others of the same name, as the directory a file opened lately is in. */
    val detail: String? = null,
    /** Whether it heads the menu, naming what the menu acts on, rather than being a choice. */
    val header: Boolean = false,
    /** Whether what a heading names is a prefab's, its icon then in the prefab colour, as the hierarchy draws it. */
    val prefab: Boolean = false,
    val action: () -> Unit = {},
) {
    companion object {
        val SEPARATOR = MenuItem(null)

        /** A heading naming what a menu acts on, as a right-click's names the entity clicked. */
        fun heading(label: String, icon: ImageVector?, prefab: Boolean = false) = MenuItem(label, icon = icon, enabled = false, header = true, prefab = prefab)

        /** Why entries that act on the selection are greyed while nothing is selected. */
        const val NEEDS_SELECTION: SourceText = "Select something first"
    }
}

/** The application's [CommandFailures], which menus report to; none, as in tests, and a failing command throws. */
val LocalCommandFailures = androidx.compose.runtime.staticCompositionLocalOf<CommandFailures?> { null }

/**
 * Runs [action], the command a person chose, called [label]: one that fails, as on a full disk or a file another
 * program holds, says so through [failures] rather than taking the application down. Without them, as in tests, it
 * throws.
 */
fun runCommand(label: String?, failures: CommandFailures?, action: () -> Unit) {
    try {
        action()
    } catch (failure: Exception) {
        if (failures == null) throw failure
        failures.failed("${label?.removeSuffix("…") ?: "That"} failed: ${failure.message ?: failure::class.simpleName}", failure)
    }
}

/** The menu as programs built on a host before 0.22 call it, [opened] one entry: [PopupMenu] with that entry alone. */
@Deprecated("opened takes the entries' path", level = DeprecationLevel.HIDDEN)
@Composable
fun PopupMenu(
    items: List<MenuItem>,
    onDismiss: () -> Unit,
    offset: IntOffset = IntOffset(0, 0),
    minWidth: Dp = 200.dp,
    onChosen: () -> Unit = onDismiss,
    focusable: Boolean = true,
    below: Boolean = false,
    at: IntOffset? = null,
    opened: String? = null,
    beside: Boolean = false,
    letters: Boolean = false,
    tags: String? = null,
) = PopupMenu(items, onDismiss, offset, minWidth, onChosen, focusable, below, at, listOfNotNull(opened), beside, letters, tags)

/**
 * A popup menu of [items]: a right-click's at [at], the point in the window where it landed, kept inside the window;
 * under its anchor when [below], as a menu bar's or a button's opens; or else at [offset] from the anchor's corner. A
 * submenu opens beside its entry, on the side with room ([submenuPosition]). It closes on a choice, a click elsewhere
 * or Escape. A choice made in a submenu closes every menu it came from, through [onChosen].
 */
@Composable
fun PopupMenu(
    items: List<MenuItem>,
    onDismiss: () -> Unit,
    offset: IntOffset = IntOffset(0, 0),
    minWidth: Dp = 200.dp,
    onChosen: () -> Unit = onDismiss,
    /** Whether it takes the keyboard: a submenu leaves it with the menu it opened from. */
    focusable: Boolean = true,
    below: Boolean = false,
    /** Where in the window a right-click landed, from [WindowPlace.at], for the menu to open there; null for anchored. */
    at: IntOffset? = null,
    /**
     * The entries whose submenus show as it opens, by their labels, this menu's first and its submenu's next, as a tour of
     * the interface opens them; none by default.
     */
    opened: List<String> = emptyList(),
    /** Whether it is a submenu, opening beside the entry it is anchored to, [offset]'s y from the entry's top. */
    beside: Boolean = false,
    /**
     * Whether its rows take letters ([menuLetters]): each row's underlined, and that letter pressed while the menu has the
     * keyboard runs the row, or opens its submenu, as a click does.
     */
    letters: Boolean = false,
    /** What marks its rows, the first `[tags]:0`, for what finds them by their place; none where null. */
    tags: String? = null,
) {
    val log = LocalCommandFailures.current
    // Which entry's submenu is open, by its label: the entries are made afresh as the menu draws again.
    var submenu by remember { mutableStateOf(opened.firstOrNull()) }
    val rows = items.filter { it.label != null && !it.header }
    val marks = if (letters) menuLetters(rows.map { it.label!! }) else emptyList()
    fun choose(item: MenuItem) {
        if (item.children != null) {
            submenu = if (submenu == item.label) null else item.label
        } else {
            onChosen()
            runCommand(item.label!!, log, item.action)
        }
    }
    // The row whose letter [event] presses, where the menu takes letters and none of Ctrl, Alt or Cmd is held.
    fun lettered(event: KeyEvent): MenuItem? {
        if (!letters || event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return null
        val letter = LETTER_KEYS[event.key] ?: return null
        return rows.indices.firstOrNull { i -> marks[i]?.let { rows[i].label!![it].uppercaseChar() } == letter }?.let(rows::get)?.takeIf { it.enabled }
    }
    EditorPopup(
        onDismissRequest = onDismiss,
        below = below,
        offset = offset,
        at = at,
        beside = beside,
        focusable = focusable,
        onPreviewKeyEvent = { event ->
            val row = if (event.type == KeyEventType.KeyDown) lettered(event) else null
            when {
                event.type == KeyEventType.KeyDown && event.key == Key.Escape -> true.also { onDismiss() }
                row != null -> true.also { choose(row) }
                else -> false
            }
        },
    ) {
        Box(
            // As wide as its widest item, which the rows then fill, rather than as wide as the window allows.
            Modifier.width(IntrinsicSize.Max).widthIn(min = minWidth).popupShadow(10.dp).clip(Shape).background(Theme.colors.panelRaised)
                .border(1.dp, Theme.colors.borderStrong, Shape),
        ) {
            // One taller than the window scrolls, with a scrollbar that says so.
            val scroll = androidx.compose.foundation.rememberScrollState()
            Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(vertical = 4.dp)) {
                for (item in items) {
                    if (item.label == null) {
                        Separator(Modifier.padding(vertical = 4.dp))
                        continue
                    }
                    if (item.header) {
                        MenuHeading(item)
                        continue
                    }
                    val children = item.children
                    val open = children != null && submenu == item.label
                    val place = rows.indexOf(item)
                    MenuRow(
                        item,
                        open = open,
                        letter = marks.getOrNull(place),
                        modifier = if (tags != null) Modifier.testTag("$tags:$place") else Modifier,
                        // Resting on an entry opens its submenu, and closes another's.
                        onPoint = { submenu = if (children != null && item.enabled) item.label else null },
                        submenu = {
                            if (open) {
                                PopupMenu(
                                    // Its first entry level with this one: the menu's own padding above it.
                                    children, onDismiss = { submenu = null }, offset = IntOffset(0, -4), beside = true,
                                    onChosen = { submenu = null; onChosen() }, focusable = false, opened = opened.drop(1),
                                )
                            }
                        },
                    ) { choose(item) }
                }
            }
            MenuScrollbar(scroll)
        }
    }
}

/** The scrollbar of a menu too tall to show whole; nothing beside one that does. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.MenuScrollbar(scroll: androidx.compose.foundation.ScrollState) {
    // Not measured yet, its reach is the largest there is.
    val long by remember(scroll) { androidx.compose.runtime.derivedStateOf { scroll.maxValue in 1 until Int.MAX_VALUE } }
    if (long) androidx.compose.foundation.VerticalScrollbar(
        androidx.compose.foundation.rememberScrollbarAdapter(scroll),
        Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 2.dp, horizontal = 1.dp),
    )
}

/** A menu's heading: what it acts on, by its icon and name, which nothing chooses. */
@Composable
private fun MenuHeading(item: MenuItem) {
    Row(Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        // In the colour the hierarchy draws what it names in: the prefab colour for a prefab's, plain otherwise.
        Box(Modifier.width(22.dp)) { item.icon?.let { Icon(it, size = 14.dp, tint = if (item.prefab) Theme.colors.prefab else Theme.colors.textSecondary) } }
        Label(item.label!!, Modifier.weight(1f), style = Theme.type.label.copy(fontWeight = FontWeight.SemiBold), color = Theme.colors.textSecondary, maxLines = 1)
    }
}

@Composable
private fun MenuRow(
    item: MenuItem,
    open: Boolean = false,
    /** Where in its label its letter stands, underlined; none where null. */
    letter: Int? = null,
    modifier: Modifier = Modifier,
    onPoint: () -> Unit = {},
    /** The entry's submenu, where it is open: a popup anchored to the row, which it opens beside. */
    submenu: @Composable () -> Unit = {},
    onClick: () -> Unit,
) {
    val hover = rememberHover()
    val colors = Theme.colors
    val hovered = hover.hovered
    // On the pointer's coming, as the event is handled, so a submenu shows in the very next frame; and on a menu opening
    // under the pointer, which comes as no event.
    val point = androidx.compose.runtime.rememberUpdatedState(onPoint)
    LaunchedEffect(hovered) { if (hovered) onPoint() }
    Tip(item.tip, Modifier.fillMaxWidth()) {
    Box(Modifier.fillMaxWidth()) {
    Row(
        modifier.fillMaxWidth().height(26.dp)
            .background(if ((hovered || open) && item.enabled) colors.selection else Color.Transparent)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        if (awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).type == androidx.compose.ui.input.pointer.PointerEventType.Enter) point.value()
                    }
                }
            }
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, enabled = item.enabled, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(22.dp)) {
            when {
                item.checked == true -> Icon(Icons.Check, tint = colors.accent, size = 14.dp)
                item.icon != null -> Icon(item.icon, size = 14.dp, tint = if (item.enabled) colors.textSecondary else colors.textDisabled)
            }
        }
        if (letter != null && item.detail == null) {
            val label = item.label!!
            val marked = androidx.compose.ui.text.buildAnnotatedString {
                append(label)
                addStyle(androidx.compose.ui.text.SpanStyle(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline), letter, letter + 1)
            }
            BasicText(marked, Modifier.weight(1f), Theme.type.body.copy(color = if (item.enabled) colors.text else colors.textDisabled), maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else if (item.detail == null) {
            Label(item.label!!, Modifier.weight(1f), color = if (item.enabled) colors.text else colors.textDisabled)
        } else {
            Label(item.label!!, color = if (item.enabled) colors.text else colors.textDisabled)
            Spacer(Modifier.width(10.dp))
            Label(item.detail, Modifier.weight(1f), style = Theme.type.small, color = if (item.enabled) colors.textMuted else colors.textDisabled)
        }
        if (item.shortcut != null) {
            Spacer(Modifier.width(18.dp))
            Label(item.shortcut, style = Theme.type.small, color = if (item.enabled) colors.textMuted else colors.textDisabled)
        }
        if (item.children != null) {
            Spacer(Modifier.width(12.dp))
            Icon(Icons.ChevronRight, size = 12.dp, tint = if (item.enabled) colors.textSecondary else colors.textDisabled)
        }
    }
    submenu()
    }
    }
}

/**
 * A drop-down choice among [options], as for enum properties. A [leading] icon says what the value is of, as the
 * toolbar's snapping steps do; [muted] greys a value that is not in effect just now.
 */
@Composable
fun <T> Dropdown(
    selected: T,
    options: List<T>,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    leading: ImageVector? = null,
    muted: Boolean = false,
    /** Whether it draws its own outline; off, as one segment of a control whose outline is drawn round them all. */
    outlined: Boolean = true,
    /** Whether it can be changed now; off, it shows its choice dimmed, in its place. */
    enabled: Boolean = true,
) {
    var open by remember { mutableStateOf(false) }
    val colors = Theme.colors
    val hover = rememberHover()
    Box(modifier) {
        // Its choice, its icon and its arrow are drawn by the one element that is pressed, laid out once for every
        // dropdown of the window that shows the same.
        val text = when {
            !enabled -> colors.textDisabled
            muted -> colors.textMuted
            else -> colors.text
        }
        val words = fieldWords()
        val named = label(selected)
        val written = Theme.type.body.copy(color = text)
        val arrow = iconPainter(Icons.ChevronDown, DROPDOWN_ICON)
        val arrowTint = if (enabled) colors.textSecondary else colors.textDisabled
        val lead = leading?.let { iconPainter(it, DROPDOWN_ICON) }
        val leadTint = if (enabled && !muted) colors.textSecondary else text
        Box(
            Modifier.fillMaxWidth().height(Metrics.fieldHeight).clip(if (outlined) Shape else androidx.compose.ui.graphics.RectangleShape)
                .background(if (hover.hovered && enabled) colors.fieldHover else colors.field)
                .then(if (outlined) Modifier.border(1.dp, if (open) colors.focus else colors.border, Shape) else Modifier)
                .hoverable(hover.source)
                .then(if (enabled) Modifier.clickable(hover.source, indication = null) { open = true }.pointerHoverIcon(PointerIcon.Hand) else Modifier)
                .semantics { this[androidx.compose.ui.semantics.SemanticsProperties.Text] = listOf(androidx.compose.ui.text.AnnotatedString(named)) }
                .drawBehind {
                    // As a row gives them room, each what is left by those before it: the icon and a gap, then the arrow,
                    // and the choice between them in what is left.
                    var start = DROPDOWN_START.roundToPx()
                    var room = (size.width.toInt() - start - DROPDOWN_END.roundToPx()).coerceAtLeast(0)
                    val tall = DROPDOWN_ICON.roundToPx().coerceAtMost(size.height.toInt())
                    if (lead != null) {
                        val wide = DROPDOWN_ICON.roundToPx().coerceAtMost(room)
                        drawIcon(lead, leadTint, fromStart(start, wide), wide, tall)
                        val after = DROPDOWN_ICON_GAP.roundToPx().coerceAtMost(room - wide)
                        start += wide + after
                        room -= wide + after
                    }
                    val pointer = DROPDOWN_ICON.roundToPx().coerceAtMost(room)
                    room -= pointer
                    drawWords(words.within(named, written, room), start, label = true)
                    drawIcon(arrow, arrowTint, fromStart(start + room, pointer), pointer, tall)
                },
        )
        if (open) {
            PopupMenu(
                options.map { option -> MenuItem(label(option), checked = option == selected) { onSelect(option) } },
                onDismiss = { open = false },
                minWidth = 140.dp,
                below = true,
            )
        }
    }
}

/** A dropdown's icons (what it chooses among, and its arrow), the gap after the first, and the room at its two ends. */
private val DROPDOWN_ICON = 13.dp
private val DROPDOWN_ICON_GAP = 5.dp
private val DROPDOWN_START = 6.dp
private val DROPDOWN_END = 3.dp

/** A panel's title bar with actions on the right, on the panel colour like the dock tab strips. */
@Composable
fun PanelHeader(title: String, icon: ImageVector?, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().height(Metrics.headerHeight).background(Theme.colors.panel).padding(start = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, size = 14.dp, tint = Theme.colors.textSecondary)
            Spacer(Modifier.width(7.dp))
        }
        Label(title, Modifier.weight(1f), style = Theme.type.heading, color = Theme.colors.text)
        actions()
    }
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
private class BelowAnchor(private val gap: Int) : androidx.compose.ui.window.PopupPositionProvider {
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
private class AtPoint(private val point: IntOffset) : androidx.compose.ui.window.PopupPositionProvider {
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
private class AtAnchor(private val alignment: Alignment, private val offset: IntOffset) : androidx.compose.ui.window.PopupPositionProvider {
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
 * A column that scrolls, with a thin scrollbar along its right edge whenever its content runs past its height, so what
 * lies below is never hidden without a sign of it. [contentModifier] shapes the content, such as its padding.
 */
@Composable
fun ScrollColumn(
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
    state: androidx.compose.foundation.ScrollState = androidx.compose.foundation.rememberScrollState(),
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Box(modifier) {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().middleButtonAutoScroll(state).verticalScroll(state).then(contentModifier), content = content)
        androidx.compose.foundation.VerticalScrollbar(
            androidx.compose.foundation.rememberScrollbarAdapter(state),
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 2.dp, horizontal = 1.dp),
        )
    }
}

/** A thin scrollbar for the lazy list [state], along the right edge of the box it is in. */
@Composable
fun androidx.compose.foundation.layout.BoxScope.ListScrollbar(state: androidx.compose.foundation.lazy.LazyListState) {
    androidx.compose.foundation.VerticalScrollbar(
        androidx.compose.foundation.rememberScrollbarAdapter(state),
        Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 2.dp, horizontal = 1.dp),
    )
}


/**
 * Whether a text field in one window has the keys. A view that takes a plain key as a shortcut (Space to play) asks
 * here first, so a key typed into a field stays in the field. Each window has its own ([LocalTextFocus], made by the
 * window's [EditorTheme]): a field being typed in one window never takes the text keys of another.
 */
class TextFocus {
    /**
     * The fields that have the window's text keys, the one that took them last at the end: a field in a layer over
     * another (quick search's, a menu's) has them while it shows, and the one under it, still being typed in, again
     * once it is gone.
     */
    private val fields = ArrayList<Field>()

    /** A field by its [token], with where it is and how it ends where it ends on a press outside it ([TextInput]'s `onLeave`). */
    private class Field(val token: Any, val leaving: Leaving?)

    /**
     * Whether a [TextInput] in this window is being typed in, or is about to be: one that takes the keyboard as it
     * shows claims it at once. While it is, the text keys belong to the field, never to the window's shortcuts.
     */
    val typing: Boolean get() = fields.isNotEmpty()

    /**
     * [token]'s field has the window's text keys from now: a [TextInput] as it takes the keyboard, or a view of its own
     * that edits text. [leaves] where it ends on a press outside it.
     */
    fun entered(token: Any, leaves: Leaving? = null) {
        left(token)
        fields += Field(token, leaves)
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

        internal fun shows(window: TextFocus) {
            shown += window
        }

        internal fun hides(window: TextFocus) {
            shown -= window
            if (keys === window) keys = null
        }
    }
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

/** The keys of the letters a menu's rows take, by the letter each types. */
private val LETTER_KEYS: Map<Key, Char> = listOf(
    Key.A, Key.B, Key.C, Key.D, Key.E, Key.F, Key.G, Key.H, Key.I, Key.J, Key.K, Key.L, Key.M,
    Key.N, Key.O, Key.P, Key.Q, Key.R, Key.S, Key.T, Key.U, Key.V, Key.W, Key.X, Key.Y, Key.Z,
).zip('A'..'Z').toMap()

/**
 * Where in each of [labels], rows of one menu in order, the letter that picks it stands: the first letter of the first
 * word whose first letter no row before it took, else the first letter of it no row before it took. A row whose letters
 * are all taken takes one from a row before it that can move to another of its own, so every row has a letter wherever
 * the letters allow. Null only where none can be found. Worked out from the labels as shown, so a translated menu has
 * its own letters.
 */
fun menuLetters(labels: List<String>): List<Int?> {
    val choices = labels.map { label ->
        // Only letters a key types: a translated row's é or Cyrillic letter is no key on the keyboard's letter keys.
        val pressable = { at: Int -> label[at].uppercaseChar() in LETTER_KEYS.values }
        val starts = label.indices.filter { at -> pressable(at) && (at == 0 || !label[at - 1].isLetterOrDigit()) }
        (starts + label.indices.filter(pressable)).distinctBy { label[it].uppercaseChar() }
    }
    val holder = mutableMapOf<Char, Int>()
    val at = arrayOfNulls<Int>(labels.size)
    fun letter(row: Int, choice: Int) = labels[row][choice].uppercaseChar()

    // A letter for [row]: a free one in its order of choice, else one whose holder finds another, each row asked once.
    fun place(row: Int, asked: MutableSet<Int>): Boolean {
        choices[row].firstOrNull { letter(row, it) !in holder }?.let { choice ->
            at[row] = choice
            holder[letter(row, choice)] = row
            return true
        }
        for (choice in choices[row]) {
            val other = holder.getValue(letter(row, choice))
            if (!asked.add(other)) continue
            if (place(other, asked)) {
                at[row] = choice
                holder[letter(row, choice)] = row
                return true
            }
        }
        return false
    }
    labels.indices.forEach { row -> if (choices[row].firstOrNull { letter(row, it) !in holder } != null) place(row, mutableSetOf(row)) }
    labels.indices.filter { at[it] == null }.forEach { row -> place(row, mutableSetOf(row)) }
    return at.toList()
}
