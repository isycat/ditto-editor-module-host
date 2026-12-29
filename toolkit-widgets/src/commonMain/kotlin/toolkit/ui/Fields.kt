package toolkit.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntOffset
import com.isycat.compose.ditto.Axis
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.FieldButton
import com.isycat.compose.ditto.Kind
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.LocalMaths
import com.isycat.compose.ditto.LocalParameters
import com.isycat.compose.ditto.Maths
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NamedIn
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.Parameters
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.Worked
import kotlin.math.abs
import toolkit.text.loc
import com.isycat.compose.ditto.AxisField as DittoAxisField
import com.isycat.compose.ditto.NumberField as DittoNumberField
import com.isycat.compose.ditto.SearchField as DittoSearchField

// The toolkit's names for the ditto design's fields, as programs built on it call them. What they look like and do is the
// design's (com.isycat.compose.ditto); new code calls that. What they add is the toolkit's own: the window's text keys are
// theirs while they are typed in (TextFocus), and what is typed belongs to the subject it was typed for (FieldsOf).

/** What the row a field stands in is called ([FieldRow]), for who hears the interface rather than sees it. */
internal val LocalFieldName = compositionLocalOf { "" }

/**
 * This holds a field typed in: while it has the keyboard, the window's text keys are its own ([TextFocus]), from the moment
 * it shows where [atOnce]. Where [leaves], a press anywhere outside it takes the keyboard from it. [onTyping] hears that it
 * gained or lost the keyboard, once what was typed is kept.
 */
internal fun Modifier.typedIn(leaves: Boolean, atOnce: Boolean = false, onTyping: (Boolean) -> Unit = {}): Modifier = composed {
    val token = remember { Any() }
    val text = checkNotNull(LocalTextFocus.current) { "a text field is drawn within an EditorTheme" }
    val keyboard = LocalFocusManager.current
    val area = remember { arrayOf(Rect.Zero) }
    val leaving = remember(keyboard) { TextFocus.Leaving({ area[0] }) { keyboard.clearFocus() } }.takeIf { leaves }
    val heard by rememberUpdatedState(onTyping)
    var typing by remember { mutableStateOf(false) }
    DisposableEffect(token, text) {
        // Claimed now, not once the keyboard arrives a frame or more later, so a quick Ctrl+A selects the name, never the world.
        if (atOnce) text.entered(token, leaving)
        onDispose { text.left(token) }
    }
    onGloballyPositioned { area[0] = it.boundsInWindow() }.onFocusChanged {
        if (it.hasFocus == typing) return@onFocusChanged
        typing = it.hasFocus
        if (typing) text.entered(token, leaving) else text.left(token)
        heard(typing)
    }
}

/** What each text field of the design's own parts wears in the window, as a name given in a tree: a field like the toolkit's, which ends as its part says. */
internal val PartTypedIn: Modifier = Modifier.composed {
    val token = remember { Any() }
    val text = checkNotNull(LocalTextFocus.current) { "a text field is drawn within an EditorTheme" }
    DisposableEffect(token, text) { onDispose { text.left(token) } }
    onFocusChanged { if (it.hasFocus) text.entered(token, under = true) else text.left(token) }
}

