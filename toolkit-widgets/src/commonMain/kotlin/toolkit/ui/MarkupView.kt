package toolkit.ui

import com.isycat.compose.ditto.TextMenuPopup
import com.isycat.compose.ditto.rememberTextMenu
import com.isycat.compose.ditto.textMenu
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import toolkit.appshell.keys.code
import toolkit.text.loc

/**
 * How the next mark is drawn, kept between reports of a window as the tools of every annotator are: the [tool], its
 * [colour] (each tool its own, the highlighter's yellow and the others' red at first) and the [widthStep] (thin,
 * medium or thick).
 */
class MarkupStyle {
    var tool: MarkupTool by mutableStateOf(MarkupTool.CROP)
    var widthStep: Int by mutableStateOf(1)

    private var colours: Map<MarkupTool, Color> by mutableStateOf(mapOf(MarkupTool.HIGHLIGHTER to MARK_COLOURS[2]))

    /** The colour the chosen tool draws in. */
    var colour: Color
        get() = colours[tool] ?: MARK_COLOURS[0]
        set(value) {
            colours = colours + (tool to value)
        }

    /** The width a mark of [kind] is drawn [step] wide, in the picture's pixels, [density] of them to a dp. */
    fun width(kind: MarkKind, step: Int = widthStep, density: Float): Float = WIDTHS.getValue(kind)[step] * density

    companion object {
        /** Widths in dp for each kind, thin to thick; for text, its letters' height. */
        private val WIDTHS: Map<MarkKind, FloatArray> = buildMap {
            for (kind in MarkKind.entries) put(kind, floatArrayOf(2f, 4f, 8f))
            put(MarkKind.HIGHLIGHTER, floatArrayOf(12f, 20f, 32f))
            put(MarkKind.TEXT, floatArrayOf(14f, 20f, 30f))
        }
    }
}

/** The colours marks are drawn in: strong, distinct hues that read on dark and light pictures alike, then white and black. */
val MARK_COLOURS: List<Color> = listOf(
    Color(0xFFF03A3A), Color(0xFFFF8A1F), Color(0xFFFFD60A), Color(0xFF2ECC71),
    Color(0xFF3D8BFF), Color(0xFFC04CFD), Color(0xFFFFFFFF), Color(0xFF111111),
)

/** What the person calls the colour [at] in [MARK_COLOURS]. */
private fun colourName(at: Int): String = listOf("Red".loc, "Orange".loc, "Yellow".loc, "Green".loc, "Blue".loc, "Purple".loc, "White".loc, "Black".loc)[at]

/**
 * The markup's bar: its tools, the colours and widths, Delete for the mark picked, and Undo and Redo; each button's
 * keys in its tooltip, as the keymap binds them. A colour or width chosen with a mark picked changes that mark too.
 */
@Composable
internal fun MarkupBar(markup: Markup, style: MarkupStyle, drawing: MarkupDrawing?, density: Float, onTool: () -> Unit) {
    val keys = MarkupKeys.installed
    // Two spaces before the keys at the end: the tooltip draws those as keys, one letter alone too.
    fun named(label: String, command: MarkupCommand) = keys.label(command)?.let { "$label  ($it)" } ?: label
    fun tip(command: MarkupCommand) = named(command.title.loc, command)
    Row(verticalAlignment = Alignment.CenterVertically) {
        for (tool in MarkupTool.entries) {
            IconButton(tool.icon, named(tool.command.title.loc + "\n" + tool.command.explains.loc, tool.command), selected = style.tool == tool) {
                choose(markup, style, tool)
                onTool()
            }
            if (tool == MarkupTool.CROP || tool == MarkupTool.TEXT) Bar()
        }
        Bar()
        val picked = markup.selectedMark
        MARK_COLOURS.forEachIndexed { at, colour ->
            val chosen = (picked?.colour ?: style.colour) == colour
            ColourSwatch(colour, chosen, colourName(at)) {
                style.colour = colour
                picked?.let { markup.replace("Recolour {mark}".loc("mark" to it.kind.noun.loc), it.recoloured(colour)) }
                onTool()
            }
        }
        Bar()
        val kind = picked?.kind ?: style.tool.kind
        val widthNow = if (picked != null) stepOf(picked, style, density) else style.widthStep
        for ((step, icon) in listOf(Icons.LineThin, Icons.LineMedium, Icons.LineThick).withIndex()) {
            val tip = if (kind == MarkKind.TEXT) listOf("Thin text".loc, "Medium text".loc, "Thick text".loc)[step] else listOf("Thin lines".loc, "Medium lines".loc, "Thick lines".loc)[step]
            IconButton(icon, tip, selected = widthNow == step) {
                style.widthStep = step
                picked?.let { mark ->
                    val widened = mark.widened(style.width(mark.kind, step, density))
                    markup.replace("Change {mark} width".loc("mark" to mark.kind.noun.loc), drawing?.fitted(widened) ?: widened)
                }
                onTool()
            }
        }
        Bar()
        IconButton(Icons.Trash, tip(MarkupCommand.DELETE), enabled = picked != null) {
            picked?.let { markup.delete(it.id) }
            onTool()
        }
        markup.revision
        IconButton(Icons.Undo, named(markup.undo.undoLabel, MarkupCommand.UNDO), enabled = markup.undo.canUndo) { markup.undo(); onTool() }
        IconButton(Icons.Redo, named(markup.undo.redoLabel, MarkupCommand.REDO), enabled = markup.undo.canRedo) { markup.redo(); onTool() }
    }
}

