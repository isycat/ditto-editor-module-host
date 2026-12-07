package toolkit.ui

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/** A drawn image's pixels, copied whole, are the bytes Compose's own conversion makes of it. */
class DrawnImagesTest {
    private fun drawn(size: Int) = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB).also { image ->
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        // Soft edges and part-clear pixels, where premultiplying or the byte order would show.
        g.color = Color(0x90, 0x85, 0xE9, 0xB0)
        g.fill(Ellipse2D.Double(size * 0.1, size * 0.2, size * 0.7, size * 0.5))
        g.color = Color(0x20, 0xF0, 0x40)
        g.fillRect(0, 0, size / 4, size / 3)
        g.dispose()
    }

    private fun bytes(image: androidx.compose.ui.graphics.ImageBitmap) = image.asSkiaBitmap().readPixels()!!

    @Test
    fun theBytesAreComposesOwn() {
        for (size in listOf(1, 17, 256)) {
            val image = drawn(size)
            assertContentEquals(bytes(image.toComposeImageBitmap()), bytes(image.toImageBitmap()), "at $size pixels")
        }
    }

    @Test
    fun aPartOfAnImageIsCopiedAsComposeDoes() {
        val part = drawn(64).getSubimage(8, 4, 30, 20)
        val made = part.toImageBitmap()
        assertEquals(30, made.width)
        assertContentEquals(bytes(part.toComposeImageBitmap()), bytes(made))
    }
}