/**
 * A one-line text field that edits a draft and commits it on Enter or when focus leaves; Escape restores the
 * value. [live] commits on every keystroke instead, for fields such as names where typing should show at once.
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
    /** A control inside it at its right end, after [trailing], as a password's eye. */
    control: (@Composable () -> Unit)? = null,
    onEscape: (() -> Unit)? = null,
    /** What of its text is selected as it shows, to type over, as a name being given is; null for the field as it comes. */
    selection: TextRange? = null,
    /** Names in its text that lead somewhere, drawn as links ([TextLinks]); null for none. */
    links: TextLinks? = null,
    /**
     * Colours its text as code is coloured: each span of a text, `[start, end, colour]` with the colour as ARGB, the
     * rest plain; null for none. It colours what is typed as it is typed.
     */
    coloured: ((String) -> IntArray)? = null,
    /** Whether a click selects all it holds, to type over, as a value's field does. The keyboard's way in always does. */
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
    /** What it is called, for who cannot see its label; its row's name otherwise. */
    name: String = LocalFieldName.current.ifEmpty { placeholder },
) = forSubject {
    require(!secret || links == null && selection == null && !selectOnFocus) { "a secret field is a plain one" }
    val focus = focusRequester ?: remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { focus.requestFocus() }
    val keyboard = LocalFocusManager.current
    CompositionLocalProvider(LocalParameters provides links?.let { remember(it) { it.inDitto() } }) {
        Field(
            value, onCommit, name, modifier.focusRequester(focus).typedIn(leaves = onLeave != null, atOnce = autoFocus) { if (!it) onLeave?.invoke() },
            placeholder = placeholder, live = live, secret = secret, chosenByPress = selectOnFocus, style = style,
            selection = selection?.let { chosen -> { text -> TextRange(chosen.start.coerceIn(0, text.length), chosen.end.coerceIn(0, text.length)) } },
            draw = coloured?.let { remember(it) { CodeColours(it) } } ?: VisualTransformation.None,
            onDraft = { onDraft?.invoke(it ?: value) }, onSpace = onSpace,
            // One done with gives up the keyboard, which ends it, as leaving does.
            onEnter = {
                if (onLeave != null) keyboard.clearFocus()
                onLeave != null
            },
            onEscape = {
                onEscape?.invoke()
                onEscape != null
            },
            lead = { leading?.invoke() },
            trail = {
                trailing?.invoke()
                control?.invoke()
            },
        )
    }
}

/**
 * Names in a field's text that lead somewhere, as a parameter's name in maths leads to the parameter, in the manner of
 * dittoCAD's value boxes: each is drawn as a link; with Ctrl held, the one under the pointer lights and a click goes to
 * it; Ctrl+Enter goes to the one the caret is in; one selected whole shows a small "Go to" beside the field. [find]
 * gives the names in a text, where they stand; [go] goes to one, true where it did.
 */
class TextLinks(val find: (String) -> List<TextLink>, val go: (String) -> Boolean) {
    internal fun inDitto() = Parameters(emptySet(), { text -> find(text).map { NamedIn(it.range, it.name) } }) { go(it) }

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
@Stable
data class TextLink(val range: IntRange, val name: String)

/** A text coloured as code is, by [spans] of it: `[start, end, colour]` triples, the colour as ARGB. */
private class CodeColours(val spans: (String) -> IntArray) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val found = spans(text.text)
        val styled = buildAnnotatedString {
            append(text)
            var i = 0
            while (i + 2 < found.size) {
                val start = found[i].coerceIn(0, text.length)
                val end = found[i + 1].coerceIn(start, text.length)
                if (end > start) addStyle(SpanStyle(color = Color(found[i + 2])), start, end)
                i += 3
            }
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }

    override fun equals(other: Any?): Boolean = other is CodeColours && other.spans === spans
    override fun hashCode(): Int = spans.hashCode()
}

/** A search box; Escape clears it, and with nothing in it leaves it, or hands Escape on through [onEscape] where that is given. */
@Composable
fun SearchField(
    query: String,
    onQuery: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = Ditto.words.search,
    focusRequester: FocusRequester? = null,
    onEscape: (() -> Unit)? = null,
    /** Whether it takes the keyboard as it shows, as a picker's search does ([TextInput]'s `autoFocus`). */
    autoFocus: Boolean = false,
) = DittoSearchField(
    query, onQuery, placeholder, (if (focusRequester == null) modifier else modifier.focusRequester(focusRequester)).typedIn(leaves = false, atOnce = autoFocus), focused = autoFocus,
    onEscape = onEscape?.let {
        {
            it()
            true
        }
    },
)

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

/** A seed's die, inside its field at the right end: a click rolls a new one, from [rollSeed]. */
@Composable
fun DiceButton(onRoll: () -> Unit, modifier: Modifier = Modifier) =
    FieldButton(Icons.Dice, "Roll a new seed".loc, modifier.testTag("roll seed").focusProperties { canFocus = false }, onClick = onRoll)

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
        onScrubStart = onScrubStart, onScrubEnd = onScrubEnd, trailing = { DiceButton({ onChange(rollSeed(current.value, range)) }) }, thousands = false,
    )
}