@Composable
private fun Bar() {
    Spacer(Modifier.width(6.dp))
    Separator(Modifier.height(18.dp), vertical = true)
    Spacer(Modifier.width(6.dp))
}

/** Chooses [tool]: a text being typed is finished, and any selection is cleared unless switching to Select. */
internal fun choose(markup: Markup, style: MarkupStyle, tool: MarkupTool) {
    markup.finishText()
    style.tool = tool
    if (tool != MarkupTool.SELECT) markup.selected = null
}

/** Which width step [mark] is drawn at, the nearest of the three. */
private fun stepOf(mark: Mark, style: MarkupStyle, density: Float): Int =
    (0..2).minBy { abs(style.width(mark.kind, it, density) - mark.width) }

/** Runs [command] on the markup: as its key does, and the same from a test or an agent. */
internal fun run(command: MarkupCommand, markup: Markup, style: MarkupStyle) {
    command.tool?.let { return choose(markup, style, it) }
    when (command) {
        MarkupCommand.DELETE -> markup.selected?.let(markup::delete)
        MarkupCommand.UNDO -> markup.undo()
        MarkupCommand.REDO -> markup.redo()
        else -> Unit
    }
}

/**
 * The window's picture with its marks, fitted to the room and never drawn larger than its own pixels. What a drag
 * does is the [style]'s tool: crop (a drag keeps part, a click the whole), draw a mark (Shift squares a box, keeps an
 * arrow at 45° steps), write text where clicked, or pick, move and resize marks. A drawing tool picks a mark with a
 * click and resizes the one picked from its handles, so a mark is changed without changing tool.
 */
