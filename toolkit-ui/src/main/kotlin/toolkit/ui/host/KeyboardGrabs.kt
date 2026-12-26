package toolkit.ui.host

import org.lwjgl.system.MemoryUtil
import toolkit.lwjgl.LwjglSetup
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type.INT
import toolkit.lwjgl.NativeFunction.Type.LONG
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.ULONG
import toolkit.lwjgl.Xlib
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The keyboard taken by another program while the window in use stays the one in use, as X11's window managers do for
 * Alt+Tab with one window, or as a window is dragged by Alt: the keys let go meanwhile go to that program. X tells the
 * window (FocusOut, NotifyGrab), but AWT keeps that to itself, so it is asked for on a connection of its own. Nothing
 * where there is no X server: Windows and macOS have no such taking.
 */
object KeyboardGrabs {
    private val x11 = System.getProperty("os.name").orEmpty().startsWith("Linux") && !System.getenv("DISPLAY").isNullOrEmpty()

    /**
     * Calls [taken] once, on a thread of its own, if the keyboard is taken before what this returns is closed. For as long
     * as a key is held: each watch has a thread and a connection.
     */
    fun watch(taken: () -> Unit): AutoCloseable {
        val over = AtomicBoolean(false)
        if (x11) {
            Thread({ runCatching { if (taken(over)) taken() } }, "keyboard grabs").apply { isDaemon = true }.start()
        }
        return AutoCloseable { over.set(true) }
    }

    /** Whether the keyboard was taken from the window that has it now before the watch was [over]. */
    private fun taken(over: AtomicBoolean): Boolean {
        LwjglSetup.ensure()
        val display = Xlib.openDisplay()
        if (display == 0L) return false
        val event = MemoryUtil.nmemAllocChecked(EVENT_SIZE)
        try {
            Calls.focus.call(display, event, event + 8)
            val window = MemoryUtil.memGetLong(event)
            // None, or whichever window the pointer is in.
            if (window <= 1) return false
            Calls.select.call(display, window, FOCUS_CHANGE_MASK)
            Calls.sync.call(display, 0)
            while (!over.get()) {
                if (Calls.pending.call(display).toInt() == 0) {
                    Thread.sleep(LOOK_MS)
                    continue
                }
                Calls.next.call(display, event)
                if (MemoryUtil.memGetInt(event) == FOCUS_OUT && MemoryUtil.memGetInt(event + MODE_AT) == NOTIFY_GRAB) return !over.get()
            }
            return false
        } finally {
            MemoryUtil.nmemFree(event)
            Xlib.closeDisplay(display)
        }
    }

    private object Calls {
        private fun x(name: String, vararg arguments: NativeFunction.Type) =
            NativeFunction(Xlib.library.getFunctionAddress(name).also { check(it != 0L) { "Xlib has no $name" } }, INT, *arguments)

        val focus = x("XGetInputFocus", POINTER, POINTER, POINTER)
        val select = x("XSelectInput", POINTER, ULONG, LONG)
        val sync = x("XSync", POINTER, INT)
        val pending = x("XPending", POINTER)
        val next = x("XNextEvent", POINTER, POINTER)
    }

    private const val FOCUS_CHANGE_MASK = 1L shl 21
    private const val FOCUS_OUT = 10
    private const val NOTIFY_GRAB = 1

    /** XEvent, and an XFocusChangeEvent's mode in it: after its type, serial, send_event, display and window. */
    private const val EVENT_SIZE = 192L
    private const val MODE_AT = 40L
    private const val LOOK_MS = 10L
}
