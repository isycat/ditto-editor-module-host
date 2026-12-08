package com.isycat.editormodule.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppIconsTest {
    /** A glyph drawn small and off centre on its 24-unit square, as icons drawn for menus are. */
    private val glyph = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(addPathNodes("M6 8v10M6 8h8"), stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round).build()

    @Test
    fun aGlyphsInkIsItsOutlineAndHalfItsStroke() {
        val bounds = glyph.inkBounds()
        assertEquals(5f, bounds.left, 1e-4f)
        assertEquals(7f, bounds.top, 1e-4f)
        assertEquals(15f, bounds.right, 1e-4f)
        assertEquals(19f, bounds.bottom, 1e-4f)
    }

    @Test
    fun theGlyphFillsItsSquareCentredAtEverySize() {
        for (size in listOf(16, 24, 32, 48, 256)) {
            val image = AppIcons.render(glyph, size, toolkit.ui.EditorColors().accent)
            var left = size; var top = size; var right = -1; var bottom = -1
            for (y in 0 until size) for (x in 0 until size) {
                // The glyph's bounds, in pixels its line covers at least half; nothing else is drawn.
                if (image.getRGB(x, y) ushr 24 < 0x80) continue
                left = minOf(left, x); top = minOf(top, y); right = maxOf(right, x); bottom = maxOf(bottom, y)
            }
            val span = maxOf(right - left + 1, bottom - top + 1)
            assertTrue(abs(span - toolkit.shell.AppIcons.FILL * size) <= 1.5, "at $size the glyph spans $span")
            assertTrue(abs((left + right + 1) / 2.0 - size / 2.0) <= 1.0, "at $size the glyph is centred across ($left to $right)")
            assertTrue(abs((top + bottom + 1) / 2.0 - size / 2.0) <= 1.0, "at $size the glyph is centred down ($top to $bottom)")
        }
    }
}