/**
 * A number field: click it and type a value or a sum, or drag sideways anywhere on it to scrub. It fills its row; one of
 * several side by side is given its `weight`. [onChange] gets each new value; a scrub is bracketed by [onScrubStart] and
 * [onScrubEnd], so all of it undoes in one step. A [unit] follows the number, greyed; a [fill] tints the field from the
 * left, as a slider shows where it stands. Only a click gives it the keyboard: dragged, it neither takes the keyboard nor
 * selects its number, so the keys go on to whatever had them. Enter, or a press anywhere else, sets what was typed and
 * gives the keyboard up again.
 *
 * A null [value] is that of several things that differ: it reads "Mixed" until a number is typed, which all of them get.
 */
@Composable
fun NumberField(
    value: Double?,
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
     * Where both are given (a host that undoes a scrub whole), a number typed is previewed as it is typed, after a rest
     * without a key so a half-typed number never rebuilds what it sets: Enter or leaving keeps it, Escape puts the first
     * value back, as one step (ux-standards V6). Text that is no number previews nothing, and a blank is no value.
     */
    onScrubStart: (() -> Unit)? = null,
    onScrubEnd: (() -> Unit)? = null,
    /** What typed text that is no number sets, as maths or a parameter's name where it may be one; false where it does not read. Without it, a sum is worked out and its number set. */
    onText: ((String) -> Boolean)? = null,
    /** Hears a space typed into it, which a number takes none of ([TextInput]'s onSpace); not where [onText] reads what is typed, as maths has spaces. */
    onSpace: (() -> Unit)? = null,
    /** A control inside it at its right end, after its unit, as a seed's die: its presses are its own, never a scrub. */
    trailing: (@Composable () -> Unit)? = null,
    /** What it is called, for who cannot see its label; its row's name otherwise. */
    name: String = LocalFieldName.current,
    /** A small word before the number, inside it, for a field with no label beside it: "Wall" beside a button that hollows. */
    word: String = "",
    /** Whether a space stands between its thousands: not in pixels ("2048"), nor in a number that only names something, as a port or a year does. */
    thousands: Boolean = unit?.trim() != "px",
    /** Dragged by its [step] though it is filled evenly: for a [range] far wider than what is mostly set, as 0 to 100 m where half a metre counts. */
    stepped: Boolean = false,
    /**
     * For a wide [range] above 0, as 0.01 to 100: it fills by how many times over the least the number is, and dragging the
     * same way multiplies it by the same amount, so the small ones are as easy to reach as the large. It needs no [fill].
     */
    logarithmic: Boolean = false,
) = forSubject(keeps = trailing == null) { use ->
    val change by rememberUpdatedState(onChange)
    val scrub = rememberScrub(onScrubStart, onScrubEnd)
    val sums = LocalMaths.current
    val current by rememberUpdatedState(value)
    val measure = unit?.takeIf { it.isNotBlank() }?.let { remember(it) { measured(it) } }
    // A bar filled evenly is dragged along its width, as a slider, unless it is [stepped]; another by its step.
    val even = range != null && fill != null && value != null && range.endInclusive > range.start && abs((value - range.start) / (range.endInclusive - range.start) - fill) < EVEN
    val keyboard = LocalFocusManager.current
    DittoNumberField(
        value, {
            if (!scrub.read) change(it)
            scrub.end()
        },
        name.ifEmpty { word }, modifier.fillMaxWidth().usedBy(use).typedIn(leaves = true) {
            scrub.typing = it
            if (it) use.used = true
        },
        unit = measure, axis = accent ?: Color.Unspecified, step = step, decimals = if (integer) 0 else decimals, fill = fill,
        limits = range?.let { Limits(it.start, it.endInclusive, fills = even || logarithmic, logarithmic = logarithmic, stepped = stepped) },
        // What is typed shows before it is kept only where that is one step with it.
        onLive = {
            if ((it != current || scrub.on) && (!scrub.typing || onScrubStart != null && onScrubEnd != null)) {
                scrub.start()
                change(it)
            }
        },
        onBack = scrub::end,
        maths = if (onText == null) sums else remember(sums) { Maths { text, of -> sums.work(text, of).let { if (it is Worked.Value && it.plain || text.isBlank()) it else Worked.Value(current ?: 0.0, false) } } },
        onSum = onText?.let { read ->
            { text ->
                if (text != null) {
                    scrub.end()
                    read(text)
                    scrub.read = true
                }
            }
        },
        onSpace = onSpace.takeIf { onText == null }, word = word,
        // Thousands stand apart until it is typed in: what is typed over, or copied, reads as a number anywhere.
        say = { if (thousands) readableNumber(it, integer, decimals) else formatNumber(it, integer, decimals) },
        typed = value?.let { formatNumber(it, integer, decimals).takeIf { typed -> thousands && typed != readableNumber(value, integer, decimals) } },
        onEnter = {
            keyboard.clearFocus()
            true
        },
        trail = trailing?.let { end -> { end() } },
    )
}

