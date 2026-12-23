package toolkit.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.getTextLayoutResult
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.constrain
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * [text] on one line, ending in an ellipsis where it is longer, as Compose's own text element lays it out, draws it and
 * says it, its layout shared through [words] with everything that shows the same: what a [Label] is.
 */
internal data class SharedLine(val text: String, val style: TextStyle, val words: DrawnLabels) : ModifierNodeElement<SharedLineNode>() {
    override fun create() = SharedLineNode(text, style, words)

    override fun update(node: SharedLineNode) {
        node.text = text
        node.style = style
        node.words = words
    }
}

internal class SharedLineNode(var text: String, var style: TextStyle, var words: DrawnLabels) :
    Modifier.Node(), LayoutModifierNode, DrawModifierNode, SemanticsModifierNode {
    private var laid: TextLayoutResult? = null

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val laid = words.placed(text, style, constraints.minWidth, constraints.maxWidth)
        // Read here, so a font that comes later has it measured again.
        laid.stale
        val size = constraints.constrain(IntSize(laid.wide, laid.tall))
        this@SharedLineNode.laid = laid
        val placed = measurable.measure(Constraints.fixed(size.width, size.height))
        val baselines = mapOf<AlignmentLine, Int>(FirstBaseline to laid.firstBaseline.roundToInt(), LastBaseline to laid.lastBaseline.roundToInt())
        return layout(size.width, size.height, baselines) { placed.place(0, 0) }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int): Int =
        ceil(words.layout(text, style, Constraints.Infinity).multiParagraph.minIntrinsicWidth).toInt()

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int): Int =
        ceil(words.layout(text, style, Constraints.Infinity).multiParagraph.maxIntrinsicWidth).toInt()

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int): Int = words.placed(text, style, 0, width).tall

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int): Int = words.placed(text, style, 0, width).tall

    override fun ContentDrawScope.draw() {
        laid?.let { drawLabel(it, size) }
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        text = signed(this@SharedLineNode.text) ?: AnnotatedString(this@SharedLineNode.text)
        getTextLayoutResult { results -> laid?.let { results.add(it) } ?: false }
    }
}

private val TextLayoutResult.wide: Int get() = ceil(multiParagraph.width).toInt()
private val TextLayoutResult.tall: Int get() = ceil(multiParagraph.height).toInt()

/**
 * [text] as Compose's text element lays it out on one line between [least] and [most] pixels wide. Laid out as wide as
 * it is, so one layout serves every width it fits in; at the width asked for only where it is wider, or where the room
 * left over moves it, as words written from the right or centred are moved.
 */
internal fun DrawnLabels.placed(text: String, style: TextStyle, least: Int, most: Int): TextLayoutResult {
    // One of several lines ends in an ellipsis, wherever its first line ends.
    if (text.isNotEmpty() && '\n' !in text) {
        val whole = layout(text, style, Constraints.Infinity)
        if (whole.wide <= most && (least <= whole.wide || whole.fromLeft)) return whole
    }
    return layout(text, style, most, maxLines = 1, height = Constraints.Infinity, least = least)
}

/** Whether its line is written from its left edge, whatever room is left at its right. */
private val TextLayoutResult.fromLeft: Boolean
    get() = getParagraphDirection(0) == ResolvedTextDirection.Ltr &&
        layoutInput.style.textAlign.let { it == TextAlign.Unspecified || it == TextAlign.Start || it == TextAlign.Left }

/**
 * Draws [laid], a [Label]'s words, at this element's corner in the [room] it is given. Cut to it where they do not fit it,
 * as Compose's text is; where they end in an ellipsis, only Compose's text of several styles is cut, which one with signs
 * in it is ([signed]): others keep what of their letters, as g's tail, reaches out of the line.
 */
internal fun DrawScope.drawLabel(laid: TextLayoutResult, room: Size) {
    val cut = room.width < laid.multiParagraph.width || room.height < laid.multiParagraph.height ||
        laid.multiParagraph.didExceedMaxLines && laid.layoutInput.text.spanStyles.isNotEmpty()
    if (cut) clipRect(right = room.width, bottom = room.height) { write(laid) } else write(laid)
}

private fun DrawScope.write(laid: TextLayoutResult) = drawIntoCanvas { canvas ->
    val style = laid.layoutInput.style
    val shadow = style.shadow ?: Shadow.None
    val decoration = style.textDecoration ?: TextDecoration.None
    val brush = style.brush
    if (brush != null) laid.multiParagraph.paint(canvas, brush, style.alpha, shadow, decoration, style.drawStyle ?: Fill)
    else laid.multiParagraph.paint(canvas, if (style.color.isSpecified) style.color else Color.Black, shadow, decoration, style.drawStyle ?: Fill)
}
