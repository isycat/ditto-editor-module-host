package toolkit.shell

import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertEquals

class AppIconsScaledTest {
    @Test
    fun anImageIsDrawnSquareAtTheIconsSizeItsLongerSideAcrossAndClearRoundIt() {
        val wide = BufferedImage(1024, 512, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until 512) for (x in 0 until 1024) wide.setRGB(x, y, if (x < 512) 0xFFFF0000.toInt() else 0xFF0000FF.toInt())
        val icon = AppIcons.scaled(wide, 32)
        assertEquals(32 to 32, icon.width to icon.height)
        assertEquals(0, icon.getRGB(16, 2) ushr 24, "clear above")
        assertEquals(0xFFFF0000.toInt(), icon.getRGB(4, 16), "the left half red")
        assertEquals(0xFF0000FF.toInt(), icon.getRGB(27, 16), "the right half blue")
        val small = AppIcons.scaled(BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB).also { it.setRGB(0, 0, -1) }, 256)
        assertEquals(256 to 256, small.width to small.height, "a smaller image is drawn larger")
    }
}