@Deprecated("Kept for modules built against 0.54.0", level = DeprecationLevel.HIDDEN)
@Composable
fun NumberField(
    value: Double?, onChange: (Double) -> Unit, modifier: Modifier = Modifier, step: Double = 0.1, range: ClosedFloatingPointRange<Double>? = null, integer: Boolean = false, accent: Color? = null, unit: String? = null,
    fill: Float? = null, decimals: Int = 4, onScrubStart: (() -> Unit)? = null, onScrubEnd: (() -> Unit)? = null, onText: ((String) -> Boolean)? = null, onSpace: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null, name: String = LocalFieldName.current, word: String = "", thousands: Boolean = unit?.trim() != "px", stepped: Boolean = false,
) = NumberField(value, onChange, modifier, step, range, integer, accent, unit, fill, decimals, onScrubStart, onScrubEnd, onText, onSpace, trailing, name, word, thousands, stepped, false)

@Deprecated("Kept for modules built against 0.49.0", level = DeprecationLevel.HIDDEN)
@Composable
fun NumberField(
    value: Double, onChange: (Double) -> Unit, modifier: Modifier = Modifier, step: Double = 0.1, range: ClosedFloatingPointRange<Double>? = null, integer: Boolean = false, accent: Color? = null, unit: String? = null,
    fill: Float? = null, decimals: Int = 4, onScrubStart: (() -> Unit)? = null, onScrubEnd: (() -> Unit)? = null, onText: ((String) -> Boolean)? = null, onSpace: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null, name: String = LocalFieldName.current, word: String = "", thousands: Boolean = unit?.trim() != "px", stepped: Boolean = false,
) = NumberField(value as Double?, onChange, modifier, step, range, integer, accent, unit, fill, decimals, onScrubStart, onScrubEnd, onText, onSpace, trailing, name, word, thousands, stepped)

@Deprecated("Kept for modules built against 0.45.0", level = DeprecationLevel.HIDDEN)
@Composable
fun NumberField(
    value: Double, onChange: (Double) -> Unit, modifier: Modifier = Modifier, step: Double = 0.1, range: ClosedFloatingPointRange<Double>? = null, integer: Boolean = false, accent: Color? = null, unit: String? = null,
    fill: Float? = null, decimals: Int = 4, onScrubStart: (() -> Unit)? = null, onScrubEnd: (() -> Unit)? = null, onText: ((String) -> Boolean)? = null, onSpace: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null, name: String = LocalFieldName.current,
) = NumberField(value, onChange, modifier, step, range, integer, accent, unit, fill, decimals, onScrubStart, onScrubEnd, onText, onSpace, trailing, name, "")

@Deprecated("Kept for modules built against 0.46.0", level = DeprecationLevel.HIDDEN)
@Composable
fun NumberField(
    value: Double, onChange: (Double) -> Unit, modifier: Modifier = Modifier, step: Double = 0.1, range: ClosedFloatingPointRange<Double>? = null, integer: Boolean = false, accent: Color? = null, unit: String? = null,
    fill: Float? = null, decimals: Int = 4, onScrubStart: (() -> Unit)? = null, onScrubEnd: (() -> Unit)? = null, onText: ((String) -> Boolean)? = null, onSpace: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null, name: String = LocalFieldName.current, word: String = "",
) = NumberField(value, onChange, modifier, step, range, integer, accent, unit, fill, decimals, onScrubStart, onScrubEnd, onText, onSpace, trailing, name, word, unit?.trim() != "px")

/**
 * One of the three numbers of an [AxisField]: its value, what sets it, and its own [range] and [onText], as a [NumberField]'s.
 * [mixed] says that it stands for several things whose numbers differ: it reads "Mixed", whatever [value] is, until one is typed.
 */
