package toolkit.ui

import java.awt.Image
import java.awt.Toolkit
import java.awt.image.BufferedImage
import java.awt.image.MemoryImageSource
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** A picture as AWT's clipboard gives one, made into a PNG. */
class ClipboardPictureTest {
    // A clear pixel, one half seen, two opaque ones.
    private val pixels = listOf(0x00000000, 0x80ff0000.toInt(), 0xff00ff00.toInt(), 0xff0000ff.toInt())

    @Test
    fun aBufferedPictureKeepsItsPixels() {
        val picture = BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB)
        picture.setRGB(0, 0, 2, 2, pixels.toIntArray(), 0, 2)
        assertEquals(pixels, read(picture))
    }

    // As macOS gives it.
    @Test
    fun aPictureStillToBeLoadedIsLoadedWhole() =
        assertEquals(pixels, read(Toolkit.getDefaultToolkit().createImage(MemoryImageSource(2, 2, pixels.toIntArray(), 0, 2))))

    private fun read(picture: Image): List<Int> {
        val read = ImageIO.read(assertNotNull(picture.png()).inputStream())
        return read.getRGB(0, 0, 2, 2, null, 0, 2).toList()
    }
}
