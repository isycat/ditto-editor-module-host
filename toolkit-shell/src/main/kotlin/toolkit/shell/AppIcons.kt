package toolkit.shell

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO

/**
 * Apps' icons in the systems' own files: Windows' .ico and macOS's .icns, for the program's own apps, their web pages and
 * the apps and games projects export, and an image drawn at an icon's size ([scaled]).
 */
object AppIcons {
    /**
     * How much of its square an icon's glyph spans: its ink's longer side, as a fraction of the square's, as the system's
     * own app icons fill theirs.
     */
    const val FILL = 0.94

    /** The .icns image types and their sizes in pixels: 16 to 512 points, at one and two pixels a point. */
    val ICNS_TYPES = listOf(
        "icp4" to 16, "ic11" to 32, "icp5" to 32, "ic12" to 64, "ic07" to 128, "ic13" to 256,
        "ic08" to 256, "ic14" to 512, "ic09" to 512, "ic10" to 1024,
    )

    /**
     * A macOS icon (.icns) of [draw]'s image at every size Finder and the Dock ask for, each a PNG under its type: the
     * file's length, then each image's type, length and PNG, all big-endian. Null where [draw] gives no image at a size.
     */
    /**
     * [image] drawn [size] pixels square, as an icon of that size: its longer side across the square, centred, clear
     * round it, and made smaller in halves before the last step, so it keeps its detail rather than shimmering.
     */
    fun scaled(image: BufferedImage, size: Int): BufferedImage {
        require(size > 0) { "an icon cannot be $size pixels" }
        var from = image
        // Halve while more than twice the size: bilinear steps of a half sample every pixel.
        val longest = maxOf(image.width, image.height)
        var reach = longest
        while (reach >= size * 2) {
            reach /= 2
            from = drawn(from, maxOf(1, from.width / 2), maxOf(1, from.height / 2), 0, 0, maxOf(1, from.width / 2), maxOf(1, from.height / 2))
        }
        val width = maxOf(1, Math.round(image.width.toDouble() * size / longest).toInt())
        val height = maxOf(1, Math.round(image.height.toDouble() * size / longest).toInt())
        return drawn(from, size, size, (size - width) / 2, (size - height) / 2, width, height)
    }

    private fun drawn(from: BufferedImage, width: Int, height: Int, x: Int, y: Int, w: Int, h: Int): BufferedImage {
        val to = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val graphics = to.createGraphics()
        try {
            graphics.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            graphics.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING, java.awt.RenderingHints.VALUE_RENDER_QUALITY)
            graphics.drawImage(from, x, y, w, h, null)
        } finally {
            graphics.dispose()
        }
        return to
    }

    /** A Windows icon (.ico) of [images], each a PNG, as Windows reads them from Vista on and browsers read a favicon. */
    fun ico(images: List<BufferedImage>): ByteArray {
        val pngs = images.map { image -> ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray() }
        val header = 6 + 16 * images.size
        val out = ByteBuffer.allocate(header + pngs.sumOf { it.size }).order(ByteOrder.LITTLE_ENDIAN)
        out.putShort(0).putShort(1).putShort(images.size.toShort())
        var offset = header
        for ((image, png) in images.zip(pngs)) {
            // 256 is written as 0, as the format has one byte for it.
            out.put((image.width % 256).toByte()).put((image.height % 256).toByte()).put(0).put(0)
            out.putShort(1).putShort(32).putInt(png.size).putInt(offset)
            offset += png.size
        }
        pngs.forEach(out::put)
        return out.array()
    }

    fun icns(draw: (Int) -> BufferedImage?): ByteArray? {
        val drawn = HashMap<Int, ByteArray>()
        val images = ICNS_TYPES.map { (type, size) ->
            val png = drawn.getOrPut(size) {
                val image = draw(size) ?: return null
                ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
            }
            type to png
        }
        val out = ByteBuffer.allocate(8 + images.sumOf { 8 + it.second.size }).order(ByteOrder.BIG_ENDIAN)
        out.put("icns".toByteArray(Charsets.US_ASCII)).putInt(out.capacity())
        for ((type, png) in images) out.put(type.toByteArray(Charsets.US_ASCII)).putInt(8 + png.size).put(png)
        return out.array()
    }
}
