package toolkit.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import org.lwjgl.system.JNI
import org.lwjgl.system.Library
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.MemoryUtil.memAddress
import org.lwjgl.system.Platform
import toolkit.lwjgl.AwtHandles
import toolkit.lwjgl.LwjglSetup
import java.awt.Window

/**
 * The system's own window frames, through which an application colours its windows' frames and cuts them to shapes:
 * Windows' desktop window manager, and on Linux X11's window managers and its Shape extension (X11Shape).
 */
object WindowFrames {
    private const val IMMERSIVE_DARK_MODE = 20
    private const val IMMERSIVE_DARK_MODE_BEFORE_20H1 = 19
    private const val BORDER_COLOR = 34
    private const val CAPTION_COLOR = 35
    private const val TEXT_COLOR = 36
    private const val CORNER_PREFERENCE = 33
    private const val ROUND = 2

    /** DwmSetWindowAttribute, or 0 where there is none. */
    private val setAttribute: Long by lazy {
        // LWJGL sizes every thread's stack once, when first touched; the views' GPU needs the size it sets.
        LwjglSetup.ensure()
        if (Platform.get() != Platform.WINDOWS) 0L
        else runCatching { Library.loadNative(WindowFrames::class.java, "org.lwjgl", "dwmapi").getFunctionAddress("DwmSetWindowAttribute") }.getOrDefault(0L)
    }

    fun colour(window: Window, caption: Color, text: Color, border: Color) {
        // X11 takes no colours for the frames its window managers draw, only their dark or light variant.
        if (Platform.get() == Platform.LINUX) return toolkit.ui.host.X11Frame.themeVariant(window, dark = caption.luminance() < 0.5f)
        // macOS takes no colours for its title bars either, only their appearance, dark or light, which AWT sets from
        // the window's root pane.
        if (Platform.get() == Platform.MACOSX) {
            val appearance = if (caption.luminance() < 0.5f) "NSAppearanceNameDarkAqua" else "NSAppearanceNameAqua"
            (window as? javax.swing.RootPaneContainer)?.rootPane?.putClientProperty("apple.awt.windowAppearance", appearance)
            return
        }
        val function = setAttribute
        if (function == 0L) return
        val hwnd = handleOf(window) ?: return
        MemoryStack.stackPush().use { stack ->
            val value = stack.mallocInt(1)
            fun set(attribute: Int, to: Int): Boolean {
                value.put(0, to)
                return JNI.callPPI(hwnd, attribute, memAddress(value), Int.SIZE_BYTES, function) == 0
            }
            if (!set(IMMERSIVE_DARK_MODE, 1)) set(IMMERSIVE_DARK_MODE_BEFORE_20H1, 1)
            // Windows 10 takes no exact colours; dark is as near as it comes.
            set(CAPTION_COLOR, colorRef(caption))
            set(TEXT_COLOR, colorRef(text))
            set(BORDER_COLOR, colorRef(border))
        }
    }

    /**
     * Rounds [window]'s corners as Windows 11 rounds its own windows'. X11 rounds no window of its own: there the window
     * is cut to a rounded rectangle Windows 11's radius, cut again as its size changes and not cut while it fills the
     * screen. macOS draws its windows' corners itself.
     */
    fun round(window: Window) {
        if (Platform.get() == Platform.LINUX) return roundOnX11(window)
        val function = setAttribute
        if (function == 0L) return
        val hwnd = handleOf(window) ?: return
        MemoryStack.stackPush().use { stack ->
            val value = stack.mallocInt(1).put(0, ROUND)
            JNI.callPPI(hwnd, CORNER_PREFERENCE, memAddress(value), Int.SIZE_BYTES, function)
        }
    }

