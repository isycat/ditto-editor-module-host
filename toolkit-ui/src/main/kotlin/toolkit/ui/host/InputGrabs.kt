package toolkit.ui.host

import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.linux.LinuxLibrary
import toolkit.lwjgl.LwjglSetup
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type.INT
import toolkit.lwjgl.NativeFunction.Type.LONG
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.ULONG
import toolkit.lwjgl.Xlib
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The keyboard or a click taken by another program while the window in use stays the one in use, as X11's window managers
 * take them for Alt+Tab with one window, and with Alt to move a window: the keys let go meanwhile, or the click, go to
 * that program. X tells of both (FocusOut with NotifyGrab; XInput 2's raw presses), but AWT keeps the first to itself and
 * asks for no other, so they are asked for on a connection of its own. Nothing where there is no X server: Windows and
 * macOS have no such taking.
 */
object InputGrabs {
    /** Whether this system has such a taking. */
    val known: Boolean = System.getProperty("os.name").orEmpty().startsWith("Linux") && !System.getenv("DISPLAY").isNullOrEmpty()

    /**
     * Until what this returns is closed, calls [pressed] as the mouse is pressed or its wheel turned, over any window and
     * whoever takes it, and [keyboardTaken] as the keyboard is, each on a thread of its own. For as long as a key is held:
     * each watch has a thread and a connection.
     */
    fun watch(pressed: () -> Unit, keyboardTaken: () -> Unit): AutoCloseable {
        val over = AtomicBoolean(false)
        if (known) Thread({ runCatching { listen(over, pressed, keyboardTaken) } }, "input grabs").apply { isDaemon = true }.start()
        return AutoCloseable { over.set(true) }
    }

    private fun listen(over: AtomicBoolean, pressed: () -> Unit, keyboardTaken: () -> Unit) {
        LwjglSetup.ensure()
        val display = Xlib.openDisplay()
        if (display == 0L) return
        val event = MemoryUtil.nmemAllocChecked(EVENT_SIZE)
        try {
            Calls.focus.call(display, event, event + 8)
            // 1 is whichever window the pointer is in, as with no window manager or one whose keyboard follows the mouse:
            // the root window is told of a grab then. 0 is none.
            val window = MemoryUtil.memGetLong(event).let { if (it == 1L) Xlib.rootWindow(display, Xlib.defaultScreen(display)) else it }
            if (window != 0L) Calls.select.call(display, window, FOCUS_CHANGE_MASK)
            // Without XInput 2 the keyboard alone is watched.
            val input = runCatching { selectPresses(display) }.getOrDefault(-1)
            Calls.sync.call(display, 0)
            while (!over.get()) {
                if (Calls.pending.call(display).toInt() == 0) {
                    Thread.sleep(LOOK_MS)
                    continue
                }
                Calls.next.call(display, event)
                val type = MemoryUtil.memGetInt(event)
                if (over.get()) return
                if (type == FOCUS_OUT && MemoryUtil.memGetInt(event + MODE_AT) == NOTIFY_GRAB) keyboardTaken()
                if (type == Xlib.GENERIC_EVENT && MemoryUtil.memGetInt(event + EXTENSION_AT) == input && MemoryUtil.memGetInt(event + EXTENSION_AT + 4) == RAW_BUTTON_PRESS) pressed()
            }
        } finally {
            MemoryUtil.nmemFree(event)
            Xlib.closeDisplay(display)
        }
    }

    /** Asks for every press of the mouse, which since XInput 2.1 comes whoever has the pointer grabbed: the extension's number, or -1 where there is none. */
    private fun selectPresses(display: Long): Int = MemoryStack.stackPush().use { stack ->
        val numbers = stack.mallocInt(3)
        val at = MemoryUtil.memAddress(numbers)
        if (Calls.extension.call(display, MemoryUtil.memAddress(stack.ASCII("XInputExtension")), at, at + 4, at + 8).toInt() == 0) return -1
        val opcode = numbers.get(0)
        val version = MemoryUtil.memAddress(stack.ints(2, 2))
        val library = LinuxLibrary("libXi.so.6")
        if (NativeFunction(library.getFunctionAddress("XIQueryVersion"), INT, POINTER, POINTER, POINTER).call(display, version, version + 4).toInt() != 0) return -1
        val bits = stack.calloc(4)
        bits.put(RAW_BUTTON_PRESS / 8, (1 shl RAW_BUTTON_PRESS % 8).toByte())
        // XIEventMask: the device (1, XIAllMasterDevices), the mask's length and the mask.
        val mask = stack.ncalloc(8, 1, 16)
        MemoryUtil.memPutInt(mask, 1)
        MemoryUtil.memPutInt(mask + 4, bits.capacity())
        MemoryUtil.memPutAddress(mask + 8, MemoryUtil.memAddress(bits))
        val root = Xlib.rootWindow(display, Xlib.defaultScreen(display))
        NativeFunction(library.getFunctionAddress("XISelectEvents"), INT, POINTER, ULONG, POINTER, INT).call(display, root, mask, 1)
        opcode
    }

    private object Calls {
        private fun x(name: String, vararg arguments: NativeFunction.Type) =
            NativeFunction(Xlib.library.getFunctionAddress(name).also { check(it != 0L) { "Xlib has no $name" } }, INT, *arguments)

        val focus = x("XGetInputFocus", POINTER, POINTER, POINTER)
        val select = x("XSelectInput", POINTER, ULONG, LONG)
        val extension = x("XQueryExtension", POINTER, POINTER, POINTER, POINTER, POINTER)
        val sync = x("XSync", POINTER, INT)
        val pending = x("XPending", POINTER)
        val next = x("XNextEvent", POINTER, POINTER)
    }

    private const val FOCUS_CHANGE_MASK = 1L shl 21
    private const val FOCUS_OUT = 10
    private const val NOTIFY_GRAB = 1
    private const val RAW_BUTTON_PRESS = 15

    /** XEvent; in it, after its type, serial, send_event and display, an XGenericEvent's extension and type, or a focus event's window and mode. */
    private const val EVENT_SIZE = 192L
    private const val EXTENSION_AT = 32L
    private const val MODE_AT = 40L
    private const val LOOK_MS = 10L
}
