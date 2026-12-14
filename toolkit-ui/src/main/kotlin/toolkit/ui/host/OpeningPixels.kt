package toolkit.ui.host

import java.awt.AWTEvent
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.WindowEvent
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.roundToInt

/**
 * What each window showed as it opened, as the system composites it ([WindowPrint]), read every [EVERY_MS] from the
 * moment it opens for [FOR_MS]: the share of its pixels that are light. A window that shows white before its first
 * frame shows it here, so a program's start reports it with its timings. Nothing is read until [watch] is called.
 */
object OpeningPixels {
    const val EVERY_MS = 8L
    const val FOR_MS = 1500L

    /** Each channel at least this bright counts a pixel as light: white or near it, never an interface's dark. */
    const val LIGHT = 0xC0

    /** One window's reads as it opened: [title], and each read's time from its opening and share of light pixels. */
    class Opening(val title: String) {
        val reads = ArrayList<Pair<Long, Double>>()
        /** Why the last read that failed did, as the window was not readable yet. */
        var failure: String? = null
        internal var lightest: BufferedImage? = null
        internal var first: BufferedImage? = null

        /** "<title>: <reads> reads in <ms> ms, the lightest <share>% light at <ms> ms", or what kept it from being read. */
        fun line(): String {
            val top = reads.maxByOrNull { it.second } ?: return "$title: not read (${failure ?: "closed at once"})"
            return String.format(java.util.Locale.ROOT, "%s: %d reads in %d ms, the lightest %.2f%% light at %d ms", title, reads.size, reads.last().first, top.second * 100, top.first)
        }
    }

    private val openings = ArrayList<Opening>()
    private var pictures: Path? = null
    private var watching = false

    /**
     * Reads every window as it opens from now on, keeping in [pictures], where given, each window's line ([Opening.line]), first read
     * and lightest read as `<n>.txt`, `<n>-first.png` and `<n>-lightest.png`.
     */
    @Synchronized
    fun watch(pictures: Path? = null) {
        if (watching) return
        watching = true
        this.pictures = pictures?.also(Files::createDirectories)
        Toolkit.getDefaultToolkit().addAWTEventListener({ event ->
            if (event.id == WindowEvent.WINDOW_OPENED) read((event as WindowEvent).window)
        }, AWTEvent.WINDOW_EVENT_MASK)
    }

    /** A line for each window opened since [watch], in the order they opened ([Opening.line]). */
    fun lines(): List<String> = synchronized(openings) { openings.toList() }.map { synchronized(it) { it.line() } }

    private fun read(window: Window) {
        val opening = Opening((window as? java.awt.Frame)?.title ?: (window as? java.awt.Dialog)?.title ?: window.name)
        val number = synchronized(openings) { openings += opening; openings.size }
        val opened = System.nanoTime()
        // On X11 the server keeps a window's pixels only once asked to (on Windows and macOS the system always does).
        if (X11WindowPixels.available) runCatching { X11WindowPixels.keep(window) }.onFailure { synchronized(opening) { opening.failure = it.message ?: it.toString() } }
        // Off the interface's thread, which the window's first frames are drawn on.
        Thread({
            while (window.isDisplayable) {
                val at = (System.nanoTime() - opened) / 1_000_000
                if (at > FOR_MS) break
                val scale = window.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
                val width = (window.width * scale).roundToInt()
                val height = (window.height * scale).roundToInt()
                // Not readable for a moment as it opens, as before X11 maps it: read again.
                val image = try {
                    WindowPrint.image(window, width, height)
                } catch (failure: Exception) {
                    synchronized(opening) { opening.failure = failure.message ?: failure.toString() }
                    Thread.sleep(EVERY_MS)
                    continue
                }
                val light = lightShare(image)
                synchronized(opening) {
                    if (opening.first == null) opening.first = image
                    if (light > (opening.reads.maxOfOrNull { it.second } ?: -1.0)) opening.lightest = image
                    opening.reads += at to light
                }
                Thread.sleep(EVERY_MS)
            }
            pictures?.let { directory ->
                synchronized(opening) {
                    Files.writeString(directory.resolve("$number.txt"), opening.line() + "\n")
                    opening.first?.let { javax.imageio.ImageIO.write(it, "png", directory.resolve("$number-first.png").toFile()) }
                    opening.lightest?.let { javax.imageio.ImageIO.write(it, "png", directory.resolve("$number-lightest.png").toFile()) }
                }
            }
        }, "opening pixels").apply { isDaemon = true }.start()
    }

    /** The share of [image]'s pixels whose every channel is at least [LIGHT]. */
    fun lightShare(image: BufferedImage): Double {
        var light = 0L
        val row = IntArray(image.width)
        for (y in 0 until image.height) {
            image.getRGB(0, y, image.width, 1, row, 0, image.width)
            for (argb in row) {
                if ((argb shr 16 and 0xFF) >= LIGHT && (argb shr 8 and 0xFF) >= LIGHT && (argb and 0xFF) >= LIGHT) light++
            }
        }
        return light.toDouble() / (image.width.toLong() * image.height).coerceAtLeast(1)
    }
}
