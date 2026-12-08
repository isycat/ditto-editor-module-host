package com.isycat.editormodule.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import java.awt.image.BufferedImage

/**
 * An app's window icon: its own icon in [tint], its accent, on no background, filling its square as the system's own
 * app icons do, sharp at whatever size the window manager draws it.
 */
@Composable
fun appIcon(icon: ImageVector, tint: Color): Painter {
    val vector = rememberVectorPainter(icon)
    return remember(vector, tint) {
        val bounds = icon.inkBounds()
        object : Painter() {
            override val intrinsicSize = Size(256f, 256f)

            override fun DrawScope.onDraw() {
                val side = size.minDimension
                // The glyph's ink spans FILL of the square, centred on it, on no background.
                val unit = FILL * side / maxOf(bounds.width, bounds.height)
                translate((side - bounds.width * unit) / 2 - bounds.left * unit, (side - bounds.height * unit) / 2 - bounds.top * unit) {
                    with(vector) {
                        draw(Size(icon.viewportWidth * unit, icon.viewportHeight * unit), colorFilter = ColorFilter.tint(tint))
                    }
                }
            }
        }
    }
}

/** How much of its square an app icon's glyph spans, as the system's own icons fill theirs. */
private val FILL = toolkit.shell.AppIcons.FILL.toFloat()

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

/** An app's icon as images, for its launcher. */
object AppIcons {
    /** [icon] in [tint] drawn as its window wears it ([appIcon]), [size] pixels square, clear round its glyph. */
    fun render(icon: ImageVector, size: Int, tint: Color): BufferedImage {
        val scene = ImageComposeScene(size, size) { Image(appIcon(icon, tint), contentDescription = null, Modifier.fillMaxSize()) }
        try {
            return scene.render().toComposeImageBitmap().toAwtImage()
        } finally {
            scene.close()
        }
    }
}
