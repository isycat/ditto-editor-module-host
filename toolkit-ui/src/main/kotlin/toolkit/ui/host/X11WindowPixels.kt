package toolkit.ui.host

import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.linux.LinuxLibrary
import toolkit.lwjgl.Xlib
import toolkit.lwjgl.LwjglSetup
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type.INT
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.UINT
import toolkit.lwjgl.NativeFunction.Type.ULONG
import java.awt.Component
import java.awt.image.BufferedImage

/**
 * A window's own pixels on X11, wherever it stands, off every screen as well: X11's counterpart of Windows' cloaking and
 * PrintWindow. [keep] has the X server keep a window's pixels in a pixmap of its own (the Composite extension's
 * automatic redirection), so what it draws, its OpenGL and Vulkan content too, is kept even where no screen shows it;
 * [image] reads them back. An app run off the screen keeps every window so, and a capture reads them.
 *
 * Through a connection of its own, each call whole under a lock; null calls where the server or its libraries lack
 * Composite.
 */
object X11WindowPixels {
    private class Calls {
        private val x11 = Xlib.library
        private val composite = LinuxLibrary("libXcomposite.so.1")

        private fun f(library: org.lwjgl.system.SharedLibrary, name: String, returns: NativeFunction.Type, vararg arguments: NativeFunction.Type): NativeFunction =
            NativeFunction(library.getFunctionAddress(name).also { check(it != 0L) { "${library.name} has no $name" } }, returns, *arguments)

        val queryExtension = f(composite, "XCompositeQueryExtension", INT, POINTER, POINTER, POINTER)
        val redirect = f(composite, "XCompositeRedirectWindow", NativeFunction.Type.VOID, POINTER, ULONG, INT)
        val namePixmap = f(composite, "XCompositeNameWindowPixmap", ULONG, POINTER, ULONG)
        val freePixmap = f(x11, "XFreePixmap", INT, POINTER, ULONG)
        val getImage = f(x11, "XGetImage", POINTER, POINTER, ULONG, INT, INT, UINT, UINT, ULONG, INT)
        val queryTree = f(x11, "XQueryTree", INT, POINTER, ULONG, POINTER, POINTER, POINTER, POINTER)
        val sync = f(x11, "XSync", INT, POINTER, INT)
        val free = f(x11, "XFree", INT, POINTER)
    }

    private class Connection(val calls: Calls, val display: Long) {
        /** The top-level windows redirected through this connection, each once. */
        val redirected = HashSet<Long>()

        /** Has the server keep [top]'s pixels, where this connection has not yet. Under the connection's lock. */
        fun redirect(top: Long) {
            if (!redirected.add(top)) return
            // Automatic: the server still shows it where a screen does; a compositor's own redirection takes nothing from it.
            calls.redirect.call(display, top, REDIRECT_AUTOMATIC)
            calls.sync.call(display, 0L)
        }
    }

    private val connection: Connection? by lazy {
        if (!System.getProperty("os.name").orEmpty().startsWith("Linux") || System.getenv("DISPLAY").isNullOrEmpty()) return@lazy null
        val calls = runCatching { LwjglSetup.ensure(); Calls() }.getOrNull() ?: return@lazy null
        val display = Xlib.openDisplay()
        if (display == 0L) return@lazy null
        val has = MemoryStack.stackPush().use { stack -> calls.queryExtension.call(display, MemoryUtil.memAddress(stack.mallocInt(1)), MemoryUtil.memAddress(stack.mallocInt(1))) != 0L }
        if (!has) {
            Xlib.closeDisplay(display)
            return@lazy null
        }
        Connection(calls, display)
    }

    /** Whether windows' pixels can be kept and read here. */
    val available: Boolean get() = connection != null

    /**
     * Has the server keep [component]'s window's pixels, all its window holds, from now on; whether it could. Made before
     * the window draws, so all it draws is kept.
     */
    fun keep(component: Component): Boolean {
        val connection = connection ?: return false
        val handle = runCatching { NativeWindow.of(component) }.getOrNull()?.takeIf { it != 0L } ?: return false
        return synchronized(connection) {
            connection.redirect(topLevel(connection, handle))
            true
        }
    }

    /**
     * The window [handle] (a window AWT made, or a native child within one) and all it holds, [width] by [height] pixels
     * from its top-level window's corner, as kept ([keep]); fails where they cannot be read.
     */
    fun image(handle: Long, width: Int, height: Int): BufferedImage {
        val connection = checkNotNull(connection) { "windows cannot be read here" }
        require(width > 0 && height > 0) { "the window is ${width}x$height" }
        val calls = connection.calls
        val display = connection.display
        synchronized(connection) {
            val top = topLevel(connection, handle)
            // Kept as it stood before a window manager put it in a frame of its own: the frame, now the top-level window
            // and what the window's bounds span (its decorations too), is kept from here on.
            connection.redirect(top)
            val pixmap = calls.namePixmap.call(display, top)
            check(pixmap != 0L) { "the window's pixels are not kept" }
            try {
                val image = calls.getImage.call(display, pixmap, 0L, 0L, width.toLong(), height.toLong(), ALL_PLANES, Z_PIXMAP)
                check(image != 0L) { "the window's pixels could not be read" }
                try {
                    // XImage: its data, bytes a row and bits a pixel where Xlib keeps them.
                    val data = MemoryUtil.memGetAddress(image + 16)
                    val stride = MemoryUtil.memGetInt(image + 44)
                    val bits = MemoryUtil.memGetInt(image + 48)
                    check(bits == 32) { "the window's pixels are $bits bits each" }
                    val out = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
                    val row = IntArray(width)
                    for (y in 0 until height) {
                        MemoryUtil.memIntBuffer(data + y.toLong() * stride, width).get(row)
                        out.setRGB(0, y, width, 1, row, 0, width)
                    }
                    MemoryUtil.memGetAddress(image + 16).takeIf { it != 0L }?.let { calls.free.call(it) }
                    return out
                } finally {
                    calls.free.call(image)
                }
            } finally {
                calls.freePixmap.call(display, pixmap)
                calls.sync.call(display, 0L)
            }
        }
    }

    /** The window among the root's children that holds [window]. */
    private fun topLevel(connection: Connection, window: Long): Long = MemoryStack.stackPush().use { stack ->
        val root = stack.mallocLong(1)
        val parent = stack.mallocLong(1)
        val children = stack.mallocPointer(1)
        val count = stack.mallocInt(1)
        var at = window
        repeat(16) {
            if (connection.calls.queryTree.call(connection.display, at, MemoryUtil.memAddress(root), MemoryUtil.memAddress(parent), MemoryUtil.memAddress(children), MemoryUtil.memAddress(count)) == 0L) return at
            children.get(0).takeIf { it != 0L }?.let { connection.calls.free.call(it) }
            val up = parent.get(0)
            if (up == 0L || up == root.get(0)) return at
            at = up
        }
        at
    }

    private const val REDIRECT_AUTOMATIC = 0L
    private const val Z_PIXMAP = 2L
    private const val ALL_PLANES = -1L
}
