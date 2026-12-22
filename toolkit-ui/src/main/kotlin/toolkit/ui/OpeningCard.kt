package toolkit.ui

import java.awt.Color
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.GraphicsEnvironment
import java.awt.Image
import java.awt.RenderingHints
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.swing.JComponent
import javax.swing.JWindow
import javax.swing.SwingUtilities
import kotlin.math.roundToInt
import toolkit.lwjgl.NativeFunction
import toolkit.shell.LauncherSplash
import org.lwjgl.system.JNI
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.windows.MONITORINFOEX
import org.lwjgl.system.windows.MSG
import org.lwjgl.system.windows.RECT
import org.lwjgl.system.windows.User32
import org.lwjgl.system.windows.WNDCLASSEX
import org.lwjgl.system.windows.WindowsLibrary

/**
 * A card in the middle of the screen from the moment the editor, an app or the IDE starts until its window has drawn: the icon,
 * the name, the step it is on, and a bar of how far it has come. Laid out as cardSTUDIO's splash, in the interface's colours.
 * Drawn with Java2D alone, before Compose or the engine are made.
 *
 * On Windows the card is a layered window of its own, made, drawn and serving its messages on a thread of its own
 * ([LayeredCard]), on Linux an X11 window of its own likewise ([X11Card]), and on macOS an AppKit panel drawn on a thread
 * of its own ([MacCard]), so it goes on drawing while AWT's event thread is busy, as it is for seconds while the host
 * composes and opens the first window. Elsewhere, or where the system will not make its window, it is a Swing window
 * ([SwingCard]).
 *
 * The bar is measured, not guessed: each of [steps] fills the share of the bar that it took of the last start, read from
 * [timings] and written back there when the card closes. A first start shares the bar evenly between the steps. Within a
 * step, [step] can say how far through it is; else the bar moves on as the step's time passes, up to most of the step's
 * share of the bar by the time it took last.
 *
 * A single-file app's launcher shows the card itself the moment the person starts it, as drawn at the app's build
 * ([writeSplash]), before Java has started (toolkit.shell.LauncherSplash). The card then opens exactly where that
 * splash stands, its bar where the splash's has come to, both timed from when the person started the app, and puts the
 * splash away once it shows: the person sees one card from the start.
 */
