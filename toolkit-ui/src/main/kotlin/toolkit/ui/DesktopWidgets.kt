package toolkit.ui

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import java.awt.Cursor
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The desktop's [WidgetPlatform], found as a service by the widgets (toolkit-widgets): tips and popups as layers of
 * the one window they open in ([toolkit.ui.host.SceneWindow]), never windows of their own; the system's pointer
 * shapes.
 */
class DesktopWidgets : WidgetPlatform {
    override val acrossPointer: PointerIcon get() = toolkit.ui.host.PointerShapes.of(Cursor.E_RESIZE_CURSOR)

    override val upDownPointer: PointerIcon get() = toolkit.ui.host.PointerShapes.of(Cursor.N_RESIZE_CURSOR)

    override val scrollPointer: PointerIcon get() = toolkit.ui.host.PointerShapes.of(Cursor.MOVE_CURSOR)

    /** None: the one-window host's menus draw no shadow. */
    override val popupShadows: Boolean get() = false

    @Composable
    override fun Tip(offset: DpOffset, pointer: androidx.compose.ui.geometry.Offset, onStray: () -> Unit, content: @Composable () -> Unit) {
        // Shown, it goes as the pointer goes on, whatever the layout it tips heard of it: a pointer dragged out of the
        // window and let go there sends it nothing more.
        val pointerOnScreen = LocalPointerOnScreen.current
        val stray by androidx.compose.runtime.rememberUpdatedState(onStray)
        LaunchedEffect(Unit) {
            val from = pointerOnScreen() ?: return@LaunchedEffect
            while (true) {
                kotlinx.coroutines.delay(TIP_WATCH_MILLIS)
                val now = pointerOnScreen() ?: break
                if (kotlin.math.abs(now.x - from.x) + kotlin.math.abs(now.y - from.y) > TIP_STRAY) {
                    stray()
                    break
                }
            }
        }
        TipLayer(offset, content)
    }

    /** A layer of the window's own scene, its content in the editor's theme. */
    @Composable
    override fun Popup(
        placement: androidx.compose.ui.window.PopupPositionProvider,
        onDismissRequest: (() -> Unit)?,
        focusable: Boolean,
        onPreviewKeyEvent: ((androidx.compose.ui.input.key.KeyEvent) -> Boolean)?,
        content: @Composable () -> Unit,
    ) {
        // At the window's own density, for it to fit what the theme draws at the interface size.
        AtWindowDensity {
            androidx.compose.ui.window.Popup(
                popupPositionProvider = placement,
                onDismissRequest = onDismissRequest,
                properties = PopupProperties(focusable = focusable),
                onPreviewKeyEvent = onPreviewKeyEvent,
            ) {
                EditorTheme(content)
            }
        }
    }
}

/**
 * Where the system's pointer is on the screen, as a shown [HoverTip] watches it; a test gives one of its own, so the real
 * pointer, moved by whoever uses the machine, puts no tip away.
 */
val LocalPointerOnScreen = androidx.compose.runtime.staticCompositionLocalOf<() -> java.awt.Point?> {
    { if (OffScreen.running) java.awt.Point(OffScreen.AT, OffScreen.AT) else runCatching { java.awt.MouseInfo.getPointerInfo()?.location }.getOrNull() }
}

/**
 * Whether the interface runs off the screen (`toolkit.offScreen`): its windows, its tips and hover previews
 * where no screen shows them, wherever the system's pointer is, as checks run it, which never show anything on the
 * screen of whoever uses the machine.
 */
object OffScreen {
    /** The system property that says it runs off the screen. */
    const val PROPERTY = "toolkit.offScreen"

    val running: Boolean get() = System.getProperty(PROPERTY) == "true"

    /** Runs the process off the screen from here on ([running]), before its first window: [install]ed. */
    fun start() {
        System.setProperty(PROPERTY, "true")
        install()
    }

    /** Off every screen, on both axes: where a window goes that nothing else can hide (macOS, until it has hiding of its own). */
    const val AT = -20000

