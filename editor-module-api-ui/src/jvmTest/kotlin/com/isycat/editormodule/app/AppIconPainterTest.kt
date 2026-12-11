package com.isycat.editormodule.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import kotlin.test.Test
import kotlin.test.assertEquals

class AppIconPainterTest {
    @Test
    fun itDrawsAsTheVectorPainterDoesToThePixel() {
        val tint = Color(0xFF4F8CFF)
        for (icon in icons) for (size in listOf(16, 24, 32, 48, 64, 128, 256)) {
            val painted = draw(size) { Image(vectorPainterIcon(icon, tint), null, Modifier.fillMaxSize()) }
            val direct = draw(size) { Image(appIconPainter(icon, tint), null, Modifier.fillMaxSize()) }
            var differ = 0
            var sample = ""
            for (y in 0 until size) for (x in 0 until size) if (painted.getRGB(x, y) != direct.getRGB(x, y)) {
                if (differ++ < 4) sample += " (%d,%d) %08x vs %08x".format(x, y, painted.getRGB(x, y), direct.getRGB(x, y))
            }
            assertEquals(0, differ, "${icon.name} at $size:$sample")
        }
    }

    /** Every icon the interface draws, which programs take theirs from. */
    private val icons = toolkit.ui.Icons::class.java.methods
        .filter { it.parameterCount == 0 && it.returnType == ImageVector::class.java }
        .map { it.invoke(toolkit.ui.Icons) as ImageVector }

    private fun draw(size: Int, content: @Composable () -> Unit): java.awt.image.BufferedImage {
        val scene = ImageComposeScene(size, size, content = content)
        try { return scene.render().toComposeImageBitmap().toAwtImage() } finally { scene.close() }
    }

    /** The window icon as Compose's own vector painter draws it, which [appIconPainter] must match to the pixel. */
    @Composable
    private fun vectorPainterIcon(icon: ImageVector, tint: Color): Painter {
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
}
