package com.isycat.editormodule.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.isUnspecified
import androidx.compose.ui.graphics.asSkiaPath
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil

/**
 * An app's window icon: its own [icon] in [tint], its accent, on no background, filling its square as the system's own
 * app icons do ([toolkit.shell.APP_ICON_FILL]), sharp at whatever size the window manager draws it.
 *
 * It needs no composition, so a window can wear it before its first frame. Nor does making it need Compose's graphics,
 * which are registered only as the first window is made: a program makes it before that. It draws [icon] as Compose's vector painter
 * does, to the pixel: the vector at its drawn size into an image of whole pixels, which is then drawn in [tint].
 */
fun appIconPainter(icon: ImageVector, tint: Color): Painter = AppIconPainter(icon, tint)

private class AppIconPainter(private val icon: ImageVector, private val color: Color) : Painter() {
    // Made as it is first drawn: both take Compose's graphics, which are not registered yet where a program makes its icon.
    private val tint by lazy(LazyThreadSafetyMode.NONE) { ColorFilter.tint(color) }
    private val bounds by lazy(LazyThreadSafetyMode.NONE) { icon.inkBounds() }
    private val paths = HashMap<VectorPath, Path>()
    private val clips = HashMap<VectorGroup, Path>()

    /**
     * An icon drawn in one solid colour is kept as its coverage alone, which the tint colours, as Compose's vector keeps
     * it: the same pixels to the bit, which a full-colour image's premultiplied channels round differently where faint.
     */
    private val config = if (icon.oneColor()) ImageBitmapConfig.Alpha8 else ImageBitmapConfig.Argb8888

    override val intrinsicSize = Size(256f, 256f)

    override fun DrawScope.onDraw() {
        val side = size.minDimension
        // The glyph's ink spans FILL of the square, centred on it, on no background.
        val unit = FILL * side / maxOf(bounds.width, bounds.height)
        translate((side - bounds.width * unit) / 2 - bounds.left * unit, (side - bounds.height * unit) / 2 - bounds.top * unit) {
            val drawn = Size(icon.viewportWidth * unit, icon.viewportHeight * unit)
            val pixels = IntSize(ceil(drawn.width).toInt(), ceil(drawn.height).toInt())
            val image = ImageBitmap(pixels.width, pixels.height, config)
            CanvasDrawScope().draw(this, layoutDirection, Canvas(image), drawn) {
                drawRect(Color.Black, blendMode = BlendMode.Clear)
                // The vector's scale from its drawn size, as Compose's vector takes it, to the float.
                scale(drawn.width / icon.viewportWidth, drawn.height / icon.viewportHeight, pivot = Offset.Zero) { group(icon.root) }
            }
            drawImage(image, srcSize = pixels, colorFilter = tint)
        }
    }

    /** [group] as Compose's vector draws it: T(translation + pivot) R S T(-pivot), clipped to its clip path. */
    private fun DrawScope.group(group: VectorGroup) {
        // The root group's own transform and clip are not drawn, as Compose's vector draws none of them.
        val root = group === icon.root
        val clip = if (root || group.clipPathData.isEmpty()) null else clips.getOrPut(group) { group.clipPathData.toPath() }
        withTransform({
            if (!root) transform(Matrix().apply {
                translate(group.translationX + group.pivotX, group.translationY + group.pivotY)
                rotateZ(group.rotation)
                scale(group.scaleX, group.scaleY, 1f)
                translate(-group.pivotX, -group.pivotY)
            })
            if (clip != null) clipPath(clip)
        }) {
            for (node in group) when (node) {
                is VectorGroup -> group(node)
                is VectorPath -> path(node)
            }
        }
    }

    private fun DrawScope.path(path: VectorPath) {
        val outline = paths.getOrPut(path) { trimmed(path) }
        path.fill?.let { drawPath(outline, it, path.fillAlpha) }
        path.stroke?.let { drawPath(outline, it, path.strokeAlpha, Stroke(path.strokeLineWidth, path.strokeLineMiter, path.strokeLineCap, path.strokeLineJoin)) }
    }

    /** [path]'s outline, cut to its trim as Compose's vector cuts it. */
    private fun trimmed(path: VectorPath): Path {
        val whole = path.pathData.toPath().apply { fillType = path.pathFillType }
        if (path.trimPathStart == 0f && path.trimPathEnd == 1f) return whole
        val measure = PathMeasure().apply { setPath(whole, false) }
        val length = measure.length
        val start = ((path.trimPathStart + path.trimPathOffset) % 1f) * length
        val end = ((path.trimPathEnd + path.trimPathOffset) % 1f) * length
        return Path().apply {
            fillType = path.pathFillType
            if (start > end) {
                addPath(Path().also { measure.getSegment(start, length, it, true) })
                addPath(Path().also { measure.getSegment(0f, end, it, true) })
            } else {
                measure.getSegment(start, end, this, true)
            }
        }
    }
}

/**
 * Whether every path of [this] is drawn in solid colours of one hue (alpha aside), as Compose's vector asks before keeping
 * it as coverage alone.
 */
private fun ImageVector.oneColor(): Boolean {
    var color: Color? = null
    fun visit(group: VectorGroup): Boolean = group.all { node ->
        when (node) {
            is VectorGroup -> visit(node)
            is VectorPath -> listOfNotNull(node.fill, node.stroke).all { brush ->
                brush is SolidColor && (brush.value.isUnspecified || brush.value.copy(alpha = 1f).let { hue -> (color ?: hue.also { color = it }) == hue })
            }
        }
    }
    return visit(root) && color != null
}

/** How much of its square an app icon's glyph spans, as the system's own icons fill theirs. */
internal val FILL = toolkit.shell.APP_ICON_FILL.toFloat()

/**
 * The bounds of what [this] draws, in its viewport's measure: each path's exact outline, half its stroke's width round it.
 * Exact for round-capped, round-joined lines in untransformed groups, as the interface's icons are drawn.
 */
internal fun ImageVector.inkBounds(): Rect {
    var bounds: Rect? = null
    fun visit(group: VectorGroup) {
        for (node in group) when (node) {
            is VectorGroup -> visit(node)
            is VectorPath -> {
                val outline = node.pathData.toPath().asSkiaPath().computeTightBounds()
                val pad = if (node.stroke != null) node.strokeLineWidth / 2 else 0f
                val ink = Rect(outline.left - pad, outline.top - pad, outline.right + pad, outline.bottom + pad)
                bounds = bounds?.let { Rect(minOf(it.left, ink.left), minOf(it.top, ink.top), maxOf(it.right, ink.right), maxOf(it.bottom, ink.bottom)) } ?: ink
            }
        }
    }
    visit(root)
    return bounds ?: Rect(0f, 0f, viewportWidth, viewportHeight)
}