@Composable
internal fun MarkupPicture(draft: BugDraft, drawing: MarkupDrawing, style: MarkupStyle, focus: FocusRequester, modifier: Modifier) {
    val colors = Theme.colors
    val picture = draft.image
    val markup = draft.markup
    // Whether the picture has the keyboard, and so its tools' keys: ringed while it does.
    var focused by androidx.compose.runtime.remember { mutableStateOf(false) }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val room = with(density) { Size(maxWidth.toPx(), maxHeight.toPx()) }
        val scale = min(1f, min(room.width / picture.width, room.height / picture.height))
        val shown = Size(picture.width * scale, picture.height * scale)
        val corner = with(density) { HANDLE_REACH.dp.toPx() }
        // Picture pixels to a dp, as the window it was taken from drew them.
        val pixelsPerDp = density.density
        fun toPicture(at: Offset) = Offset((at.x / scale).coerceIn(0f, picture.width.toFloat()), (at.y / scale).coerceIn(0f, picture.height.toFloat()))
        Box(Modifier.size(with(density) { shown.width.toDp() }, with(density) { shown.height.toDp() })) {
            Canvas(
                Modifier.matchParentSize()
                    .testTag(PICTURE_TAG)
                    .focusRequester(focus)
                    .onFocusChanged { focused = it.isFocused }
                    .focusable()
                    .onKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown || markup.editing != null) return@onKeyEvent false
                        val chord = MarkupChord(event.key.code, event.isCtrlPressed || event.isMetaPressed, event.isShiftPressed, event.isAltPressed)
                        val command = MarkupKeys.installed.command(chord) ?: return@onKeyEvent false
                        run(command, markup, style)
                        true
                    }
                    .pointerHoverIcon(
                        when (style.tool) {
                            MarkupTool.SELECT -> PointerIcon.Default
                            MarkupTool.TEXT -> PointerIcon.Text
                            else -> PointerIcon.Crosshair
                        },
                    )
                    .pointerInput(scale, picture, style.tool) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            focus.requestFocus()
                            markup.finishText()
                            val at = down.position
                            val point = toPicture(at)
                            val reach = HIT_REACH * pixelsPerDp / scale
                            val tool = style.tool
                            val picked = markup.selectedMark
                            // A handle of the mark picked, under the pointer: any tool but crop resizes from it.
                            val handle = if (tool == MarkupTool.CROP) -1 else picked?.handles?.indexOfFirst { h ->
                                abs(h.x * scale - at.x) <= corner && abs(h.y * scale - at.y) <= corner
                            } ?: -1
                            val under = markup.markAt(point, reach)
                            val gesture: MarkGesture = when {
                                tool == MarkupTool.CROP -> cropGesture(markup.crop, point, at, scale, corner)
                                handle >= 0 && picked != null -> MarkGesture.Reshape(picked, handle)
                                tool == MarkupTool.SELECT && under != null -> MarkGesture.Move(under, point)
                                tool == MarkupTool.TEXT && under is TextMark -> MarkGesture.Move(under, point)
                                tool == MarkupTool.SELECT || tool == MarkupTool.TEXT -> MarkGesture.None
                                else -> MarkGesture.Draw(tool.kind!!, point, markup.id())
                            }
                            fun follow(change: PointerInputChange) {
                                change.consume()
                                val to = toPicture(change.position)
                                val square = currentEvent.keyboardModifiers.isShiftPressed
                                when (gesture) {
                                    is MarkGesture.Crop -> markup.live(markup.state.copy(crop = gesture.cropped(to, markup.crop, picture.width, picture.height)))
                                    is MarkGesture.Reshape -> markup.live(withMark(markup, drawing.fitted(gesture.mark.reshaped(gesture.handle, to, square))))
                                    is MarkGesture.Move -> markup.live(withMark(markup, gesture.mark.moved(to - gesture.from)))
                                    is MarkGesture.Draw -> {
                                        val drawn = gesture.extend(markup.marks.firstOrNull { it.id == gesture.id }, to, square, style, pixelsPerDp)
                                        markup.live(withMark(markup, drawn))
                                    }
                                    MarkGesture.None -> Unit
                                }
                            }
                            val moved = awaitTouchSlopOrCancellation(down.id) { change, _ ->
                                markup.begin()
                                when (gesture) {
                                    is MarkGesture.Move -> markup.selected = gesture.mark.id
                                    is MarkGesture.Draw -> markup.selected = null
                                    else -> Unit
                                }
                                follow(change)
                            }
                            if (moved == null) {
                                // A click, not a drag, where the button came up without moving off.
                                if (currentEvent.changes.none { it.id == down.id && !it.pressed && !it.isConsumed }) return@awaitEachGesture
                                when (tool) {
                                    MarkupTool.CROP -> markup.cropTo(null)
                                    MarkupTool.TEXT -> if (under is TextMark) markup.startText(under, new = false) else {
                                        val width = style.width(MarkKind.TEXT, density = pixelsPerDp)
                                        markup.startText(drawing.fitted(TextMark(markup.id(), point - Offset(0f, width * 0.6f), "", style.colour, width)) as TextMark, new = true)
                                    }
                                    // A click on a text already picked types into it, with any tool that picks.
                                    else -> if (under is TextMark && under.id == picked?.id) markup.startText(under, new = false) else markup.selected = under?.id
                                }
                            } else {
                                drag(moved.id) { follow(it) }
                                when (gesture) {
                                    is MarkGesture.Crop -> markup.commit(if (markup.crop == null) "Keep the whole window".loc else "Crop".loc)
                                    is MarkGesture.Reshape -> markup.commit("Resize {mark}".loc("mark" to gesture.mark.kind.noun.loc))
                                    is MarkGesture.Move -> markup.commit("Move {mark}".loc("mark" to gesture.mark.kind.noun.loc))
                                    is MarkGesture.Draw -> {
                                        val drawn = markup.marks.firstOrNull { it.id == gesture.id }
                                        if (drawn == null || drawn.bounds.width.coerceAtLeast(drawn.bounds.height) < MIN_MARK * pixelsPerDp) {
                                            markup.abandon()
                                            markup.selected = null
                                        } else markup.commit("Add {mark}".loc("mark" to gesture.kind.noun.loc))
                                    }
                                    MarkGesture.None -> markup.abandon()
                                }
                            }
                        }
                    },
            ) {
                drawImage(picture, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.Medium)
                withTransform({ scale(scale, scale, Offset.Zero) }) {
                    with(drawing) { marks(markup.marks, skip = markup.editing) }
                }
                markup.crop?.let { crop ->
                    val kept = Rect(crop.left * scale, crop.top * scale, crop.right * scale, crop.bottom * scale)
                    val shade = Color.Black.copy(alpha = 0.6f)
                    drawRect(shade, Offset.Zero, Size(size.width, kept.top))
                    drawRect(shade, Offset(0f, kept.bottom), Size(size.width, size.height - kept.bottom))
                    drawRect(shade, Offset(0f, kept.top), Size(kept.left, kept.height))
                    drawRect(shade, Offset(kept.right, kept.top), Size(size.width - kept.right, kept.height))
                    drawRect(colors.accent, kept.topLeft, kept.size, style = Stroke(1.5.dp.toPx()))
                    if (style.tool == MarkupTool.CROP) handles(listOf(kept.topLeft, kept.topRight, kept.bottomLeft, kept.bottomRight), colors.accent)
                }
                if (focused) drawRect(colors.focus, Offset.Zero, size, style = Stroke(1.5.dp.toPx()))
                // The mark picked: its bounds dashed, and its handles where it has any.
                markup.selectedMark?.takeIf { markup.editing != it.id }?.let { mark ->
                    val b = mark.bounds
                    val line = 1.dp.toPx()
                    val pad = 3.dp.toPx()
                    val box = Rect(b.left * scale - pad, b.top * scale - pad, b.right * scale + pad, b.bottom * scale + pad)
                    val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
                    drawRect(Color.Black.copy(alpha = 0.6f), box.topLeft, box.size, style = Stroke(line * 2))
                    drawRect(Color.White, box.topLeft, box.size, style = Stroke(line, pathEffect = dash))
                    handles(mark.handles.map { it * scale }, Color.White)
                }
            }
            markup.editing?.let { id -> (markup.marks.firstOrNull { it.id == id } as? TextMark)?.let { TextMarkField(markup, drawing, it, scale) } }
        }
    }
}

