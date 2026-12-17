package toolkit.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** How far the pointer goes before a press on a dial drags it rather than clicks it to type. */
private val DIAL_DRAG_SLOP = 3.dp

/** How tall a dial stands, slid or typed into alike. */
private val DIAL_HEIGHT = 26.dp

private val DIAL_POINTER get() = widgetPlatform.acrossPointer

/**
 * A dial as one control: a slider bar filled as far as [fraction], its [reading] in words on it, dragged anywhere along it
 * to set it; and where it has a number to type ([typed], in [unit]), clicked without dragging, that number in its place to
 * type over, Enter or leaving it setting it, Escape leaving it as it was. Where it may be worked out ([onMaths]), what is
 * typed that is no number is given as maths, and stays to mend, saying why, while it does not read.
 */
@Composable
fun DialField(
    fraction: Double,
    reading: String,
    typed: Double?,
    unit: String?,
    onStart: () -> Unit,
    onMove: (Double) -> Unit,
    onEnd: () -> Unit,
    onType: (Double) -> Unit,
    modifier: Modifier = Modifier,
    /** What it sets, said with its reading to what reads the interface aloud, as its label shows beside it. */
    name: String = "",
    /** Whether it reads as a percentage of what it sets, so 8 typed is 0.08: see [typedValue]. */
    percent: Boolean = false,
    /**
     * Where it may be worked out rather than set: takes typed text that is no number, as maths or one of [names],
     * returning why that does not read, or null once set.
     */
    onMaths: ((String) -> String?)? = null,
    /** The names typed maths may say, each shown as a link to it; [isName] says what reads as a name at all. */
    names: List<String> = emptyList(),
    isName: (String) -> Boolean = { false },
    /** Hears why typed maths does not read while it is mended, and null once it reads or typing ends. */
    onProblem: (String?) -> Unit = {},
    /** Goes to one of [names], as a link to it in typed maths asks. */
    goTo: (String) -> Boolean = { false },
    /** Hears a space typed into its number, which takes none ([TextInput]'s onSpace); null where it may be worked out, as maths has spaces. */
    onSpace: (() -> Unit)? = null,
    /** A control inside it at its right end, as a seed's die: its presses are its own, never the dial's. */
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = Theme.colors
    val start by rememberUpdatedState(onStart)
    val move by rememberUpdatedState(onMove)
    val end by rememberUpdatedState(onEnd)
    val canType by rememberUpdatedState(typed != null)
    var typing by remember { mutableStateOf(false) }
    // Where the pointer holds it, while it does, ahead of what it changes.
    var held by remember { mutableStateOf<Double?>(null) }
    val shape = RoundedCornerShape(4.dp)
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(problem) { onProblem(problem) }
    if (typing && typed != null) {
        val focus = remember { androidx.compose.ui.focus.FocusRequester() }
        var focused by remember { mutableStateOf(false) }
        val text = numberText(typed)
        TextInput(
            text, { written ->
                val number = typedValue(written, unit, percent)
                problem = when {
                    number != null -> null.also { onType(number) }
                    onMaths != null && written.isNotBlank() -> onMaths(written)
                    else -> null
                }
                // Maths that does not read stays to mend, saying why.
                typing = problem != null
            },
            // Exactly the size the slider stood, so nothing round it moves as it turns to typing and back.
            modifier.height(DIAL_HEIGHT).onFocusChanged {
                if (focused && !it.isFocused) {
                    typing = false
                    problem = null
                }
                focused = it.isFocused
            }.onPreviewKeyEvent { event ->
                // Enter ends typing once what it set reads: unchanged, it is left as it was.
                if (event.type == androidx.compose.ui.input.key.KeyEventType.KeyUp && (event.key == androidx.compose.ui.input.key.Key.Enter || event.key == androidx.compose.ui.input.key.Key.NumPadEnter) && problem == null) typing = false
                false
            },
            focusRequester = focus, onEscape = { typing = false; problem = null }, selection = androidx.compose.ui.text.TextRange(0, text.length),
            trailing = unit?.takeIf { it.isNotEmpty() }?.let { { Label(it, color = colors.textMuted, style = Theme.type.small) } },
            control = trailing,
            links = if (onMaths != null && names.isNotEmpty()) remember(names) { TextLinks.toNames(names, isName, goTo) } else null,
            onSpace = onSpace.takeIf { onMaths == null },
        )
        LaunchedEffect(Unit) { focus.requestFocus() }
        return
    }
    val hover = rememberHover()
    var keyed by remember { mutableStateOf(false) }
    val current by rememberUpdatedState(fraction)
    Box(
        modifier.height(DIAL_HEIGHT).clip(shape).background(if (hover.hovered || held != null) colors.fieldHover else colors.field)
            .border(1.dp, if (keyed) colors.focus else colors.border, shape).hoverable(hover.source)
            // From the keyboard, as a slider is: the arrows move it a hundredth of the way (Shift, a tenth), Home and End
            // to its ends, each press a step; Enter or Space types its number where it has one.
            .onFocusChanged { keyed = it.isFocused }
            .onPreviewKeyEvent { event ->
                val enter = event.key == androidx.compose.ui.input.key.Key.Enter || event.key == androidx.compose.ui.input.key.Key.NumPadEnter ||
                    event.key == androidx.compose.ui.input.key.Key.Spacebar
                // Typing starts as the key is let go, so its letting go never reaches the number box it opens, which Enter ends.
                if (enter && canType) {
                    if (event.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) typing = true
                    return@onPreviewKeyEvent true
                }
                if (event.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val step = if (event.isShiftPressed) 0.1 else 0.01
                val to = when (event.key) {
                    androidx.compose.ui.input.key.Key.DirectionRight, androidx.compose.ui.input.key.Key.DirectionUp -> current + step
                    androidx.compose.ui.input.key.Key.DirectionLeft, androidx.compose.ui.input.key.Key.DirectionDown -> current - step
                    androidx.compose.ui.input.key.Key.MoveHome -> 0.0
                    androidx.compose.ui.input.key.Key.MoveEnd -> 1.0
                    else -> return@onPreviewKeyEvent false
                }
                start()
                move(to.coerceIn(0.0, 1.0))
                end()
                true
            }
            .semantics { contentDescription = if (name.isEmpty()) reading else "$name, $reading" }
            .focusable()
            // A slider's pointer, sideways, wherever it is pointed at: the caret only once it is being typed into.
            .pointerHoverIcon(DIAL_POINTER)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun at(x: Float) = (x / size.width).toDouble().coerceIn(0.0, 1.0)
                    // As Blender's and Unreal's sliders: a drag from the first few pixels, a click under them.
                    val slop = DIAL_DRAG_SLOP.toPx()
                    var dragging = false
                    try {
                        drag(down.id) { change ->
                            if (!dragging && kotlin.math.abs(change.position.x - down.position.x) > slop) {
                                dragging = true
                                start()
                            }
                            if (dragging) {
                                held = at(change.position.x)
                                move(at(change.position.x))
                                change.consume()
                            }
                        }
                    } finally {
                        held = null
                        if (dragging) end()
                    }
                    // A click without a drag: the number to type where there is one, else the dial set where it was clicked.
                    if (!dragging) {
                        if (canType) typing = true
                        else {
                            start()
                            move(at(down.position.x))
                            end()
                        }
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val shown = (held ?: fraction).coerceIn(0.0, 1.0).toFloat()
        Canvas(Modifier.matchParentSize()) {
            val x = size.width * shown
            // Filled as far as it is set, its edge along the bottom alone, so nothing crosses its reading.
            drawRect(colors.accentStrong.copy(alpha = 0.32f), size = Size(x, size.height))
            drawRect(colors.accent, Offset(0f, size.height - 2.dp.toPx()), Size(x, 2.dp.toPx()))
        }
        androidx.compose.foundation.layout.Row(Modifier.matchParentSize(), verticalAlignment = Alignment.CenterVertically) {
            Label(reading, Modifier.weight(1f).padding(horizontal = 8.dp), color = colors.text, maxLines = 1)
            // Pressed first, before the dial hears it: a press there is the control's.
            trailing?.invoke()
        }
    }
}

/**
 * What [written] into a dial means, in its [unit]: where the dial reads as a [percent], a number from 2 to 100, or any
 * written with a %, is that many hundredths (8 is 0.08); a number below 2 is the share itself (0.5). Null where it is
 * no number a dial can hold: words, or "NaN" and "Infinity", which read as numbers yet are none.
 */
fun typedValue(written: String, unit: String?, percent: Boolean): Double? {
    val text = written.trim().removeSuffix(unit.orEmpty()).trim().replace(toolkit.text.Languages.current.decimal, '.').replace(',', '.')
    if (percent && text.endsWith("%")) return text.removeSuffix("%").trim().toDoubleOrNull()?.takeIf { it.isFinite() }?.div(100)
    val number = text.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
    return if (percent && number in 2.0..100.0) number / 100 else number
}

/** [value] written as it is typed: as a whole number where it is one, else to at most three places, with the language's decimal mark. */
private fun numberText(value: Double): String =
    if (value == kotlin.math.round(value) && kotlin.math.abs(value) < 1e12) value.toLong().toString()
    else threePlaces(value).trimEnd('0').trimEnd('.').replace('.', toolkit.text.Languages.current.decimal)