    /**
     * Whether the process runs on a display of its own, which no one sits at: the private Xvfb Gradle starts for tasks that
     * open windows ([TOOLKIT_PRIVATE_DISPLAY]), or on Windows a private desktop ([toolkit.ui.host.PrivateDesktop]).
     * Windows there are hidden by the display itself, and its window manager places and maximises them as on any desktop.
     */
    val privateDisplay: Boolean get() = System.getenv("TOOLKIT_PRIVATE_DISPLAY") == "1" || toolkit.ui.host.PrivateDesktop.here

    /**
     * Where its windows open, on both axes: on the main screen on a private display or desktop, where no one sees the
     * screen, and on X11, where they are unviewable wherever they stand ([toolkit.ui.host.X11Hidden]); off every
     * screen on macOS, as nothing else hides a window there yet.
     */
    val spot: Int get() = if (System.getProperty("os.name").orEmpty().startsWith("Mac") && !privateDisplay) AT else 0

    /**
     * Where a window or dialog opens: [onScreen] as the person runs the interface, off every screen as checks run it,
     * so nothing it opens, a question or an error among them, shows on the screen of whoever uses the machine.
     */
    fun position(onScreen: androidx.compose.ui.window.WindowPosition): androidx.compose.ui.window.WindowPosition =
        if (running) androidx.compose.ui.window.WindowPosition(spot.dp, spot.dp).also { install() } else onScreen

    private val installed = java.util.concurrent.atomic.AtomicBoolean()

    /**
     * Running off the screen, every window of the process opens without taking the system's focus: as each gets its
     * native window, before it is shown, it is set not to ask for focus, so whoever uses the machine keeps typing where
     * they were. On a private display or desktop nothing more is needed, as no one sees it; on Windows it runs nowhere
     * else ([toolkit.ui.host.PrivateDesktop]). On a person's X11 display
     * each is made unviewable before it maps ([toolkit.ui.host.X11Hidden]), and its interface draws off screen, where
     * captures read it. One that could not be hidden goes off every screen. Called again, it changes nothing.
     */
    fun install() {
        if (!running || !installed.compareAndSet(false, true)) return
        val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")
        // Windows shows a window off every screen on the person's taskbar, and composes none drawn with OpenGL there.
        check(!windows || privateDisplay) {
            "off the screen, Windows runs this on a private desktop: started by its app's launcher, or through ${toolkit.files.Product.id}-desktop " +
                "(a build that opens windows: ${toolkit.files.Product.id}-desktop gradlew.bat --no-daemon <tasks>)"
        }
        java.awt.Toolkit.getDefaultToolkit().addAWTEventListener({ event ->
            if (!running) return@addAWTEventListener
            // Shown: hidden again, as a window moved back onto a screen after it got its native window must not stay there.
            if (event.id == java.awt.event.ComponentEvent.COMPONENT_SHOWN) {
                (event.source as? java.awt.Window)?.let { hide(it, windows) }
                return@addAWTEventListener
            }
            val changed = event as? java.awt.event.HierarchyEvent ?: return@addAWTEventListener
            val window = changed.changed as? java.awt.Window ?: return@addAWTEventListener
            if (changed.changeFlags and java.awt.event.HierarchyEvent.DISPLAYABILITY_CHANGED.toLong() == 0L || !window.isDisplayable) return@addAWTEventListener
            window.isAutoRequestFocus = false
            // On a private display its pixels are kept (toolkit.ui.host.X11WindowPixels), for captures of windows
            // the interface does not draw to read; on a person's X11 display it is made unviewable before it maps.
            if (!windows && privateDisplay) toolkit.ui.host.X11WindowPixels.keep(window)
            hide(window, windows)
        }, java.awt.AWTEvent.HIERARCHY_EVENT_MASK or java.awt.AWTEvent.COMPONENT_EVENT_MASK)
    }

    /**
     * Shows [window] nowhere: on a private display or desktop left where it is, on a person's X11 display unviewable
     * ([toolkit.ui.host.X11Hidden]), off every screen where neither (macOS).
     */
    private fun hide(window: java.awt.Window, windows: Boolean) {
        // A private display hides it: a window moved off its screen is put back by a window manager.
        if (privateDisplay) return
        if (!windows && toolkit.ui.host.X11Hidden.hide(window)) return
        if (window.x <= AT / 2 && window.y <= AT / 2) return
        window.setLocation(AT, AT)
    }

