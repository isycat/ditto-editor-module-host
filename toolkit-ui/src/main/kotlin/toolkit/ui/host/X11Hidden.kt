package toolkit.ui.host

import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.linux.X11
import toolkit.lwjgl.LwjglSetup
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type.INT
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.UINT
import toolkit.lwjgl.NativeFunction.Type.ULONG
import java.awt.Component

/**
 * Windows shown nowhere on an X11 display a person sits at (or XWayland's, where AWT runs on Wayland): each top-level
 * window is made a child of a window of this process's own that is never mapped, before AWT maps it. Mapped under an
 * unmapped parent, a window is unviewable: the server shows none of it, gives it no input, and no window manager
 * manages it or lists it (its map is no request to one, as it is not the root's child), while AWT has it shown, sized
 * and placed as on a screen, modal dialogs and all. An unviewable window owns no pixels, so the interface draws such a
 * window off screen, on a target of its own ([GlSurface]), which captures read.
 *
 * Through a connection of its own, which holds the parent for the process's life; each call whole under a lock.
 */
object X11Hidden {
    private class Calls {
        private val x11 = X11.getLibrary()

        private fun f(name: String, returns: NativeFunction.Type, vararg arguments: NativeFunction.Type): NativeFunction =
            NativeFunction(x11.getFunctionAddress(name).also { check(it != 0L) { "${x11.name} has no $name" } }, returns, *arguments)

        val createSimpleWindow = f("XCreateSimpleWindow", ULONG, POINTER, ULONG, INT, INT, UINT, UINT, UINT, ULONG, ULONG)
        val reparent = f("XReparentWindow", INT, POINTER, ULONG, ULONG, INT, INT)
        val queryTree = f("XQueryTree", INT, POINTER, ULONG, POINTER, POINTER, POINTER, POINTER)
        val sync = f("XSync", INT, POINTER, INT)
        val free = f("XFree", INT, POINTER)
        val defaultRoot = f("XDefaultRootWindow", ULONG, POINTER)
        val getAttributes = f("XGetWindowAttributes", INT, POINTER, ULONG, POINTER)
    }

    private class Connection(val calls: Calls, val display: Long, val parent: Long)

    private val connection: Connection? by lazy {
        if (!System.getProperty("os.name").orEmpty().startsWith("Linux") || System.getenv("DISPLAY").isNullOrEmpty()) return@lazy null
        val calls = runCatching { LwjglSetup.ensure(); Calls() }.getOrNull() ?: return@lazy null
        val display = X11.XOpenDisplay(null as CharSequence?)
        if (display == 0L) return@lazy null
        // One pixel, never mapped: its children are never viewable.
        val parent = calls.createSimpleWindow.call(display, calls.defaultRoot.call(display), 0L, 0L, 1L, 1L, 0L, 0L, 0L)
        calls.sync.call(display, 0L)
        if (parent == 0L) {
            X11.XCloseDisplay(display)
            return@lazy null
        }
        Connection(calls, display, parent)
    }

    /** Whether windows can be hidden so here: an X11 display, reached. */
    val available: Boolean get() = connection != null

    /**
     * Makes [window]'s top-level window a child of the never-mapped parent, so it shows nowhere from its first map on;
     * whether it could. Called once AWT has made its native window, before it is shown.
     */
    fun hide(window: java.awt.Window): Boolean {
        val connection = connection ?: return false
        val handle = handle(window) ?: return false
        return synchronized(connection) {
            val top = topLevel(connection, handle) ?: return false
            if (top.parent != connection.parent) connection.calls.reparent.call(connection.display, top.window, connection.parent, 0L, 0L)
            connection.calls.sync.call(connection.display, 0L)
            true
        }
    }

    /** Whether [component]'s window is one [hide] hid: a child of the never-mapped parent. */
    fun holds(component: Component): Boolean {
        val connection = connection ?: return false
        val handle = handle(component) ?: return false
        return synchronized(connection) { topLevel(connection, handle)?.parent == connection.parent }
    }

    /** Whether the server shows any of [component]'s window: viewable, as the server says (XGetWindowAttributes' map_state). */
    fun viewable(component: Component): Boolean {
        val connection = connection ?: return false
        val handle = handle(component) ?: return false
        return synchronized(connection) {
            MemoryStack.stackPush().use { stack ->
                // XWindowAttributes is 136 bytes on 64-bit Linux; map_state is the int at 92.
                val attributes = stack.calloc(1, 136)
                connection.calls.getAttributes.call(connection.display, handle, MemoryUtil.memAddress(attributes)) != 0L &&
                    MemoryUtil.memGetInt(MemoryUtil.memAddress(attributes) + MAP_STATE) == IS_VIEWABLE
            }
        }
    }

    private fun handle(component: Component): Long? = runCatching { NativeWindow.of(component) }.getOrNull()?.takeIf { it != 0L }

    private class TopLevel(val window: Long, val parent: Long)

    /** The window holding [window] whose parent is the root or the never-mapped parent, with that parent. */
    private fun topLevel(connection: Connection, window: Long): TopLevel? = MemoryStack.stackPush().use { stack ->
        val root = stack.mallocLong(1)
        val parent = stack.mallocLong(1)
        val children = stack.mallocPointer(1)
        val count = stack.mallocInt(1)
        var at = window
        repeat(16) {
            if (connection.calls.queryTree.call(connection.display, at, MemoryUtil.memAddress(root), MemoryUtil.memAddress(parent), MemoryUtil.memAddress(children), MemoryUtil.memAddress(count)) == 0L) return null
            children.get(0).takeIf { it != 0L }?.let { connection.calls.free.call(it) }
            val up = parent.get(0)
            if (up == 0L) return null
            if (up == root.get(0) || up == connection.parent) return TopLevel(at, up)
            at = up
        }
        null
    }

    private const val MAP_STATE = 92L
    private const val IS_VIEWABLE = 2
}
