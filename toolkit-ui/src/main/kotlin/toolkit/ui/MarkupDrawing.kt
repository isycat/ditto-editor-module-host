package toolkit.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Draws marks in a picture's own pixels: on the card under its scale, and into the picture as a report is filed
 * ([flatten]), the same code both times, so what is filed is what was seen. [measurer] lays text out at one pixel a
 * unit; [pixelated] is the picture averaged over squares [block] pixels wide, made off the interface's thread.
 */
class MarkupDrawing(
    private val picture: org.jetbrains.skia.Bitmap,
    private val measurer: TextMeasurer,
    val block: Int,
) {
    private val image: ImageBitmap = picture.asComposeImageBitmap()

    /** The picture in squares of [block] pixels, each their average; made once, on whichever thread asks first. */
    private val pixelatedMade = lazy(LazyThreadSafetyMode.SYNCHRONIZED) { averaged(picture, block) }
    private val pixelated: ImageBitmap by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { pixelatedMade.value.asComposeImageBitmap() }

    /** Lets go of the pixelated picture, where it was made; the picture itself is its owner's. */
    fun close() {
        if (pixelatedMade.isInitialized()) pixelatedMade.value.close()
    }

    /** Makes the pixelated picture now, where it is not made yet: off the interface's thread, so the first pixelate draws at once. */
    fun makePixelated() {
        pixelated
    }

    /** [mark] with its laid-out size, where it is text whose words or height changed; others as they are. */
    fun fitted(mark: Mark): Mark = if (mark is TextMark) {
        val laid = layout(mark)
        mark.copy(size = Size(max(laid.size.width.toFloat(), mark.width * 0.5f), laid.size.height.toFloat()))
    } else mark

    private fun layout(mark: TextMark): TextLayoutResult = measurer.measure(
        AnnotatedString(mark.text.ifEmpty { " " }),
        TextStyle(
            color = mark.colour, fontSize = mark.width.sp, fontWeight = FontWeight.SemiBold,
            // A dark shadow, light under black words, so the words read on any picture.
            shadow = Shadow(if (mark.colour.luminance() > 0.05f) Color.Black.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.8f), Offset(0f, mark.width / 16), mark.width / 8),
        ),
        constraints = Constraints(),
        density = UNIT,
    )

    /** Draws [marks] in picture pixels, bottom first, leaving out the one of id [skip] (text being typed, drawn by its field). */
    fun DrawScope.marks(marks: List<Mark>, skip: Int? = null) {
        for (mark in marks) if (mark.id != skip) mark(mark)
    }

    private fun DrawScope.mark(mark: Mark) {
        when (mark) {
            is BoxMark -> when (mark.kind) {
                MarkKind.RECTANGLE -> drawRect(mark.colour, mark.area.topLeft, mark.area.size, style = Stroke(mark.width, join = StrokeJoin.Miter))
                MarkKind.ELLIPSE -> drawOval(mark.colour, mark.area.topLeft, mark.area.size, style = Stroke(mark.width))
                MarkKind.REDACT -> drawRect(mark.colour.copy(alpha = 1f), mark.area.topLeft, mark.area.size)
                else -> pixelate(mark)
            }
            is ArrowMark -> arrow(mark)
            is LineMark -> line(mark)
            is TextMark -> drawText(layout(mark), topLeft = mark.at)
        }
    }

    /** The area in squares of [block], laid on the picture's own grid so a move never shimmers, cut to the area. */
    private fun DrawScope.pixelate(mark: BoxMark) {
        val area = mark.area
        val left = max(0, floor(area.left / block).toInt())
        val top = max(0, floor(area.top / block).toInt())
        val right = min(pixelated.width, ceil(area.right / block).toInt())
        val bottom = min(pixelated.height, ceil(area.bottom / block).toInt())
        if (right <= left || bottom <= top) return
        clipRect(area.left, area.top, area.right, area.bottom) {
            drawImage(
                pixelated, IntOffset(left, top), IntSize(right - left, bottom - top),
                IntOffset(left * block, top * block), IntSize((right - left) * block, (bottom - top) * block),
                filterQuality = FilterQuality.None,
            )
        }
    }

    private fun DrawScope.arrow(mark: ArrowMark) {
        val d = mark.to - mark.from
        val length = hypot(d.x, d.y)
        if (length < 0.5f) return
        val along = d / length
        val across = Offset(-along.y, along.x)
        val head = min(mark.headLength, length)
        // The line stops inside the head, so its square end never shows past the head's sides.
        drawLine(mark.colour, mark.from, mark.to - along * (head * 0.6f), mark.width, StrokeCap.Round)
        val base = mark.to - along * head
        val path = Path().apply {
            moveTo(mark.to.x, mark.to.y)
            lineTo(base.x + across.x * head * 0.5f, base.y + across.y * head * 0.5f)
            lineTo(base.x - across.x * head * 0.5f, base.y - across.y * head * 0.5f)
            close()
        }
        drawPath(path, mark.colour)
    }

    private fun DrawScope.line(mark: LineMark) {
        val colour = if (mark.kind == MarkKind.HIGHLIGHTER) mark.colour.copy(alpha = HIGHLIGHTER_ALPHA) else mark.colour
        val points = mark.points
        if (points.size == 1) {
            drawCircle(colour, mark.width / 2, points[0])
            return
        }
        // Through the midpoints, each point a curve's control: smooth, and one path, so a highlighter crossing itself is no darker.
        val path = Path().apply {
            moveTo(points[0].x, points[0].y)
            for (i in 1 until points.size - 1) {
                val mid = (points[i] + points[i + 1]) / 2f
                quadraticTo(points[i].x, points[i].y, mid.x, mid.y)
            }
            lineTo(points.last().x, points.last().y)
        }
        drawPath(path, colour, style = Stroke(mark.width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }

    /** The picture with [marks] drawn into it, at its own size. On the interface's thread: text is laid out as the card lays it. */
    fun flatten(marks: List<Mark>): org.jetbrains.skia.Bitmap {
        val out = ImageBitmap(picture.width, picture.height)
        CanvasDrawScope().draw(UNIT, LayoutDirection.Ltr, Canvas(out), Size(picture.width.toFloat(), picture.height.toFloat())) {
            drawImage(image)
            marks(marks)
        }
        return out.asSkiaBitmap().apply { setImmutable() }
    }

    private companion object {
        val UNIT = Density(1f)
        const val HIGHLIGHTER_ALPHA = 0.42f
    }
}

/** [picture] averaged over squares [block] pixels wide, one pixel a square; the last row and column of squares take what is left. */
internal fun averaged(picture: org.jetbrains.skia.Bitmap, block: Int): org.jetbrains.skia.Bitmap {
    val width = picture.width
    val height = picture.height
    val info = org.jetbrains.skia.ImageInfo.makeN32Premul(width, height)
    val bytes = checkNotNull(picture.readPixels(info, width * 4, 0, 0)) { "the picture's pixels could not be read" }
    val columns = (width + block - 1) / block
    val rows = (height + block - 1) / block
    val out = ByteArray(columns * rows * 4)
    val sums = LongArray(columns * 4)
    for (row in 0 until rows) {
        sums.fill(0)
        val y0 = row * block
        val y1 = min(height, y0 + block)
        for (y in y0 until y1) {
            var at = y * width * 4
            for (x in 0 until width) {
                val s = (x / block) * 4
                sums[s] += bytes[at].toLong() and 0xFF
                sums[s + 1] += bytes[at + 1].toLong() and 0xFF
                sums[s + 2] += bytes[at + 2].toLong() and 0xFF
                sums[s + 3] += bytes[at + 3].toLong() and 0xFF
                at += 4
            }
        }
        for (column in 0 until columns) {
            val count = (min(width, (column + 1) * block) - column * block).toLong() * (y1 - y0)
            val o = (row * columns + column) * 4
            for (c in 0 until 4) out[o + c] = ((sums[column * 4 + c] + count / 2) / count).toByte()
        }
    }
    val small = org.jetbrains.skia.ImageInfo.makeN32Premul(columns, rows)
    return org.jetbrains.skia.Bitmap().apply {
        allocPixels(small)
        installPixels(small, out, columns * 4)
        setImmutable()
    }
}
