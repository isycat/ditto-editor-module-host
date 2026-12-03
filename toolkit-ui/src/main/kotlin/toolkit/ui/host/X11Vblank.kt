package toolkit.ui.host

import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.linux.LinuxLibrary
import org.lwjgl.system.linux.X11
import toolkit.lwjgl.LwjglSetup
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.UINT
import toolkit.lwjgl.NativeFunction.Type.ULONG
import toolkit.lwjgl.NativeFunction.Type.VOID

/**
 * The screen's refreshes on X11, as Windows' DwmFlush gives them: [next] returns once the screen has started its next
 * refresh, so the interface draws once a refresh and never more often than the screen shows, whatever the swap interval.
 * Through the Present extension, which Mesa's own presentation paces by: a notification asked for at the next refresh
 * of the root window's screen (PresentNotifyMSC), waited for as its CompleteNotify arrives, on a connection of its own,
 * for at most a tenth of a second.
 * [open] gives null where the server has no Present extension or its libraries are missing.
 *
 * Calls come from one thread, the one pacing the interface's frames.
 */
internal class X11Vblank private constructor(
    private val display: Long,
    private val connection: Long,
    private val root: Long,
    private val special: Long,
    private val calls: Calls,
) : ScreenRefreshes {
    private var serial = 0L

    /**
     * Waits for the screen's next refresh to begin, for at most [MAX_WAIT_MILLIS]: true at the refresh, false where none
     * came in that time (a screen asleep gives none), the caller then pacing by time.
     */
    override fun next(): Boolean {
        // At the next refresh after the current one: a target already passed with divisor 1 and remainder 0 waits for
        // the next count the screen reaches.
        calls.notifyMsc.call(connection, root, ++serial, 0L, 1L, 0L)
        calls.flush.call(connection)
        val deadline = System.nanoTime() + MAX_WAIT_MILLIS * 1_000_000
        MemoryStack.stackPush().use { stack ->
            val wait = stack.calloc(8)
            while (true) {
                val event = calls.pollForSpecial.call(connection, special)
                if (event != 0L) {
                    calls.free.call(event)
                    return true
                }
                val left = (deadline - System.nanoTime()) / 1_000_000
                if (left <= 0 || !alive) return false
                // struct pollfd: the connection's socket, POLLIN.
                wait.putInt(0, fd).putShort(4, 1).putShort(6, 0)
                calls.poll.call(MemoryUtil.memAddress(wait), 1L, left)
            }
        }
    }

    /** Whether the connection still stands: one the server dropped tells no more refreshes. */
    override val alive: Boolean get() = calls.hasError.call(connection) == 0L

    private val fd = calls.fileDescriptor.call(connection).toInt()

    override fun close() {
        calls.unregister.call(connection, special)
        X11.XCloseDisplay(display)
    }

    private class Calls {
        private val x11xcb = LinuxLibrary("libX11-xcb.so.1")
        private val xcb = LinuxLibrary("libxcb.so.1")
        private val present = LinuxLibrary("libxcb-present.so.0")

        private fun f(library: LinuxLibrary, name: String, returns: NativeFunction.Type, vararg arguments: NativeFunction.Type): NativeFunction =
            NativeFunction(library.getFunctionAddress(name).also { check(it != 0L) { "${library.name} has no $name" } }, returns, *arguments)

        /** xcb_present_id, the extension's description, a variable of libxcb-present's. */
        val presentId: Long = present.getFunctionAddress("xcb_present_id").also { check(it != 0L) { "libxcb-present has no xcb_present_id" } }
        val connectionOf = f(x11xcb, "XGetXCBConnection", POINTER, POINTER)
        val extensionData = f(xcb, "xcb_get_extension_data", POINTER, POINTER, POINTER)
        val generateId = f(xcb, "xcb_generate_id", UINT, POINTER)
        val flush = f(xcb, "xcb_flush", NativeFunction.Type.INT, POINTER)
        val register = f(xcb, "xcb_register_for_special_xge", POINTER, POINTER, POINTER, UINT, POINTER)
        val unregister = f(xcb, "xcb_unregister_for_special_event", VOID, POINTER, POINTER)
        val pollForSpecial = f(xcb, "xcb_poll_for_special_event", POINTER, POINTER, POINTER)
        val fileDescriptor = f(xcb, "xcb_get_file_descriptor", NativeFunction.Type.INT, POINTER)
        val hasError = f(xcb, "xcb_connection_has_error", NativeFunction.Type.INT, POINTER)
        val poll = NativeFunction(LinuxLibrary("libc.so.6").getFunctionAddress("poll"), NativeFunction.Type.INT, POINTER, ULONG, NativeFunction.Type.INT)
        // Each returns an xcb_void_cookie_t, one 32-bit sequence number, returned as one.
        val selectInput = f(present, "xcb_present_select_input", UINT, POINTER, UINT, UINT, UINT)
        val notifyMsc = f(present, "xcb_present_notify_msc", UINT, POINTER, UINT, UINT, ULONG, ULONG, ULONG)
        val free = NativeFunction(LinuxLibrary("libc.so.6").getFunctionAddress("free"), VOID, POINTER)
    }

    companion object {
        /** XCB_PRESENT_EVENT_MASK_COMPLETE_NOTIFY. */
        private const val COMPLETE_NOTIFY = 2L

        /** The longest a wait for a refresh lasts: a 10 Hz screen's refresh. */
        const val MAX_WAIT_MILLIS = 100L

        /** The refreshes of the default display's screen, where Present gives them; null elsewhere. */
        fun open(): X11Vblank? {
            if (System.getenv("DISPLAY").isNullOrEmpty()) return null
            val calls = runCatching { LwjglSetup.ensure(); Calls() }.getOrNull() ?: return null
            val display = X11.XOpenDisplay(null as CharSequence?)
            if (display == 0L) return null
            try {
                val connection = calls.connectionOf.call(display)
                // xcb_query_extension_reply_t: its `present` byte after the response type, padding, sequence and length.
                val extension = calls.extensionData.call(connection, calls.presentId)
                if (extension == 0L || MemoryUtil.memGetByte(extension + 8) == 0.toByte()) {
                    X11.XCloseDisplay(display)
                    return null
                }
                val root = X11.XRootWindow(display, X11.XDefaultScreen(display))
                val events = calls.generateId.call(connection)
                calls.selectInput.call(connection, events, root, COMPLETE_NOTIFY)
                val special = calls.register.call(connection, calls.presentId, events, 0L)
                if (special == 0L) {
                    X11.XCloseDisplay(display)
                    return null
                }
                return X11Vblank(display, connection, root, special, calls)
            } catch (e: Throwable) {
                X11.XCloseDisplay(display)
                return null
            }
        }
    }
}