/** Square handles at [points], outlined so they read on any picture. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.handles(points: List<Offset>, colour: Color) {
    val size = 7.dp.toPx()
    for (p in points) {
        drawRect(Color.Black.copy(alpha = 0.7f), Offset(p.x - size / 2 - 1, p.y - size / 2 - 1), Size(size + 2, size + 2))
        drawRect(colour, Offset(p.x - size / 2, p.y - size / 2), Size(size, size))
    }
}

/** The field a text mark is typed in, over where it is drawn, as large as it is drawn; the keyboard goes to it at once. */
@Composable
private fun TextMarkField(markup: Markup, drawing: MarkupDrawing, mark: TextMark, scale: Float) {
    val focus = androidx.compose.runtime.remember(mark.id) { FocusRequester() }
    LaunchedEffect(mark.id) { focus.requestFocus() }
    val density = LocalDensity.current
    val fontSize = with(density) { (mark.width * scale).toSp() }
    var field by androidx.compose.runtime.remember(mark.id) { mutableStateOf(TextFieldValue(mark.text)) }
    val shown = if (field.text == mark.text) field else field.copy(text = mark.text)
    val handedBack = androidx.compose.runtime.remember(mark.id) { HandedBackText() }
    var layout by androidx.compose.runtime.remember(mark.id) { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    val menu = rememberTextMenu(focus)
    // As it stands by now, which may be newer than what was composed; gone once left empty.
    fun now() = markup.marks.firstOrNull { other -> other.id == mark.id } as? TextMark
    fun type(text: TextFieldValue) {
        val now = now() ?: return
        field = text
        if (text.text != now.text) markup.live(withMark(markup, drawing.fitted(now.copy(text = text.text))))
    }
    BasicTextField(
        shown,
        onValueChange = { if (!handedBack.older(it, shown, now()?.text ?: return@BasicTextField)) type(it) },
        onTextLayout = { layout = it },
        modifier = Modifier
            .offset { IntOffset((mark.at.x * scale).roundToInt(), (mark.at.y * scale).roundToInt()) }
            .widthIn(min = with(density) { (mark.width * scale).toDp() })
            .border(1.dp, Color.White.copy(alpha = 0.7f))
            .focusRequester(focus)
            .textMenu(menu, shown, { type(it) }) { layout }
            .testTag(TEXT_MARK_TAG),
        textStyle = TextStyle(color = mark.colour, fontSize = fontSize, fontWeight = FontWeight.SemiBold, lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified),
        cursorBrush = SolidColor(mark.colour),
    )
    TextMenuPopup(menu, shown, { type(it) })
}

/** The markup's state with [mark] in place of the one of its id, or added on top where there is none. */
private fun withMark(markup: Markup, mark: Mark): MarkupState {
    val marks = markup.marks
    return markup.state.copy(marks = if (marks.any { it.id == mark.id }) marks.map { if (it.id == mark.id) mark else it } else marks + mark)
}

/** What a drag across the picture is doing. */
private sealed interface MarkGesture {
    /** Choosing the part to keep: drawn out [from] a point, or the kept part [moving] by where it goes from. */
    class Crop(val from: Offset, val moving: IntRect?) : MarkGesture {
        fun cropped(to: Offset, now: IntRect?, width: Int, height: Int): IntRect? = if (moving == null) {
            spanned(from, to).takeIf { it.width >= MIN_CROP && it.height >= MIN_CROP } ?: now
        } else {
            val dx = (to.x - from.x).roundToInt().coerceIn(-moving.left, width - moving.right)
            val dy = (to.y - from.y).roundToInt().coerceIn(-moving.top, height - moving.bottom)
            moving.translate(IntOffset(dx, dy))
        }
    }

    /** Dragging handle [handle] of [mark]. */
    class Reshape(val mark: Mark, val handle: Int) : MarkGesture

    /** Moving [mark] by where it goes [from]. */
    class Move(val mark: Mark, val from: Offset) : MarkGesture

    /** Drawing a new mark of [kind], id [id], [from] a point. */
    class Draw(val kind: MarkKind, val from: Offset, val id: Int) : MarkGesture {
        fun extend(now: Mark?, to: Offset, square: Boolean, style: MarkupStyle, density: Float): Mark {
            val width = style.width(kind, density = density)
            return when (kind) {
                MarkKind.PEN, MarkKind.HIGHLIGHTER -> {
                    val line = now as? LineMark ?: LineMark(id, kind, listOf(from), style.colour, width)
                    // A point a fraction of a pixel from the last adds nothing but cost.
                    if ((line.points.last() - to).getDistance() < 0.75f) line else line.copy(points = line.points + to)
                }
                MarkKind.ARROW -> ArrowMark(id, from, if (square) snapped45(from, to) else to, style.colour, width)
                else -> BoxMark(id, kind, from, if (square) squared(from, to) else to, style.colour, width)
            }
        }
    }

    object None : MarkGesture
}

/** The crop gesture a press at [at] starts: resizing from a corner, moving the kept part, or drawing a new one. */
private fun cropGesture(crop: IntRect?, point: Offset, at: Offset, scale: Float, corner: Float): MarkGesture {
    if (crop == null) return MarkGesture.Crop(point, null)
    val shown = Rect(crop.left * scale, crop.top * scale, crop.right * scale, crop.bottom * scale)
    val corners = listOf(shown.topLeft, shown.topRight, shown.bottomLeft, shown.bottomRight)
    val near = corners.indexOfFirst { abs(it.x - at.x) <= corner && abs(it.y - at.y) <= corner }
    return when {
        near >= 0 -> corners[3 - near].let { MarkGesture.Crop(Offset(it.x / scale, it.y / scale), null) }
        shown.contains(at) -> MarkGesture.Crop(point, crop)
        else -> MarkGesture.Crop(point, null)
    }
}

/** The text field a text mark is typed in, as a test finds it. */
internal const val TEXT_MARK_TAG = "bug-report-text-mark"

/** How near a handle or a crop's corner, in dp, a drag starts resizing from there. */
private const val HANDLE_REACH = 10

/** How near a mark's line, in dp, a click picks it. */
private const val HIT_REACH = 6f

/** The smallest mark a drag makes, in dp: less is let go of. */
private const val MIN_MARK = 4f

/** The smallest crop a drag makes, in the picture's pixels: less is a click. */
private const val MIN_CROP = 8