class OpeningCard private constructor(
    private val face: Face,
    private val steps: List<String>,
    private val timings: Path?,
    /** How long each step took in the last start, in milliseconds, or null on a first start. */
    private val expected: LongArray?,
) {
    private val shares: DoubleArray = shares(steps.size, expected)
    /** When the person started the app, as its launcher saw it, on this process's clock; else now. */
    private val began = System.nanoTime() - (LauncherSplash.launched?.let { java.time.Duration.between(it, java.time.Instant.now()).toNanos().coerceIn(0, MAX_BEFORE) } ?: 0L)
    private val took = LongArray(steps.size)
    private var current = 0
    private var currentBegan = began
    private var shownAt = 0f
    private var shownStep = steps.first()
    private var closed = false

    /**
     * What shows the card, made on a thread of its own as [show] returns, so the start goes on making its window meanwhile
     * rather than wait for the card's (its icon drawn, its window made and first painted: 215 ms of a warm IDE start in
     * the cloud, 12-02). One closed before it is made is never made.
     */
    private val made = CompletableFuture<Shown>()

    /** Where the card stands on the screen, in the screen's own pixels, once it shows. */
    internal val bounds: java.awt.Rectangle get() = made.get().bounds

    /** Pictures of the card handed to the screen so far, for checks, once it shows. */
    internal val presented: Long get() = made.get().presented

    /**
     * Now on [name], one of the card's steps, [within] (0 to 1) of the way through it, from any thread. The bar never
     * goes back, and is redrawn only once it moves a pixel or the step changes, so a step reporting each of thousands of
     * files draws no more often for it.
     */
    @Synchronized
    fun step(name: String, within: Double = 0.0) {
        if (closed) return
        val index = steps.indexOf(name).also { require(it >= 0) { "$name is not one of the card's steps" } }
        val now = System.nanoTime()
        while (current < index) {
            took[current] += now - currentBegan
            currentBegan = now
            current++
        }
        val at = (shares.take(index).sum() + shares[index] * within.coerceIn(0.0, 1.0)).toFloat()
        if (name == shownStep && at - shownAt < 1f / WIDTH) return
        shownStep = name
        shownAt = maxOf(shownAt, at)
        face.status = name
        face.progress = maxOf(face.progress, shownAt)
        // A card not shown yet paints the face as it then stands.
        made.getNow(null)?.redraw()
    }

    /**
     * Moves the bar on by the time spent in the step it is on, against the time that step took last; whether it moved
     * a pixel, and so is to be drawn again. Called by what shows the card, 30 times a second.
     */
    @Synchronized
    internal fun tick(): Boolean {
        if (closed) return false
        val last = expected?.get(current)?.takeIf { it > 0 } ?: return false
        val within = minOf(TIMED_MOST, (System.nanoTime() - currentBegan) / 1e6 / last)
        val at = (shares.take(current).sum() + shares[current] * within).toFloat()
        if (at - face.progress < 1f / WIDTH) return false
        face.progress = at
        return true
    }

    /** Puts the card away, and keeps how long each step took for the next start's bar; once, however often it is called. */
    fun close() {
        synchronized(this) {
            if (closed) return
            closed = true
            took[current] += System.nanoTime() - currentBegan
        }
        // Once its window is made, if it is being made: it never stands over the window that follows it.
        made.get().close()
        // The launcher's splash goes with it at the latest, where the card never drew to take its place.
        LauncherSplash.close()
        val file = timings ?: return
        // What the next start's splash times its bar by, as the next card will: the first step's share and its time.
        took.sum().takeIf { it > 0 }?.let { total -> LauncherSplash.keep(took[0].toDouble() / total, took[0] / 1_000_000) }
        val text = steps.indices.joinToString("\n", postfix = "\n") { "${steps[it]}\t${took[it] / 1_000_000}" }
        // Off the thread that closes it. Only the next start's bar needs it; a start that cannot keep it still opens.
        Thread({
            runCatching {
                Files.createDirectories(file.parent)
                toolkit.files.AtomicFiles.write(file, text.toByteArray(), flushed = false)
            }
        }, "opening card timings").start()
    }

    /**
     * The colours of a card's own: its [accent], in which its name's last words and its bar draw, and the [tile] its icon
     * sits on. With a [wordmark] the card draws that in place of its name.
     */
    class Look(val accent: Color, val tile: Color, val wordmark: Wordmark? = null)

    /** A name drawn on two lines: [small] in the name's colour, then [large] under it in the accent ("ditto", "CODE"). */
    class Wordmark(val small: String, val large: String)

    companion object {
        /**
         * The card for [name], going through [steps] in order, its bar measured by [timings] (see [OpeningCard]); shown
         * as soon as its own thread has made it, on the step the start is then on, in the middle of the main screen, or off
         * every screen as it runs there ([OffScreen]), where checks record it. It returns at once: the start goes on
         * meanwhile. Its [icon] is made on a thread of its own while the window is made, and the card shows with it from
         * its first paint; an icon not made within [ICON_WAIT_MILLIS] is drawn once it is.
         */
        fun show(name: String, icon: (() -> Image?)?, steps: List<String>, timings: Path?, look: Look): OpeningCard {
            require(steps.isNotEmpty()) { "An opening card needs a step" }
            val drawing = icon?.let { draw ->
                CompletableFuture.supplyAsync({ draw() }) { Thread(it, "opening card icon").apply { isDaemon = true }.start() }
            }
            val face = Face(name, steps.first(), look)
            val card = OpeningCard(face, steps, timings, expected(steps, timings))
            // Its bar where the launcher's splash has come to, timed alike.
            card.tick()
            // While the launcher's splash shows the card with its icon, the card waits for its own rather than replace it
            // with one that has none.
            val iconWait = if (LauncherSplash.bounds() != null) SPLASH_ICON_WAIT_MILLIS else ICON_WAIT_MILLIS
            val iconReady = { face.icon = runCatching { drawing?.get(iconWait, TimeUnit.MILLISECONDS) }.getOrNull() }
            Thread({
                val shown = synchronized(card) { if (card.closed) NOT_SHOWN else null } ?: try {
                    if (System.getProperty("os.name").orEmpty().startsWith("Windows")) {
                        // A Windows that will not make the card's own window (one before Windows 10) still shows it, drawn by Swing.
                        runCatching { LayeredCard(name, face, card::tick, iconReady) }.getOrElse { SwingCard(face, card::tick, iconReady) }
                    } else if (System.getProperty("os.name").orEmpty().startsWith("Linux") && !System.getenv("DISPLAY").isNullOrEmpty()) {
                        // An X server that will not make the card's own window still shows it, drawn by Swing.
                        runCatching { X11Card(face, card::tick, iconReady) }.getOrElse { SwingCard(face, card::tick, iconReady) }
                    } else if (System.getProperty("os.name").orEmpty().startsWith("Mac")) {
                        // An AppKit that will not make the card's own panel still shows it, drawn by Swing.
                        runCatching { MacCard(face, card::tick, iconReady) }.getOrElse { SwingCard(face, card::tick, iconReady) }
                    } else {
                        SwingCard(face, card::tick, iconReady)
                    }
                } catch (failed: Throwable) {
                    // A card that cannot show leaves the start as it is: its window still opens.
                    System.err.println("The opening card could not show: $failed")
                    NOT_SHOWN
                }
                card.made.complete(shown)
                if (face.icon == null) drawing?.thenAccept { late ->
                    if (late != null && face.icon == null) {
                        face.icon = late
                        shown.redraw()
                    }
                }
            }, "opening card maker").apply { isDaemon = true }.start()
            return card
        }

        /** How long each of [steps] took in the last start, in milliseconds, from [timings]; null where it names not every step. */
        internal fun expected(steps: List<String>, timings: Path?): LongArray? {
            val kept = runCatching {
                timings?.takeIf(Files::isRegularFile)?.let(Files::readAllLines)?.mapNotNull { line ->
                    line.split('\t').takeIf { it.size == 2 }?.let { (step, ms) -> ms.toLongOrNull()?.takeIf { it >= 0 }?.let { step to it } }
                }?.toMap()
            }.getOrNull().orEmpty()
            val measured = steps.map { kept[it] ?: return null }
            return measured.takeIf { it.sum() > 0 }?.toLongArray()
        }

        /** Each of [count] steps' share of the bar: its share of the time [expected] gives, or an even share. */
        internal fun shares(count: Int, expected: LongArray?): DoubleArray {
            val total = expected?.sum()?.takeIf { it > 0 }?.toDouble() ?: return DoubleArray(count) { 1.0 / count }
            return DoubleArray(count) { expected[it] / total }
        }

        /** The card's face as an image, as it shows at [scale] (drawn as the card draws itself there), for checks and the launcher's splash. */
        internal fun image(name: String, icon: Image?, status: String, progress: Float, look: Look, scale: Double = 1.0): BufferedImage =
            BufferedImage((WIDTH * scale).roundToInt(), (HEIGHT * scale).roundToInt(), BufferedImage.TYPE_INT_ARGB_PRE).also { image ->
                val face = Face(name, status, look).also { it.icon = icon; it.progress = progress }
                val g = image.createGraphics()
                try {
                    g.scale(scale, scale)
                    face.paint(g, WIDTH, HEIGHT)
                } finally {
                    g.dispose()
                }
            }

        /**
         * Draws the card for a single-file app's launcher to show the moment the app starts (src/native/single.c in
         * toolkit-single-native, "The splash"), as [show] first shows it with [name], [icon], its first step [status]
         * and [look]: at each of [SPLASH_SCALES], its bar empty, full and half full, into [directory] with `splash.txt`, which
         * toolkit.packaging.SingleFile reads. [quiet] are the app's options with which it shows no card, and
         * [offScreen] the one that runs it off the screen.
         */
        fun writeSplash(directory: Path, name: String, icon: Image?, status: String, look: Look, quiet: List<String>, offScreen: String) {
            Files.createDirectories(directory)
            val lines = mutableListOf("card $WIDTH $HEIGHT")
            quiet.forEach { lines.add("quiet $it") }
            lines.add("off-screen $offScreen")
            val bar = bar(WIDTH, HEIGHT)
            for (percent in SPLASH_SCALES) {
                val scale = percent / 100.0
                // Empty, full, and half full, whose bar ends at a whole pixel: the bar's round end as the card draws it.
                for ((progress, file) in listOf(0f to "card-$percent.png", 1f to "card-$percent-full.png", 0.5f to "card-$percent-half.png")) {
                    javax.imageio.ImageIO.write(image(name, icon, status, progress, look, scale), "png", directory.resolve(file).toFile())
                }
                fun px(value: Float) = (value * scale).roundToInt()
                lines.add("image $percent ${px(WIDTH.toFloat())} ${px(HEIGHT.toFloat())} ${px(bar.x)} ${px(bar.y)} ${px(bar.width)} ${px(bar.height)} card-$percent.png card-$percent-full.png card-$percent-half.png")
            }
            Files.write(directory.resolve("splash.txt"), lines)
        }

        /** The interface scales the launcher's splash is drawn for, in percent: Windows' own steps; another is drawn from the next larger. */
        val SPLASH_SCALES = listOf(100, 125, 150, 175, 200, 225, 250, 300, 350, 400)

        /** The bar's track on a face [width] by [height]. */
        private fun bar(width: Int, height: Int) =
            RoundRectangle2D.Float(MARGIN.toFloat(), (height - STATUS_HEIGHT + BAR_TOP).toFloat(), (width - 2 * MARGIN).toFloat(), BAR_HEIGHT, BAR_HEIGHT, BAR_HEIGHT)

        /** The most the card's bar is timed back from now to the app's start, against a launcher's clock gone wrong. */
        private const val MAX_BEFORE = 120_000_000_000L

        /** How long the card waits for its icon before it shows without it, the icon drawn on it once made. */
        private const val ICON_WAIT_MILLIS = 500L

        /** As [ICON_WAIT_MILLIS], while the launcher's splash stands in for the card. */
        private const val SPLASH_ICON_WAIT_MILLIS = 5_000L

        /** How often the card's bar moves on by time, and the card is drawn again where it has. */
        private const val TICK_MILLIS = 33L

        /** How far through a step the bar goes by time alone, so it never stands full while the step goes on. */
        private const val TIMED_MOST = 0.9

        const val WIDTH = 480
        const val HEIGHT = 260
        private const val ARC = 16f
        private const val MARGIN = 32
        private const val GAP = 20
        private const val ICON_SIZE = 96

        /** The icon's size on its tile, so its glyph spans about three quarters of the tile; and the tile's corner radius. */
        private const val ICON_ON_TILE = 76
        private const val TILE_CORNER = 0.22f
        private const val NAME_SIZE = 44

        /** A [Wordmark]'s large line, and its small line as a share of it. */
        private const val WORDMARK_SIZE = 72f
        private const val WORDMARK_SMALL = 0.36f
        private const val WORDMARK_GAP = 0.14f
        private const val STATUS_HEIGHT = 64
        private const val STATUS_SIZE = 14
        private const val STATUS_BASELINE = 26
        private const val BAR_TOP = 40
        private const val BAR_HEIGHT = 4f

        /**
         * The interface's own colours (its dark theme, [EditorColors]): its panel, border and hover grey, the name's
         * off-white and its secondary text. The accent is the icon's: a product's mark's colour for the product ([mark]),
         * an app's own for an app, whose icon is drawn in it ([app]).
         */
        private val BACKGROUND = swing(EditorColors().panel)
        private val BORDER = swing(EditorColors().border)
        private val TRACK = swing(EditorColors().hover)
        /** The name's colour: a warm off-white. */
        private val NAME = Color(0xF0, 0xEF, 0xEC)

        /** The tiles a product's mark and an app's icon sit on. */
        private val MARK_TILE = Color(0x22, 0x21, 0x2B)
        private val APP_TILE = Color(0x14, 0x15, 0x1A)

        /** A product's own card: its mark's colour [accent], on the tile its mark sits on. */
        fun mark(accent: Color, wordmark: Wordmark? = null): Look = Look(accent, MARK_TILE, wordmark)

        /** An app's card: its icon's colour [accent], on the tile apps' icons sit on. */
        fun app(accent: androidx.compose.ui.graphics.Color): Look = Look(swing(accent), APP_TILE)
        private val MUTED = swing(EditorColors().textSecondary)

        private fun swing(color: androidx.compose.ui.graphics.Color): Color =
            Color(color.red, color.green, color.blue, color.alpha)

        /** The interface's font where the system has it (Compose's default on Windows), else Java's sans serif. */
        private val FAMILY: String by lazy {
            val families = GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames.toSet()
            listOf("Segoe UI", "Roboto", "Noto Sans", "Helvetica Neue").firstOrNull { it in families } ?: Font.SANS_SERIF
        }
    }

    /**
     * The card's face: its border, the icon, the name (its first word in the wordmark's colour, the rest in the accent),
     * and along its foot the step it is on over a thin bar of how far it has come. Set from any thread; drawn by whatever
     * shows the card.
     */
    private class Face(private val name: String, @Volatile var status: String, private val look: Look) {
        private val accent = look.accent

        /**
         * [wordmark] beside the icon, its two lines' ink centred on it: the small line a third of the large one's size,
         * the large one bold, a gap between them, both narrowed to [room] where they would pass it.
         */
        private fun paintWordmark(g2: Graphics2D, wordmark: Wordmark, left: Int, top: Int, room: Int) {
            val largeFull = Font(FAMILY, Font.BOLD, NAME_SIZE).deriveFont(WORDMARK_SIZE)
            val wide = maxOf(g2.getFontMetrics(largeFull).stringWidth(wordmark.large), 1)
            val scale = minOf(1f, room.toFloat() / wide)
            val large = largeFull.deriveFont(WORDMARK_SIZE * scale)
            val small = Font(FAMILY, Font.PLAIN, NAME_SIZE).deriveFont(WORDMARK_SIZE * scale * WORDMARK_SMALL)
            // Each line's ink, as drawn: the small line's from its top to its baseline, the large line's capitals.
            val smallInk = small.createGlyphVector(g2.fontRenderContext, wordmark.small).visualBounds
            val largeInk = large.createGlyphVector(g2.fontRenderContext, wordmark.large).visualBounds
            val gap = large.size2D * WORDMARK_GAP
            val inked = -smallInk.y + gap + -largeInk.y
            val smallBaseline = top + (ICON_SIZE - inked.toFloat()) / 2 + (-smallInk.y).toFloat()
            g2.font = small
            g2.color = NAME
            g2.drawString(wordmark.small, left.toFloat(), smallBaseline)
            g2.font = large
            g2.color = accent
            g2.drawString(wordmark.large, left.toFloat(), smallBaseline + gap + (-largeInk.y).toFloat())
        }

        @Volatile var icon: Image? = null

        @Volatile var progress = 0f

        /** Draws the face [width] by [height] in [g]'s units. */
        fun paint(g2: Graphics2D, width: Int, height: Int) {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g2.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
            g2.color = BACKGROUND
            g2.fill(RoundRectangle2D.Float(0f, 0f, width.toFloat(), height.toFloat(), ARC, ARC))
            g2.color = BORDER
            // Half a pixel in, so the line's whole width is inside the outline.
            g2.draw(RoundRectangle2D.Float(0.5f, 0.5f, width - 1f, height - 1f, ARC - 1f, ARC - 1f))

            val top = (height - STATUS_HEIGHT - ICON_SIZE) / 2
            // The icon on a round-cornered tile of its own, which the icon itself, clear round its glyph, leaves out.
            g2.color = look.tile
            g2.fill(RoundRectangle2D.Float(MARGIN.toFloat(), top.toFloat(), ICON_SIZE.toFloat(), ICON_SIZE.toFloat(), 2 * TILE_CORNER * ICON_SIZE, 2 * TILE_CORNER * ICON_SIZE))
            val inset = ((ICON_SIZE - ICON_ON_TILE) / 2)
            val icon = icon
            icon?.let { g2.drawImage(it, MARGIN + inset, top + inset, ICON_ON_TILE, ICON_ON_TILE, null) }
            val left = MARGIN + ICON_SIZE + GAP
            // As large as cardSTUDIO's name, or as fits between the icon and the margin.
            val room = width - left - MARGIN
            val wordmark = look.wordmark
            if (wordmark != null) paintWordmark(g2, wordmark, left, top, room) else {
                val full = Font(FAMILY, Font.PLAIN, NAME_SIZE)
                val wide = g2.getFontMetrics(full).stringWidth(name)
                g2.font = if (wide <= room) full else full.deriveFont(NAME_SIZE.toFloat() * room / wide)
                val metrics = g2.fontMetrics
                val baseline = top + (ICON_SIZE + metrics.ascent - metrics.descent) / 2
                val split = name.indexOf(' ').takeIf { it > 0 } ?: name.length
                g2.color = NAME
                g2.drawString(name.substring(0, split), left, baseline)
                g2.color = accent
                g2.drawString(name.substring(split), left + metrics.stringWidth(name.substring(0, split)), baseline)
            }

            val strip = height - STATUS_HEIGHT
            g2.font = Font(FAMILY, Font.PLAIN, STATUS_SIZE)
            g2.color = MUTED
            g2.drawString(status, MARGIN, strip + STATUS_BASELINE)
            val bar = bar(width, height)
            g2.color = TRACK
            g2.fill(bar)
            val progress = progress
            if (progress > 0f) {
                g2.color = accent
                g2.fill(RoundRectangle2D.Float(bar.x, bar.y, maxOf(BAR_HEIGHT, bar.width * progress), bar.height, bar.height, bar.height))
            }
        }
    }

    /** What shows an [OpeningCard]: made shown, drawn again on [redraw] and as the card's bar moves by time, put away on [close]. */
    /** A card closed before it was made, or one the system could not show: nothing on the screen. */
    private object NOT_SHOWN : Shown {
        override val bounds = java.awt.Rectangle()
        override val presented = 0L
        override fun redraw() = Unit
        override fun close() = Unit
    }

    private interface Shown {
        /** Where it stands on the screen, in the screen's own pixels. */
        val bounds: java.awt.Rectangle

        /** Pictures handed to the screen so far. */
        val presented: Long

        /** Draws the card again, its face changed; from any thread. */
        fun redraw()

        /** Puts it away; from any thread, once. */
        fun close()
    }


    /**
     * The card as a Swing window, drawn on AWT's event thread, where the card has no window of its own: shown once [iconReady]
     * has had its time.
     */
    private class SwingCard(private val face: Face, private val tick: () -> Boolean, iconReady: () -> Unit) : Shown {
        private val window = JWindow()

        @Volatile override var presented = 0L
            private set

        private val component = object : JComponent() {
            init {
                isOpaque = false
            }

            override fun paintComponent(g: Graphics) {
                face.paint(g as Graphics2D, width, height)
                if (presented++ == 0L) {
                    // The launcher's splash goes once the card is on the screen in its place, never before: the paint
                    // reaches the screen as this event ends, and the system has it once synced.
                    SwingUtilities.invokeLater {
                        java.awt.Toolkit.getDefaultToolkit().sync()
                        if (handle != 0L) LauncherSplash.handOver(handle) else LauncherSplash.close()
                    }
                }
            }
        }

        private val ticks = javax.swing.Timer(TICK_MILLIS.toInt()) { if (tick()) component.repaint() }

        /** The card's native window where the launcher's splash shows, which it goes under until it has drawn; 0 else. */
        private var handle = 0L

        init {
            SwingUtilities.invokeAndWait {
                // Clear outside the round corners, which the face draws smooth.
                window.background = Color(0, 0, 0, 0)
                window.focusableWindowState = false
                window.contentPane = component
                window.size = Dimension(WIDTH, HEIGHT)
                // Where the launcher's splash stands, which it replaces, or in the middle of the screen.
                // Its bounds are the system's pixels, the window's Java's, scaled by the screen's scale.
                val scale = window.graphicsConfiguration.defaultTransform.scaleX
                val splash = LauncherSplash.bounds()?.takeIf { (it.width / scale).roundToInt() == WIDTH && (it.height / scale).roundToInt() == HEIGHT }
                when {
                    OffScreen.running -> window.setLocation(OffScreen.spot, OffScreen.spot)
                    splash != null -> window.setLocation((splash.x / scale).roundToInt(), (splash.y / scale).roundToInt())
                    else -> window.setLocationRelativeTo(null)
                }
                // Its native window made while the icon is drawn.
                window.addNotify()
                if (splash != null) handle = runCatching { toolkit.ui.host.NativeWindow.of(window) }.getOrDefault(0L)
                if (handle != 0L) LauncherSplash.beforeShowing(handle)
            }
            iconReady()
            SwingUtilities.invokeAndWait {
                window.isVisible = true
                // AWT shows a window on top of all others: once the system has it, under the splash until it has drawn,
                // where the system keeps what it draws there.
                if (handle != 0L) {
                    java.awt.Toolkit.getDefaultToolkit().sync()
                    LauncherSplash.afterShowing(handle)
                }
                ticks.start()
            }
        }

        override val bounds: java.awt.Rectangle
            get() {
                var at: java.awt.Rectangle? = null
                SwingUtilities.invokeAndWait { at = window.bounds }
                return at!!
            }

        override fun redraw() = component.repaint()

        override fun close() = SwingUtilities.invokeLater {
            ticks.stop()
            window.dispose()
        }
    }

    /**
     * The card as a layered window of its own on Windows: made, drawn and serving its messages on a thread of its own, so it
     * draws whatever AWT's event thread is doing. Each picture is drawn with Java2D into an image at the screen's own
     * scale and handed to Windows whole, with its alpha (UpdateLayeredWindowIndirect), which composes it round-cornered
     * over whatever is behind. The window takes no focus and has no taskbar entry. Shown once [iconReady] has had its time.
     */
    private class LayeredCard(name: String, private val face: Face, private val tick: () -> Boolean, iconReady: () -> Unit) : Shown {
        @Volatile override var presented = 0L
            private set

        @Volatile private var dirty = true
        @Volatile private var closing = false
        @Volatile private var placed = java.awt.Rectangle()
        private val shown = CompletableFuture<Unit>()
        private val thread = Thread({ run(name, iconReady) }, "opening card").apply {
            isDaemon = true
            start()
        }

        init {
            try {
                shown.get()
            } catch (e: java.util.concurrent.ExecutionException) {
                throw e.cause ?: e
            }
        }

        override val bounds: java.awt.Rectangle get() = java.awt.Rectangle(placed)

        override fun redraw() {
            dirty = true
            java.util.concurrent.locks.LockSupport.unpark(thread)
        }

        /** Puts the card away, waiting for its window to go so it never stands over the window that follows it. */
        override fun close() {
            closing = true
            java.util.concurrent.locks.LockSupport.unpark(thread)
            if (Thread.currentThread() !== thread) thread.join(CLOSE_WAIT_MILLIS)
        }

        private fun run(name: String, iconReady: () -> Unit) {
            var window = 0L
            var memory = 0L
            var bitmap = 0L
            try {
                toolkit.lwjgl.LwjglSetup.ensure()
                // Its own pixels at the screen's scale, whatever the process was set to (Windows 10 1703 and later).
                runCatching { User32.SetThreadDpiAwarenessContext(User32.DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2) }
                MemoryStack.stackPush().use { stack ->
                    val title = stack.UTF16(name)
                    // At the main screen's corner as it is made, so it reads the main screen's scale and work area.
                    window = User32.CreateWindowEx(
                        null,
                        User32.WS_EX_LAYERED or User32.WS_EX_TOOLWINDOW or User32.WS_EX_NOACTIVATE,
                        stack.UTF16(windowClass), title, User32.WS_POPUP,
                        0, 0, 1, 1, 0L, 0L, WindowsLibrary.HINSTANCE, 0L,
                    )
                    check(window != 0L) { "the opening card's window could not be made" }
                }
                val scale = runCatching { User32.GetDpiForWindow(window) }.getOrDefault(0).takeIf { it > 0 }?.let { it / 96.0 } ?: 1.0
                val width = (WIDTH * scale).roundToInt()
                val height = (HEIGHT * scale).roundToInt()
                // Where the launcher's splash stands, exactly, where there is one: the card takes its place.
                val splash = if (OffScreen.running) null else LauncherSplash.bounds()?.takeIf { it.width == width && it.height == height }
                val (x, y) = if (OffScreen.running) OffScreen.AT to OffScreen.AT else if (splash != null) splash.x to splash.y else MemoryStack.stackPush().use { stack ->
                    val info = MONITORINFOEX.calloc(stack).cbSize(MONITORINFOEX.SIZEOF)
                    User32.GetMonitorInfo(User32.MonitorFromWindow(window, User32.MONITOR_DEFAULTTOPRIMARY), info)
                    val work = info.rcWork()
                    (work.left() + work.right() - width) / 2 to (work.top() + work.bottom() - height) / 2
                }
                // A bitmap the pictures are copied into, top-down, four bytes a pixel as Java's premultiplied ARGB lies in memory.
                val bits = MemoryStack.stackPush().use { stack ->
                    val header = stack.calloc(BITMAPINFO_SIZE)
                    header.putInt(0, BITMAPINFOHEADER_SIZE).putInt(4, width).putInt(8, -height).putShort(12, 1).putShort(14, 32)
                    val pointer = stack.mallocPointer(1)
                    memory = JNI.invokePP(0L, gdi.createCompatibleDC)
                    check(memory != 0L) { "no memory device for the opening card" }
                    // CreateDIBSection(hdc, info, DIB_RGB_COLORS, bits, no section, 0): its two 32-bit arguments passed in
                    // their full 64-bit slots, as Windows' x64 calling convention passes them.
                    bitmap = JNI.invokePPPPPPP(memory, MemoryUtil.memAddress(header), 0L, MemoryUtil.memAddress(pointer), 0L, 0L, gdi.createDIBSection)
                    check(bitmap != 0L) { "no bitmap for the opening card" }
                    JNI.invokePPP(memory, bitmap, gdi.selectObject)
                    MemoryUtil.memIntBuffer(pointer.get(0), width * height)
                }
                val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB_PRE)
                val pixels = (image.raster.dataBuffer as java.awt.image.DataBufferInt).data
                fun present() {
                    dirty = false
                    java.util.Arrays.fill(pixels, 0)
                    val g = image.createGraphics()
                    try {
                        g.scale(scale, scale)
                        face.paint(g, WIDTH, HEIGHT)
                    } finally {
                        g.dispose()
                    }
                    bits.clear()
                    bits.put(pixels)
                    MemoryStack.stackPush().use { stack ->
                        val at = stack.ints(x, y)
                        val size = stack.ints(width, height)
                        val from = stack.ints(0, 0)
                        // BLENDFUNCTION: AC_SRC_OVER, no flags, fully opaque as a whole, alpha per pixel (AC_SRC_ALPHA).
                        val blend = stack.bytes(0.toByte(), 0.toByte(), 255.toByte(), 1.toByte())
                        // UPDATELAYEREDWINDOWINFO, as x64 lays it out.
                        val info = stack.calloc(ULWI_SIZE)
                        info.putInt(0, ULWI_SIZE)
                        info.putLong(16, MemoryUtil.memAddress(at))
                        info.putLong(24, MemoryUtil.memAddress(size))
                        info.putLong(32, memory)
                        info.putLong(40, MemoryUtil.memAddress(from))
                        info.putLong(56, MemoryUtil.memAddress(blend))
                        info.putInt(64, ULW_ALPHA)
                        check(JNI.invokePPI(window, MemoryUtil.memAddress(info), updateLayeredWindowIndirect) != 0) { "Windows took no picture of the opening card" }
                    }
                    presented++
                }
                iconReady()
                present()
                User32.ShowWindow(window, User32.SW_SHOWNOACTIVATE)
                // On the screen with its picture: the launcher's splash goes from under it.
                LauncherSplash.handOver(window)
                // Where Windows put it, which keeps a window off every screen within reach of one.
                placed = RECT.calloc().use { rect ->
                    User32.GetWindowRect(null, window, rect)
                    java.awt.Rectangle(rect.left(), rect.top(), rect.right() - rect.left(), rect.bottom() - rect.top())
                }
                shown.complete(Unit)
                MSG.calloc().use { message ->
                    while (!closing) {
                        // Its messages served, so Windows never takes it for hung.
                        while (User32.PeekMessage(message, 0L, 0, 0, User32.PM_REMOVE)) {
                            User32.TranslateMessage(message)
                            User32.DispatchMessage(message)
                        }
                        if (tick() or dirty) present()
                        java.util.concurrent.locks.LockSupport.parkNanos(TICK_MILLIS * 1_000_000)
                    }
                }
            } catch (e: Throwable) {
                // Failing once shown (a picture Windows would not take, as the session locks), the card goes, and says why.
                if (!shown.completeExceptionally(e)) System.err.println("The opening card stopped drawing: $e")
            } finally {
                if (window != 0L) User32.DestroyWindow(null, window)
                if (memory != 0L) JNI.invokePI(memory, gdi.deleteDC)
                if (bitmap != 0L) JNI.invokePI(bitmap, gdi.deleteObject)
            }
        }

        private class Gdi {
            private val library = WindowsLibrary("gdi32")
            val createCompatibleDC = library.getFunctionAddress("CreateCompatibleDC")
            val createDIBSection = library.getFunctionAddress("CreateDIBSection")
            val selectObject = library.getFunctionAddress("SelectObject")
            val deleteObject = library.getFunctionAddress("DeleteObject")
            val deleteDC = library.getFunctionAddress("DeleteDC")
        }

        private companion object {
            val gdi by lazy { Gdi() }

            val updateLayeredWindowIndirect: Long by lazy { WindowsLibrary("user32").getFunctionAddress("UpdateLayeredWindowIndirect") }

            /** The cards' window class, registered once for the process, its windows answered by Windows' defaults. */
            val windowClass: String by lazy {
                val name = "opening card"
                MemoryStack.stackPush().use { stack ->
                    val type = WNDCLASSEX.calloc(stack).cbSize(WNDCLASSEX.SIZEOF).hInstance(WindowsLibrary.HINSTANCE).lpszClassName(stack.UTF16(name))
                    MemoryUtil.memPutAddress(type.address() + WNDCLASSEX.LPFNWNDPROC, User32.Functions.DefWindowProc)
                    check(User32.RegisterClassEx(null, type) != 0.toShort()) { "the opening card's window class could not be registered" }
                }
                name
            }

            const val BITMAPINFOHEADER_SIZE = 40
            const val BITMAPINFO_SIZE = 44
            const val ULWI_SIZE = 80
            const val ULW_ALPHA = 2

            /** How long closing waits for the card's window to go. */
            const val CLOSE_WAIT_MILLIS = 2_000L
        }
    }

    /**
     * The card as an X11 window of its own on Linux: made, drawn and serving its events on a thread of its own, through a
     * connection of its own, so it draws whatever AWT's event thread is doing, as [LayeredCard] does on Windows. An
     * override-redirect window, which takes no focus and no taskbar entry, in a 32-bit visual where there is one, so a
     * compositor blends its round corners over whatever is behind. Each picture is drawn with Java2D into an image at
     * the screen's scale and handed to X whole (XPutImage). It has no background: where it takes the launcher's splash's
     * place it shows the splash until it has drawn, or, under a compositor, draws under it first. Shown once
     * [iconReady] has had its time.
     */
    private class X11Card(private val face: Face, private val tick: () -> Boolean, iconReady: () -> Unit) : Shown {
        @Volatile override var presented = 0L
            private set

        @Volatile private var dirty = true
        @Volatile private var closing = false
        @Volatile private var placed = java.awt.Rectangle()
        private val shown = CompletableFuture<Unit>()
        private val thread = Thread({ run(iconReady) }, "opening card").apply {
            isDaemon = true
            start()
        }

        init {
            try {
                shown.get()
            } catch (e: java.util.concurrent.ExecutionException) {
                throw e.cause ?: e
            }
        }

        override val bounds: java.awt.Rectangle get() = java.awt.Rectangle(placed)

        override fun redraw() {
            dirty = true
            java.util.concurrent.locks.LockSupport.unpark(thread)
        }

        /** Puts the card away, waiting for its window to go so it never stands over the window that follows it. */
        override fun close() {
            closing = true
            java.util.concurrent.locks.LockSupport.unpark(thread)
            if (Thread.currentThread() !== thread) thread.join(CLOSE_WAIT_MILLIS)
        }

        private fun run(iconReady: () -> Unit) {
            val x = calls
            var display = 0L
            var window = 0L
            var colormap = 0L
            var gc = 0L
            var image = 0L
            var data = 0L
            try {
                display = toolkit.lwjgl.Xlib.openDisplay()
                check(display != 0L) { "no X display for the opening card" }
                val screen = toolkit.lwjgl.Xlib.defaultScreen(display)
                val root = toolkit.lwjgl.Xlib.rootWindow(display, screen)
                // Java2D's scale and screen, so the card stands where, and as large as, the launcher's splash and the
                // windows that follow it.
                val device = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
                val scale = device.defaultTransform.scaleX
                val width = (WIDTH * scale).roundToInt()
                val height = (HEIGHT * scale).roundToInt()
                val splash = if (OffScreen.running) null else LauncherSplash.bounds()?.takeIf { it.width == width && it.height == height }
                val screenAt = device.bounds
                val (left, top) = when {
                    OffScreen.running -> OffScreen.AT to OffScreen.AT
                    splash != null -> splash.x to splash.y
                    else -> ((screenAt.x + screenAt.width / 2) * scale).roundToInt() - width / 2 to ((screenAt.y + screenAt.height / 2) * scale).roundToInt() - height / 2
                }
                MemoryStack.stackPush().use { stack ->
                    val visual = org.lwjgl.system.linux.XVisualInfo.calloc(stack)
                    val argb = x.matchVisualInfo.call(display, screen.toLong(), 32L, TRUE_COLOR, visual.address()) != 0L
                    val depth = if (argb) 32 else x.defaultDepth.call(display, screen.toLong()).toInt()
                    val visualHandle = if (argb) visual.visual() else org.lwjgl.system.linux.Visual.create(x.defaultVisual.call(display, screen.toLong()))
                    colormap = toolkit.lwjgl.Xlib.createColormap(display, root, visualHandle.address(), 0)
                    val attributes = org.lwjgl.system.linux.XSetWindowAttributes.calloc(stack)
                        .background_pixmap(0L).border_pixel(0L).override_redirect(true).colormap(colormap).event_mask(EXPOSURE_MASK)
                    window = toolkit.lwjgl.Xlib.createWindow(
                        display, root, left, top, width, height, 0, depth, INPUT_OUTPUT, visualHandle.address(),
                        CW_BACK_PIXMAP or CW_BORDER_PIXEL or CW_OVERRIDE_REDIRECT or CW_EVENT_MASK or CW_COLORMAP, attributes.address(),
                    )
                    check(window != 0L) { "the opening card's window could not be made" }
                    // A splash's window, its program's own, as the launcher's splash says of itself.
                    val type = atom(x, display, "_NET_WM_WINDOW_TYPE_SPLASH", stack)
                    x.changeProperty.call(display, window, atom(x, display, "_NET_WM_WINDOW_TYPE", stack), XA_ATOM, 32L, 0L, MemoryUtil.memAddress(stack.longs(type)), 1L)
                    val pid = ProcessHandle.current().pid()
                    x.changeProperty.call(display, window, atom(x, display, "_NET_WM_PID", stack), XA_CARDINAL, 32L, 0L, MemoryUtil.memAddress(stack.longs(pid)), 1L)
                    gc = x.createGC.call(display, window, 0L, 0L)
                    data = MemoryUtil.nmemCalloc(width.toLong() * height, 4)
                    // ZPixmap, 32 bits a pixel: Java's premultiplied ARGB as it lies in memory, B, G, R, A.
                    image = x.createImage.call(display, visualHandle.address(), depth.toLong(), Z_PIXMAP, 0L, data, width.toLong(), height.toLong(), 32L, 0L)
                    check(image != 0L) { "no image for the opening card" }
                }
                val pixels = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB_PRE)
                val ints = (pixels.raster.dataBuffer as java.awt.image.DataBufferInt).data
                val into = MemoryUtil.memIntBuffer(data, width * height)
                fun present() {
                    dirty = false
                    java.util.Arrays.fill(ints, 0)
                    val g = pixels.createGraphics()
                    try {
                        g.scale(scale, scale)
                        face.paint(g, WIDTH, HEIGHT)
                    } finally {
                        g.dispose()
                    }
                    into.clear()
                    into.put(ints)
                    x.putImage.call(display, window, gc, image, 0L, 0L, 0L, 0L, width.toLong(), height.toLong())
                    x.sync.call(display, 0L)
                    presented++
                }
                iconReady()
                x.mapWindow.call(display, window)
                x.sync.call(display, 0L)
                // Under a compositor, under the splash until it has drawn; elsewhere, with no background, the splash
                // shows through until it has.
                LauncherSplash.afterShowing(window)
                present()
                // On the screen with its picture: the launcher's splash goes.
                LauncherSplash.handOver(window)
                placed = java.awt.Rectangle(left, top, width, height)
                shown.complete(Unit)
                val event = MemoryUtil.nmemCalloc(1, EVENT_SIZE)
                try {
                    while (!closing) {
                        while (x.pending.call(display) > 0) {
                            x.nextEvent.call(display, event)
                            if (MemoryUtil.memGetInt(event) == EXPOSE) dirty = true
                        }
                        if (tick() or dirty) present()
                        java.util.concurrent.locks.LockSupport.parkNanos(TICK_MILLIS * 1_000_000)
                    }
                } finally {
                    MemoryUtil.nmemFree(event)
                }
            } catch (e: Throwable) {
                if (!shown.completeExceptionally(e)) System.err.println("The opening card stopped drawing: $e")
            } finally {
                if (image != 0L) x.free.call(image)
                if (data != 0L) MemoryUtil.nmemFree(data)
                if (gc != 0L) x.freeGC.call(display, gc)
                if (window != 0L) toolkit.lwjgl.Xlib.destroyWindow(display, window)
                if (colormap != 0L) toolkit.lwjgl.Xlib.freeColormap(display, colormap)
                if (display != 0L) {
                    x.sync.call(display, 0L)
                    toolkit.lwjgl.Xlib.closeDisplay(display)
                }
            }
        }

        private fun atom(x: Calls, display: Long, name: String, stack: MemoryStack): Long =
            x.internAtom.call(display, MemoryUtil.memAddress(stack.ASCII(name)), 0L)

        /** The rest of Xlib's calls the card makes, through libffi. */
        private class Calls {
            private val x11 = toolkit.lwjgl.Xlib.library

            private fun x(name: String, returns: NativeFunction.Type, vararg arguments: NativeFunction.Type): NativeFunction =
                NativeFunction(x11.getFunctionAddress(name).also { check(it != 0L) { "Xlib has no $name" } }, returns, *arguments)

            val matchVisualInfo = x("XMatchVisualInfo", INT, POINTER, INT, INT, INT, POINTER)
            val defaultDepth = x("XDefaultDepth", INT, POINTER, INT)
            val defaultVisual = x("XDefaultVisual", POINTER, POINTER, INT)
            val internAtom = x("XInternAtom", ULONG, POINTER, POINTER, INT)
            val changeProperty = x("XChangeProperty", INT, POINTER, ULONG, ULONG, ULONG, INT, INT, POINTER, INT)
            val createGC = x("XCreateGC", POINTER, POINTER, ULONG, ULONG, POINTER)
            val freeGC = x("XFreeGC", INT, POINTER, POINTER)
            val createImage = x("XCreateImage", POINTER, POINTER, POINTER, UINT, INT, INT, POINTER, UINT, UINT, INT, INT)
            val putImage = x("XPutImage", INT, POINTER, ULONG, POINTER, POINTER, INT, INT, INT, INT, UINT, UINT)
            val mapWindow = x("XMapWindow", INT, POINTER, ULONG)
            val sync = x("XSync", INT, POINTER, INT)
            val pending = x("XPending", INT, POINTER)
            val nextEvent = x("XNextEvent", INT, POINTER, POINTER)
            val free = x("XFree", INT, POINTER)
        }

        private companion object {
            val calls: Calls by lazy {
                toolkit.lwjgl.LwjglSetup.ensure()
                Calls()
            }

            val INT = NativeFunction.Type.INT
            val UINT = NativeFunction.Type.UINT
            val ULONG = NativeFunction.Type.ULONG
            val POINTER = NativeFunction.Type.POINTER

            const val TRUE_COLOR = 4L
            const val INPUT_OUTPUT = 1
            const val Z_PIXMAP = 2L
            const val EXPOSE = 12
            const val EXPOSURE_MASK = 1L shl 15
            const val XA_ATOM = 4L
            const val XA_CARDINAL = 6L
            const val CW_BACK_PIXMAP = 1L
            const val CW_BORDER_PIXEL = 1L shl 3
            const val CW_OVERRIDE_REDIRECT = 1L shl 9
            const val CW_EVENT_MASK = 1L shl 11
            const val CW_COLORMAP = 1L shl 13

            /** XEvent's size: a union of 24 longs. */
            const val EVENT_SIZE = 192L

            /** How long closing waits for the card's window to go. */
            const val CLOSE_WAIT_MILLIS = 2_000L
        }
    }

    /**
     * The card as a window of its own on macOS: an AppKit panel, made and changed on AppKit's main thread, which AWT
     * leaves free while its own event thread is busy, and drawn on a thread of its own. Each picture is drawn with Java2D
     * at the screen's own scale and handed to the panel's layer whole as a Core Graphics image, with its alpha, which
     * Core Animation composes round-cornered over whatever is behind. The panel takes no focus, no clicks and no place
     * in the Dock. Shown once [iconReady] has had its time. Positions are the screen's in points, as AWT's are.
     */
    private class MacCard(private val face: Face, private val tick: () -> Boolean, iconReady: () -> Unit) : Shown {
        @Volatile override var presented = 0L
            private set

        @Volatile private var dirty = true
        @Volatile private var closing = false
        @Volatile private var placed = java.awt.Rectangle()
        private val shown = CompletableFuture<Unit>()
        private val gone = CompletableFuture<Unit>()

        /** Whether a picture is on its way to the panel, which the next waits for rather than pile up behind it. */
        private val handing = java.util.concurrent.atomic.AtomicBoolean(false)

        /** The panel and its content's layer, on the main thread only. */
        private var panel = 0L
        private var layer = 0L

        private val thread = Thread({ run(iconReady) }, "opening card").apply {
            isDaemon = true
            start()
        }

        init {
            try {
                shown.get()
            } catch (e: java.util.concurrent.ExecutionException) {
                throw e.cause ?: e
            }
        }

        override val bounds: java.awt.Rectangle get() = java.awt.Rectangle(placed)

        override fun redraw() {
            dirty = true
            java.util.concurrent.locks.LockSupport.unpark(thread)
        }

        /** Puts the card away, waiting for its panel to go so it never stands over the window that follows it. */
        override fun close() {
            closing = true
            java.util.concurrent.locks.LockSupport.unpark(thread)
            if (Thread.currentThread() !== thread) runCatching { gone.get(CLOSE_WAIT_MILLIS, TimeUnit.MILLISECONDS) }
        }

        private fun run(iconReady: () -> Unit) {
            try {
                // AppKit's application, which AWT makes, before a window of its own.
                java.awt.Toolkit.getDefaultToolkit()
                val device = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
                val scale = device.defaultTransform.scaleX
                val screen = device.bounds
                // Where Java's splash stands, as the bundle showed it while Java started (toolkit.packaging.MacSplash), else
                // the middle of the screen.
                val splash = if (OffScreen.running) null else LauncherSplash.bounds()?.takeIf { it.width == WIDTH && it.height == HEIGHT }
                val left = if (OffScreen.running) OffScreen.AT else splash?.x ?: (screen.x + (screen.width - WIDTH) / 2)
                val top = if (OffScreen.running) OffScreen.AT else splash?.y ?: (screen.y + (screen.height - HEIGHT) / 2)
                placed = java.awt.Rectangle(left, top, WIDTH, HEIGHT)
                val made = CompletableFuture<Unit>()
                toolkit.ui.host.Objc.onMain {
                    runCatching { make(left, top, screen.y + screen.height, scale) }.fold({ made.complete(Unit) }, { made.completeExceptionally(it) })
                }
                made.get(MAKE_WAIT_MILLIS, TimeUnit.MILLISECONDS)
                val width = (WIDTH * scale).roundToInt()
                val height = (HEIGHT * scale).roundToInt()
                val pixels = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB_PRE)
                val ints = (pixels.raster.dataBuffer as java.awt.image.DataBufferInt).data
                val bytes = MemoryUtil.memAlloc(width * height * 4)
                try {
                    fun present(): Boolean {
                        if (!handing.compareAndSet(false, true)) return false
                        dirty = false
                        java.util.Arrays.fill(ints, 0)
                        val g = pixels.createGraphics()
                        try {
                            g.scale(scale, scale)
                            face.paint(g, WIDTH, HEIGHT)
                        } finally {
                            g.dispose()
                        }
                        bytes.asIntBuffer().put(ints)
                        val image = calls.image(MemoryUtil.memAddress(bytes), width, height)
                        toolkit.ui.host.Objc.onMain {
                            try {
                                if (layer != 0L) toolkit.ui.host.Objc.call(layer, "setContents:", toolkit.ui.host.Objc.id(image))
                                presented++
                            } finally {
                                calls.release.call(image)
                                handing.set(false)
                            }
                        }
                        return true
                    }
                    iconReady()
                    present()
                    toolkit.ui.host.Objc.onMain { if (panel != 0L) toolkit.ui.host.Objc.call(panel, "orderFrontRegardless") }
                    LauncherSplash.close()
                    shown.complete(Unit)
                    while (!closing) {
                        if (tick() or dirty) present()
                        java.util.concurrent.locks.LockSupport.parkNanos(TICK_MILLIS * 1_000_000)
                    }
                } finally {
                    MemoryUtil.memFree(bytes)
                }
            } catch (e: Throwable) {
                if (!shown.completeExceptionally(e)) System.err.println("The opening card stopped drawing: $e")
            } finally {
                toolkit.ui.host.Objc.onMain {
                    if (panel != 0L) {
                        toolkit.ui.host.Objc.call(panel, "orderOut:", toolkit.ui.host.Objc.id(0L))
                        toolkit.ui.host.Objc.call(panel, "close")
                        toolkit.ui.host.Objc.release(panel)
                    }
                    panel = 0L
                    layer = 0L
                    gone.complete(Unit)
                }
            }
        }

        /** Makes the panel, on the main thread: [left], [top] as AWT has them, AppKit's screen [bottom] points from its top. */
        private fun make(left: Int, top: Int, bottom: Int, scale: Double) {
            val objc = toolkit.ui.host.Objc
            MemoryStack.stackPush().use { stack ->
                // AppKit's screens count up from the main screen's bottom, AWT's down from its top.
                val frame = stack.doubles(left.toDouble(), (bottom - top - HEIGHT).toDouble(), WIDTH.toDouble(), HEIGHT.toDouble())
                val made = objc.obj(objc.cls("NSPanel"), "alloc")
                panel = objc.obj(
                    made, "initWithContentRect:styleMask:backing:defer:", objc.fourDoubles(MemoryUtil.memAddress(frame)),
                    objc.long(NS_BORDERLESS or NS_NONACTIVATING_PANEL), objc.long(NS_BACKING_BUFFERED), objc.bool(false),
                )
            }
            check(panel != 0L) { "the opening card's panel could not be made" }
            objc.call(panel, "setReleasedWhenClosed:", objc.bool(false))
            objc.call(panel, "setOpaque:", objc.bool(false))
            objc.call(panel, "setBackgroundColor:", objc.id(objc.obj(objc.cls("NSColor"), "clearColor")))
            objc.call(panel, "setHasShadow:", objc.bool(false))
            objc.call(panel, "setIgnoresMouseEvents:", objc.bool(true))
            objc.call(panel, "setLevel:", objc.long(NS_FLOATING_WINDOW_LEVEL))
            val content = objc.obj(panel, "contentView")
            objc.call(content, "setWantsLayer:", objc.bool(true))
            layer = objc.obj(content, "layer")
            check(layer != 0L) { "the opening card's panel has no layer" }
            objc.call(layer, "setContentsScale:", objc.double(scale))
        }

        /** Core Graphics' calls the card makes, through libffi. */
        private class Calls {
            private val graphics = toolkit.ui.host.Objc.load("CoreGraphics")
            private val foundation = toolkit.ui.host.Objc.load("CoreFoundation")

            private fun function(library: org.lwjgl.system.SharedLibrary, name: String, returns: NativeFunction.Type, vararg arguments: NativeFunction.Type) =
                NativeFunction(library.getFunctionAddress(name).also { check(it != 0L) { "no $name" } }, returns, *arguments)

            private val colourSpace = function(graphics, "CGColorSpaceCreateDeviceRGB", POINTER).call()
            private val data = function(foundation, "CFDataCreate", POINTER, POINTER, POINTER, LONG)
            private val provider = function(graphics, "CGDataProviderCreateWithCFData", POINTER, POINTER)
            private val providerRelease = function(graphics, "CGDataProviderRelease", VOID, POINTER)
            private val create = function(graphics, "CGImageCreate", POINTER, LONG, LONG, LONG, LONG, LONG, POINTER, UINT, POINTER, POINTER, BYTE, INT)
            val release = function(foundation, "CFRelease", VOID, POINTER)

            /**
             * An image (retained) of a copy of the [width] × [height] pixels at [address]: Java's premultiplied ARGB as it
             * lies in memory, B, G, R, A.
             */
            fun image(address: Long, width: Int, height: Int): Long {
                val bytes = data.call(0L, address, width.toLong() * height * 4)
                val source = provider.call(bytes)
                release.call(bytes)
                try {
                    return create.call(
                        width.toLong(), height.toLong(), 8, 32, width * 4L, colourSpace,
                        ALPHA_PREMULTIPLIED_FIRST or BYTE_ORDER_32_LITTLE, source, 0L, 0L, 0L,
                    ).also { check(it != 0L) { "no image for the opening card" } }
                } finally {
                    providerRelease.call(source)
                }
            }
        }

        private companion object {
            val calls: Calls by lazy { Calls() }

            val VOID = NativeFunction.Type.VOID
            val BYTE = NativeFunction.Type.BYTE
            val INT = NativeFunction.Type.INT
            val UINT = NativeFunction.Type.UINT
            val LONG = NativeFunction.Type.LONG
            val POINTER = NativeFunction.Type.POINTER

            const val NS_BORDERLESS = 0L
            const val NS_NONACTIVATING_PANEL = 1L shl 7
            const val NS_BACKING_BUFFERED = 2L
            const val NS_FLOATING_WINDOW_LEVEL = 3L
            const val ALPHA_PREMULTIPLIED_FIRST = 2L
            const val BYTE_ORDER_32_LITTLE = 2L shl 12

            /** How long the main thread may take to make the panel before the card is drawn by Swing instead. */
            const val MAKE_WAIT_MILLIS = 5_000L

            /** How long closing waits for the card's panel to go. */
            const val CLOSE_WAIT_MILLIS = 2_000L
        }
    }
}