    /** Whether [window] shows on no screen anyone sees: on a private display or desktop, unviewable on X11, or wholly off every screen. */
    fun shownNowhere(window: java.awt.Window): Boolean {
        if (privateDisplay) return true
        if (toolkit.ui.host.X11Hidden.holds(window) && !toolkit.ui.host.X11Hidden.viewable(window)) return true
        val screens = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration.bounds }
        return screens.none { it.intersects(window.bounds) }
    }

    /** Where a dialog opens, as [position]: in the middle of the screen as the person runs it, as Compose opens one. */
    val dialogPosition: androidx.compose.ui.window.WindowPosition get() = position(androidx.compose.ui.window.WindowPosition(Alignment.Center))
}

/** How often a shown tip looks where the pointer is, and how far, in the screen's units, it may go before the tip goes. */
private const val TIP_WATCH_MILLIS = 150L
private const val TIP_STRAY = 24

/**
 * Shows [content] [offset] from the pointer as a layer of the window's own scene, on the one-window host: kept inside
 * the window, below the pointer where it fits and above it where not. Nothing in it takes the pointer.
 */
@Composable
private fun TipLayer(offset: DpOffset, content: @Composable () -> Unit) {
    val host = toolkit.ui.host.LocalSceneWindow.current ?: return
    val pointer = LocalPointerOnScreen.current() ?: return
    val canvas = host.canvas
    if (!canvas.isShowing) return
    val scale = canvas.graphicsConfiguration.defaultTransform.scaleX
    val origin = canvas.locationOnScreen
    val interfaceSize = LocalInterfaceSize.current
    // The pointer in the window's pixels, as the scene lays out.
    val x = ((pointer.x - origin.x) * scale).roundToInt()
    val y = ((pointer.y - origin.y) * scale).roundToInt()
    val provider = remember(x, y, offset, interfaceSize, scale) {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize,
                layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize,
            ): androidx.compose.ui.unit.IntOffset {
                val across = (x + offset.x.value * interfaceSize * scale).roundToInt()
                val below = (y + offset.y.value * interfaceSize * scale).roundToInt()
                val left = across.coerceAtMost(windowSize.width - popupContentSize.width).coerceAtLeast(0)
                val top = if (below + popupContentSize.height <= windowSize.height) below else (y - popupContentSize.height - (4 * scale).roundToInt()).coerceAtLeast(0)
                return androidx.compose.ui.unit.IntOffset(left, top)
            }
        }
    }
    androidx.compose.ui.window.Popup(popupPositionProvider = provider, properties = androidx.compose.ui.window.PopupProperties(focusable = false)) {
        EditorTheme(content)
    }
}

/** The system's clipboard, as text. Another program can hold it a moment, so a read finds nothing and a write is lost. */
object SystemClipboard {
    fun text(): String? = runCatching {
        java.awt.Toolkit.getDefaultToolkit().systemClipboard.getData(java.awt.datatransfer.DataFlavor.stringFlavor) as String
    }.getOrNull()

    fun put(text: String) {
        runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(text), null) }
    }
}
/** [shape]'s outlines as polygons of whole pixels, x and y by turns, its curves cut into straight runs a quarter pixel close. */
fun outlinesOf(shape: java.awt.Shape): List<IntArray> {
    val outlines = ArrayList<IntArray>()
    var current = ArrayList<Int>()
    val iterator = shape.getPathIterator(null, 0.25)
    val point = DoubleArray(6)
    while (!iterator.isDone) {
        when (iterator.currentSegment(point)) {
            java.awt.geom.PathIterator.SEG_MOVETO -> {
                if (current.size >= 6) outlines += current.toIntArray()
                current = ArrayList()
                current += kotlin.math.round(point[0]).toInt(); current += kotlin.math.round(point[1]).toInt()
            }
            java.awt.geom.PathIterator.SEG_LINETO -> {
                current += kotlin.math.round(point[0]).toInt(); current += kotlin.math.round(point[1]).toInt()
            }
            java.awt.geom.PathIterator.SEG_CLOSE -> {
                if (current.size >= 6) outlines += current.toIntArray()
                current = ArrayList()
            }
        }
        iterator.next()
    }
    if (current.size >= 6) outlines += current.toIntArray()
    return outlines
}


