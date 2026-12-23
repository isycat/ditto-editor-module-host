package toolkit.ui

import androidx.collection.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints

/**
 * Words laid out once and drawn as often as they show. A list that opens again and again, as a search or a menu does,
 * draws its rows' words from here instead of composing a [Label] for each: opening it again lays out none of the words
 * it laid out before, and a row is one element, not a row of them. Held by what outlives the list (the canvas a search
 * opens on), each layout kept while it is among the [rememberDrawnLabels] last used.
 *
 * A layout asked for again is the one made before, not a copy: a [TextMeasurer]'s own cache hands back a copy of what
 * it keeps, and each copy asks Skia again for the lines' measures (on the web, a call out of wasm for every row drawn).
 */
@Stable
class DrawnLabels internal constructor(private val measurer: TextMeasurer, kept: Int) {
    private data class Asked(val text: String, val style: TextStyle, val width: Int, val maxLines: Int, val height: Int, val least: Int)

    /** How much of what is kept a text takes: one of a few words one, a paragraph as many as the memory it holds. */
    private fun room(length: Int) = 1 + length / 50

    private val made = object : LruCache<Asked, TextLayoutResult>(kept) {
        override fun sizeOf(key: Asked, value: TextLayoutResult) = room(key.text.length)
    }

    private data class Line(val text: AnnotatedString, val style: TextStyle, val width: Int, val least: Int)

    private val lines = object : LruCache<Line, TextLayoutResult>(kept) {
        override fun sizeOf(key: Line, value: TextLayoutResult) = room(key.text.length)
    }

    /**
     * [text] on one line in [style] as a field writes it: as wide as it is, or, within [width] pixels, ending in an
     * ellipsis where it is longer; at least [least] pixels wide, which what is not written from the left stands in. Never
     * wrapped, and written as it is given.
     */
    internal fun line(text: AnnotatedString, style: TextStyle, width: Int = Constraints.Infinity, least: Int = 0): TextLayoutResult {
        val asked = Line(text, style, width.coerceAtLeast(0), least)
        lines[asked]?.takeUnless { it.stale }?.let { return it }
        val laid = if (width == Constraints.Infinity) measurer.measure(text, style, maxLines = 1, softWrap = false, constraints = Constraints(minWidth = least), skipCache = true)
        else measurer.measure(text, style, TextOverflow.Ellipsis, softWrap = false, maxLines = 1, constraints = Constraints(minWidth = least, maxWidth = asked.width), skipCache = true)
        return laid.also { lines.put(asked, it) }
    }

    internal fun line(text: String, style: TextStyle, width: Int = Constraints.Infinity): TextLayoutResult = line(AnnotatedString(text), style, width)

    /**
     * [text] laid out as a [Label] lays it out in [style] within [width] pixels: on [maxLines] lines, as many as fit in
     * [height] pixels, ending in an ellipsis where it is longer, with its signs drawn from Toolkit Symbols.
     */
    fun layout(text: String, style: TextStyle, width: Int, maxLines: Int = 1, height: Int = Constraints.Infinity): TextLayoutResult =
        layout(text, style, width, maxLines, height, least = 0)

    /** As [layout], at least [least] pixels wide, which what is not written from the left stands in. */
    internal fun layout(text: String, style: TextStyle, width: Int, maxLines: Int, height: Int, least: Int): TextLayoutResult {
        val asked = Asked(text, style, width.coerceAtLeast(0), maxLines, height.coerceAtLeast(0), least)
        made[asked]?.takeUnless { it.stale }?.let { return it }
        return measurer.measure(
            signed(text) ?: AnnotatedString(text), style, TextOverflow.Ellipsis, softWrap = true, maxLines = maxLines,
            constraints = Constraints(minWidth = least, maxWidth = asked.width, maxHeight = asked.height),
            skipCache = true,
        ).also { made.put(asked, it) }
    }
}

/** Whether a font it was laid out in has come since, as a page's fonts do: it is laid out again then. */
internal val TextLayoutResult.stale: Boolean get() = multiParagraph.intrinsics.hasStaleResolvedFonts

/** Words laid out once and drawn as often as they show, keeping the [kept] last used. */
@Composable
fun rememberDrawnLabels(kept: Int = 256): DrawnLabels {
    val measurer = rememberTextMeasurer(0)
    return remember(measurer, kept) { DrawnLabels(measurer, kept) }
}

/**
 * [text] as a [Label] lays it out on one line within [width] pixels: laid out as wide as it is, so one layout serves
 * every width it fits in, and within [width], ending in an ellipsis, only where it is wider.
 */
internal fun DrawnLabels.within(text: String, style: TextStyle, width: Int): TextLayoutResult {
    val whole = layout(text, style, Constraints.Infinity)
    return if (whole.size.width <= width && whole.lineCount == 1) whole else layout(text, style, width)
}

/** The words the fields and labels of one theme lay out once between them, laid out at [density] in [direction]. */
internal class FieldWords(val density: androidx.compose.ui.unit.Density, val direction: androidx.compose.ui.unit.LayoutDirection, val words: DrawnLabels)

/**
 * A field's text and its unit, which an inspector's many fields show alike ("0", "1", "m"), and the words of a [Label]
 * are laid out once for the theme they are in ([EditorTheme] provides them).
 */
internal val LocalFieldWords = androidx.compose.runtime.staticCompositionLocalOf<FieldWords?> { null }

/**
 * The words a field here lays out through: its theme's, or its own where it is drawn at another density, in another
 * direction or in no theme.
 */
@Composable
internal fun fieldWords(): DrawnLabels = sharedWords() ?: rememberDrawnLabels()

/** The words of the theme here; null where it is drawn at another density, in another direction or in no theme. */
@Composable
internal fun sharedWords(): DrawnLabels? {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    return LocalFieldWords.current?.takeIf { it.density == density && it.direction == direction }?.words
}