    /** Windows rounded on X11, each kept rounded by one listener. */
    private val rounded = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Window, Boolean>())

    private fun roundOnX11(window: Window) {
        fun apply() {
            if (!window.isDisplayable) return
            val filling = window is java.awt.Frame && window.extendedState and java.awt.Frame.MAXIMIZED_BOTH != 0
            val scale = window.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
            toolkit.ui.host.X11Shape.round(window, if (filling) 0 else kotlin.math.round(CORNER_RADIUS * scale).toInt())
        }
        apply()
        if (!rounded.add(window)) return
        window.addComponentListener(object : java.awt.event.ComponentAdapter() {
            override fun componentResized(event: java.awt.event.ComponentEvent) = apply()
            override fun componentShown(event: java.awt.event.ComponentEvent) = apply()
        })
        window.addWindowStateListener { apply() }
    }

    /**
     * Hides [window], made but not yet shown, from the screen until [showFirst] puts its first frame on it (Windows'
     * DWMWA_CLOAK, as the host's native windows on Windows are): what was on the screen before (the launcher's card)
     * stays until the window appears whole, never blank or white. True if it is hidden so. X11 and macOS show a window's
     * content no earlier than its first frame (an X11 recording at 60 frames a second showed no frame before it), so
     * there it is shown as it is.
     */
    fun cloak(window: Window): Boolean {
        val function = setAttribute
        if (function == 0L) return false
        val hwnd = handleOf(window) ?: return false
        return setCloaked(hwnd, true, function)
    }

    /** Whether this system hides a window so ([cloak]). */
    internal val cloaks: Boolean get() = setAttribute != 0L

    private fun setCloaked(hwnd: Long, cloaked: Boolean, function: Long): Boolean = MemoryStack.stackPush().use { stack ->
        val value = stack.mallocInt(1).put(0, if (cloaked) 1 else 0)
        JNI.callPPI(hwnd, CLOAK, memAddress(value), Int.SIZE_BYTES, function) == 0
    }

    /**
     * Puts [pixels] ([width] by [height] device pixels, BGRA, rows top down: the first frame, drawn and not yet presented)
     * on [surface], the window's drawing surface, with GDI, then shows [window], hidden since [cloak]. A graphics
     * card's present into a window shown nowhere may not reach it, or reaches it late, so the window would show blank;
     * what GDI paints is on it when it appears (the host's native windows do the same, docs/window-start.md). Where
     * painting fails the window is shown all the same. Returns whether GDI put every row of [pixels] on [surface].
     */
    fun showFirst(window: Window, surface: java.awt.Component, pixels: java.nio.ByteBuffer, width: Int, height: Int): Boolean {
        val rows = runCatching { handleOf(surface)?.let { paint(it, pixels, width, height) } }.getOrNull() ?: 0
        show(window)
        return rows == height
    }

    /** Shows [window], hidden since [cloak], whether or not it has its first frame, as when it closes before one. */
    fun show(window: Window) {
        val function = setAttribute
        if (function == 0L) return
        val hwnd = handleOf(window) ?: return
        composition?.next()
        setCloaked(hwnd, false, function)
    }

    /** Whether the system has [window] hidden (DWMWA_CLOAKED): for tests of [cloak]. False where there is no such thing. */
    internal fun hidden(window: Window): Boolean {
        val get = getAttribute
        if (get == 0L) return false
        val hwnd = handleOf(window) ?: return false
        return MemoryStack.stackPush().use { stack ->
            val value = stack.callocInt(1)
            JNI.callPPI(hwnd, CLOAKED, memAddress(value), Int.SIZE_BYTES, get) == 0 && value.get(0) != 0
        }
    }

    private val getAttribute: Long by lazy {
        if (setAttribute == 0L) 0L
        else runCatching { Library.loadNative(WindowFrames::class.java, "org.lwjgl", "dwmapi").getFunctionAddress("DwmGetWindowAttribute") }.getOrDefault(0L)
    }

    private const val CLOAKED = 14

    /** The calls [showFirst] paints with, on Windows. */
    private class Gdi {
        private val user32 = org.lwjgl.system.windows.WindowsLibrary("user32")
        private val gdi32 = org.lwjgl.system.windows.WindowsLibrary("gdi32")
        private val dwmapi = org.lwjgl.system.windows.WindowsLibrary("dwmapi")
        val getDc = user32.getFunctionAddress("GetDC")
        val releaseDc = user32.getFunctionAddress("ReleaseDC")
        val setDiBitsToDevice = gdi32.getFunctionAddress("SetDIBitsToDevice")
        val gdiFlush = gdi32.getFunctionAddress("GdiFlush")
        val dwmFlush = dwmapi.getFunctionAddress("DwmFlush")
        val all = listOf(getDc, releaseDc, setDiBitsToDevice, gdiFlush, dwmFlush)
    }

    private val gdi: Gdi? by lazy {
        if (setAttribute == 0L) null else runCatching { Gdi().takeIf { calls -> calls.all.none { it == 0L } } }.getOrNull()
    }

    /** The compositor's next frame, waited for on AWT's thread: a window shows after half a second whether or not it came. */
    private val composition: toolkit.ui.host.BoundedWait? by lazy {
        gdi?.let { calls -> toolkit.ui.host.BoundedWait("compositor frame", 500_000_000L) { JNI.invokeI(calls.dwmFlush) == 0 } }
    }

    /** [pixels] painted on the window [hwnd] at its top left, through SetDIBitsToDevice (twelve arguments: through libffi). */
    /** Puts [pixels] on [hwnd] with SetDIBitsToDevice; the rows it set. */
    private fun paint(hwnd: Long, pixels: java.nio.ByteBuffer, width: Int, height: Int): Int {
        val calls = gdi ?: return 0
        val dc = JNI.invokePP(hwnd, calls.getDc)
        if (dc == 0L) return 0
        return try {
            MemoryStack.stackPush().use { stack ->
                // BITMAPINFO: its header (40 bytes) and one unused colour; a negative height has the first row at the top.
                val info = stack.calloc(44)
                info.putInt(0, 40).putInt(4, width).putInt(8, -height).putShort(12, 1).putShort(14, 32)
                val p = org.lwjgl.system.libffi.LibFFI.ffi_type_pointer
                val i = org.lwjgl.system.libffi.LibFFI.ffi_type_sint32
                val types = listOf(p, i, i, i, i, i, i, i, i, p, p, i)
                val argTypes = stack.mallocPointer(types.size)
                types.forEach { argTypes.put(it) }
                argTypes.flip()
                val cif = org.lwjgl.system.libffi.FFICIF.malloc(stack)
                if (org.lwjgl.system.libffi.LibFFI.ffi_prep_cif(cif, org.lwjgl.system.libffi.LibFFI.FFI_DEFAULT_ABI, i, argTypes) != org.lwjgl.system.libffi.LibFFI.FFI_OK) return 0
                val handles = longArrayOf(dc, MemoryUtil.memAddress(pixels), memAddress(info))
                val words = listOf<Number>(handles[0], 0, 0, width, height, 0, 0, 0, height, handles[1], handles[2], 0)
                val values = stack.mallocPointer(words.size)
                for (word in words) {
                    val slot = stack.malloc(8, 8)
                    if (word is Long) slot.putLong(0, word) else slot.putInt(0, word.toInt())
                    values.put(memAddress(slot))
                }
                values.flip()
                val result = stack.malloc(8, 8)
                org.lwjgl.system.libffi.LibFFI.ffi_call(cif, calls.setDiBitsToDevice, result, values)
                JNI.invokeI(calls.gdiFlush)
                result.getInt(0)
            }
        } finally {
            JNI.invokePPI(hwnd, dc, calls.releaseDc)
        }
    }

    private const val CLOAK = 13

    /** Windows 11's corners' radius, in pixels at a scale of one. */
    private const val CORNER_RADIUS = 8.0

    /** [color] as a Windows COLORREF, 0x00BBGGRR. */
    private fun colorRef(color: Color): Int {
        val argb = color.toArgb()
        return (argb shr 16 and 0xFF) or (argb and 0xFF00) or (argb and 0xFF shl 16)
    }

    /**
     * The size of what [window]'s screen leaves free for windows, in device pixels: on Windows, whose exact size AWT's
     * whole logical pixels do not give at a scale such as 150%; null elsewhere, where a screen's scale is a whole number.
     */
    internal fun workArea(window: Window): androidx.compose.ui.unit.IntSize? {
        if (Platform.get() != Platform.WINDOWS) return null
        val hwnd = handleOf(window) ?: return null
        return MemoryStack.stackPush().use { stack ->
            val screen = org.lwjgl.system.windows.User32.MonitorFromWindow(hwnd, org.lwjgl.system.windows.User32.MONITOR_DEFAULTTONEAREST)
            val info = org.lwjgl.system.windows.MONITORINFOEX.calloc(stack).cbSize(org.lwjgl.system.windows.MONITORINFOEX.SIZEOF)
            if (!org.lwjgl.system.windows.User32.GetMonitorInfo(screen, info)) return null
            val work = info.rcWork()
            androidx.compose.ui.unit.IntSize(work.right() - work.left(), work.bottom() - work.top())
        }
    }

    /** [window]'s handle, through AWT's native interface, or null if it has none. */
    fun handleOf(window: java.awt.Component): Long? = AwtHandles.of(window)
}
