package toolkit.shell

import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO

/**
 * Generates folded-corner light document icons carrying a program's borderless transparent mark, for OS file managers
 * when a preview thumbnail is unavailable (list views, small icons, un-cached files): `.ico` for Windows, `.icns` for
 * macOS, and hicolor `.png` sets for Linux.
 */
object DocumentIcons {
    /** Standard sizes embedded in a Windows document `.ico`. */
    val ICO_SIZES: List<Int> = listOf(16, 24, 32, 48, 64, 128, 256)

    /** Standard freedesktop hicolor icon-theme sizes for Linux MIME type icons. */
    val LINUX_SIZES: List<Int> = listOf(16, 24, 32, 48, 64, 128, 256)

    /** Fraction of the page width occupied by the transparent mark's longest trimmed side. */
    const val DEFAULT_MARK_SCALE: Double = 0.76

    private val PAPER_TOP = Color(0xFA, 0xFA, 0xFE)
    private val PAPER_BOTTOM = Color(0xED, 0xEC, 0xF6)
    private val FOLD_FILL = Color(0xD8, 0xD6, 0xE8)
    private val BORDER_COLOR = Color(0xB8, 0xB5, 0xCC)
    private const val SHADOW_RGB = 0x1D1C28

    /**
     * Renders [mark] (a borderless transparent PNG) onto a light folded-corner document sheet at [size] pixels square,
     * supersampled at small sizes so 16px/24px/32px file-manager icons stay sharp.
     */
    fun render(mark: BufferedImage, size: Int, markScale: Double = DEFAULT_MARK_SCALE): BufferedImage {
        require(size > 0) { "a document icon cannot be $size pixels" }
        val trimmed = trimAlpha(mark)
        val ss = if (size <= 256) 4 else 1
        val s = size * ss
        val canvas = BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB_PRE)
        val g = canvas.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)

            val stroke = maxOf(1f * ss, s * 0.032f)
            val top = stroke * 0.5f
            val bottom = s - stroke * 0.5f
            val pageH = bottom - top
            val pageW = pageH * 0.80f
            val left = (s - pageW) * 0.5f
            val right = left + pageW
            val radius = s * 0.075f
            val fold = s * 0.23f

            val page = Path2D.Float().apply {
                moveTo(left + radius, top)
                lineTo(right - fold, top)
                lineTo(right, top + fold)
                lineTo(right, bottom - radius)
                quadTo(right, bottom, right - radius, bottom)
                lineTo(left + radius, bottom)
                quadTo(left, bottom, left, bottom - radius)
                lineTo(left, top + radius)
                quadTo(left, top, left + radius, top)
                closePath()
            }
            g.paint = GradientPaint(0f, top, PAPER_TOP, 0f, bottom, PAPER_BOTTOM)
            g.fill(page)

            val ear = Path2D.Float().apply {
                moveTo(right - fold, top)
                lineTo(right - fold, top + fold - radius * 0.35f)
                quadTo(right - fold, top + fold, right - fold + radius * 0.35f, top + fold)
                lineTo(right, top + fold)
                closePath()
            }
            g.color = FOLD_FILL
            g.fill(ear)

            g.color = BORDER_COLOR
            g.stroke = BasicStroke(stroke, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(page)
            g.draw(ear)

            val available = pageW * markScale
            val scale = available / maxOf(trimmed.width, trimmed.height)
            val mw = maxOf(1, Math.round(trimmed.width * scale).toInt())
            val mh = maxOf(1, Math.round(trimmed.height * scale).toInt())
            val scaledMark = scaleDown(trimmed, mw, mh)
            val ox = Math.round(left + (pageW - mw) * 0.5f)
            val oy = Math.round(top + fold * 0.38f + (pageH - fold * 0.38f - mh) * 0.5f)

            val shadowPad = maxOf(2, Math.round(s * 0.025f))
            val dy = maxOf(1, Math.round(s * 0.012f))
            val shadow = dropShadow(scaledMark, shadowPad, 0.28f)
            g.drawImage(shadow, ox - shadowPad, oy - shadowPad + dy, null)
            g.drawImage(scaledMark, ox, oy, null)
        } finally {
            g.dispose()
        }
        return if (ss == 1) toArgb(canvas) else scaleDown(canvas, size, size)
    }

    /** Multi-resolution Windows `.ico` bytes of the light folded-page document icon for [mark]. */
    fun ico(mark: BufferedImage, markScale: Double = DEFAULT_MARK_SCALE): ByteArray =
        AppIcons.ico(ICO_SIZES.map { render(mark, it, markScale) })

    /** Multi-resolution macOS `.icns` bytes of the light folded-page document icon for [mark]. */
    fun icns(mark: BufferedImage, markScale: Double = DEFAULT_MARK_SCALE): ByteArray =
        checkNotNull(AppIcons.icns { size -> render(mark, size, markScale) })

    /** PNG bytes of the light folded-page document icon for [mark] at [size] pixels square. */
    fun png(mark: BufferedImage, size: Int = 512, markScale: Double = DEFAULT_MARK_SCALE): ByteArray =
        ByteArrayOutputStream().also { ImageIO.write(render(mark, size, markScale), "png", it) }.toByteArray()

    /**
     * Writes `<baseName>-doc.ico`, `<baseName>-doc.icns`, and `<baseName>-doc.png` into [directory].
     */
    fun writeAll(mark: BufferedImage, directory: Path, baseName: String, markScale: Double = DEFAULT_MARK_SCALE) {
        Files.createDirectories(directory)
        Files.write(directory.resolve("$baseName-doc.ico"), ico(mark, markScale))
        Files.write(directory.resolve("$baseName-doc.icns"), icns(mark, markScale))
        Files.write(directory.resolve("$baseName-doc.png"), png(mark, 512, markScale))
    }

    private fun trimAlpha(image: BufferedImage): BufferedImage {
        var minX = image.width
        var minY = image.height
        var maxX = -1
        var maxY = -1
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                if (((image.getRGB(x, y) ushr 24) and 0xFF) > 8) {
                    if (x < minX) minX = x
                    if (y < minY) minY = y
                    if (x > maxX) maxX = x
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < minX || maxY < minY) return image
        val box = Rectangle(minX, minY, maxX - minX + 1, maxY - minY + 1)
        return image.getSubimage(box.x, box.y, box.width, box.height)
    }

    private fun scaleDown(src: BufferedImage, targetW: Int, targetH: Int): BufferedImage {
        var cur = BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_ARGB_PRE).also { dst ->
            val g = dst.createGraphics()
            try {
                g.drawImage(src, 0, 0, null)
            } finally {
                g.dispose()
            }
        }
        while (cur.width / 2 >= targetW && cur.height / 2 >= targetH) {
            val nw = maxOf(targetW, cur.width / 2)
            val nh = maxOf(targetH, cur.height / 2)
            cur = drawScaled(cur, nw, nh, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        }
        return toArgb(drawScaled(cur, targetW, targetH, RenderingHints.VALUE_INTERPOLATION_BICUBIC))
    }

    private fun drawScaled(src: BufferedImage, w: Int, h: Int, interpolation: Any): BufferedImage =
        BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE).also { next ->
            val g = next.createGraphics()
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interpolation)
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
                g.drawImage(src, 0, 0, w, h, null)
            } finally {
                g.dispose()
            }
        }

    private fun toArgb(src: BufferedImage): BufferedImage =
        BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_ARGB).also { out ->
            val g = out.createGraphics()
            try {
                g.drawImage(src, 0, 0, null)
            } finally {
                g.dispose()
            }
        }

    private fun dropShadow(mark: BufferedImage, pad: Int, alphaScale: Float): BufferedImage {
        val w = mark.width + pad * 2
        val h = mark.height + pad * 2
        val silhouette = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until mark.height) {
            for (x in 0 until mark.width) {
                val a = (mark.getRGB(x, y) ushr 24) and 0xFF
                val sa = minOf(255, Math.round(a * alphaScale))
                silhouette.setRGB(x + pad, y + pad, (sa shl 24) or SHADOW_RGB)
            }
        }
        val radius = maxOf(1, pad / 2)
        return boxBlur(boxBlur(silhouette, radius), radius)
    }

    private fun boxBlur(src: BufferedImage, radius: Int): BufferedImage {
        val w = src.width
        val h = src.height
        val pixels = src.getRGB(0, 0, w, h, null, 0, w)
        val tmp = IntArray(w * h)
        val out = IntArray(w * h)
        val div = radius * 2 + 1
        for (y in 0 until h) {
            val row = y * w
            var sumA = 0
            for (i in -radius..radius) sumA += (pixels[row + i.coerceIn(0, w - 1)] ushr 24) and 0xFF
            for (x in 0 until w) {
                tmp[row + x] = ((sumA / div) shl 24) or SHADOW_RGB
                sumA += ((pixels[row + (x + radius + 1).coerceAtMost(w - 1)] ushr 24) and 0xFF) -
                    ((pixels[row + (x - radius).coerceAtLeast(0)] ushr 24) and 0xFF)
            }
        }
        for (x in 0 until w) {
            var sumA = 0
            for (i in -radius..radius) sumA += (tmp[i.coerceIn(0, h - 1) * w + x] ushr 24) and 0xFF
            for (y in 0 until h) {
                out[y * w + x] = ((sumA / div) shl 24) or SHADOW_RGB
                sumA += ((tmp[(y + radius + 1).coerceAtMost(h - 1) * w + x] ushr 24) and 0xFF) -
                    ((tmp[(y - radius).coerceAtLeast(0) * w + x] ushr 24) and 0xFF)
            }
        }
        return BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).also { it.setRGB(0, 0, w, h, out, 0, w) }
    }
}