class AxisNumber(
    val value: Double,
    val onChange: (Double) -> Unit,
    val range: ClosedFloatingPointRange<Double>? = null,
    val onText: ((String) -> Boolean)? = null,
    val mixed: Boolean = false,
) {
    @Deprecated("Kept for modules built against 0.49.0", level = DeprecationLevel.HIDDEN)
    constructor(value: Double, onChange: (Double) -> Unit, range: ClosedFloatingPointRange<Double>? = null, onText: ((String) -> Boolean)? = null) : this(value, onChange, range, onText, false)
}

/**
 * A point, a turn, a size or a direction: three [NumberField]s in one row behind the [name], each with its axis's colour at
 * its left edge, on the line under it where they don't fit; a press on the name unfolds a row for each. What is done in one
 * of them, scrubbed or typed, stands between [onScrubStart] and [onScrubEnd], and undoes in one step. [reset] is the way back
 * to its default, as a [FieldRow]'s.
 */
@Composable
fun AxisField(
    name: String,
    x: AxisNumber,
    y: AxisNumber,
    z: AxisNumber,
    modifier: Modifier = Modifier,
    step: Double = 0.1,
    unit: String? = null,
    decimals: Int = 4,
    onScrubStart: (() -> Unit)? = null,
    onScrubEnd: (() -> Unit)? = null,
    reset: RowReset? = null,
    tooltip: String = "",
    /** Called with where in the window a right-click on the name landed, for [PopupMenu]'s `at`, to open a menu there. */
    onMenu: ((IntOffset) -> Unit)? = null,
) = CompositionLocalProvider(LocalLabelColumn provides rowColumn()) {
    DittoAxisField(
        name, modifier, reset?.takeIf { it.moved }?.let { it.default.ifEmpty { "none".loc } }, { reset?.onReset?.invoke() },
        if (onMenu == null) Modifier else Modifier.rightPress(onMenu), tooltip,
    ) { axis, place ->
        val number = when (axis) {
            Axis.X -> x
            Axis.Y -> y
            Axis.Z -> z
        }
        NumberField(
            number.value.takeUnless { number.mixed }, number.onChange, place, step, number.range, accent = axis.color(), unit = unit, decimals = decimals,
            onScrubStart = onScrubStart, onScrubEnd = onScrubEnd, onText = number.onText, name = "$name ${axis.name}",
        )
    }
}

/** How far off an even filling is still one: as far as rounding takes it. */
private const val EVEN = 0.005

/** A change of a number that shows as it is made: begun at its first value, ended as it is kept or taken back, even by the field going. */
internal class Scrub {
    var start: () -> Unit = {}
    var ends: () -> Unit = {}
    var on = false
        private set
    var typing = false

    /** Whether what was typed has just been read as maths, so that no number is to be set. */
    var read = false
        get() = field.also { field = false }

    fun start() {
        if (!on) start.invoke()
        on = true
    }

    fun end() {
        if (on) ends()
        on = false
    }
}

@Composable
internal fun rememberScrub(onStart: (() -> Unit)?, onEnd: (() -> Unit)?): Scrub {
    val scrub = remember { Scrub() }
    scrub.start = { onStart?.invoke() }
    scrub.ends = { onEnd?.invoke() }
    // Gone while it previews, as another object's field takes its place ([FieldsOf]), it leaves no preview open.
    DisposableEffect(Unit) { onDispose { scrub.end() } }
    return scrub
}

/** The unit written [symbol]: one that sums can convert, where it is one, else a unit alike only to itself. */
internal fun measured(symbol: String): Measure = Measure.all.firstOrNull { it.symbol == symbol } ?: Measure(symbol, Kind.Other)

/** Notes on [use] that this was pressed. */
private fun Modifier.usedBy(use: FieldUse): Modifier = pointerInput(use) {
    awaitPointerEventScope { while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) use.used = true }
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
    /** Whether it can be changed now; off, it shows its choice dimmed, in its place. */
    enabled: Boolean = true,
    /** What it chooses, for who cannot see its label; its row's name otherwise. */
    name: String = LocalFieldName.current,
) = SelectField(options.map { Option(it, label(it)) }, selected, onSelect, name, if (muted) modifier.alpha(MUTED) else modifier, enabled = enabled, icon = leading)

private const val MUTED = 0.6f
