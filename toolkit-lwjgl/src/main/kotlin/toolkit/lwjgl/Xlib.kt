package toolkit.lwjgl

import org.lwjgl.system.MemoryUtil.NULL
import org.lwjgl.system.SharedLibrary
import org.lwjgl.system.linux.LinuxLibrary
import toolkit.lwjgl.NativeFunction.Type.INT
import toolkit.lwjgl.NativeFunction.Type.LONG
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.UINT
import toolkit.lwjgl.NativeFunction.Type.ULONG

/**
 * Xlib, the X11 client library, for Linux's halves of the interface's seams, in place of LWJGL's `X11` class. LWJGL
 * finds a library on the system's paths and then names it by calling dlopen inside dl_iterate_phdr
 * (`SharedLibraryUtil.getLibraryPath`), which takes glibc's two loader locks in the opposite order to a dlopen on any
 * other thread: as AWT loaded libXcursor beside it, a start waited for ever (PLAT-12). Its `X11` class has no setting to
 * be handed the library, so Xlib is opened here with a plain dlopen, which takes the locks in order, and its calls are
 * made through libffi. Also what Linux's other X libraries' bindings look their functions up beside ([library]).
 */
object Xlib {
    /** libX11, opened by name. */
    val library: SharedLibrary = runCatching { LinuxLibrary("libX11.so.6") }.getOrElse { LinuxLibrary("libX11.so") }

    /** X's GenericEvent event type, as XInput 2's events come. */
    const val GENERIC_EVENT = 35

    /** X's InputOutput window class. */
    const val INPUT_OUTPUT = 1

    /** X's CopyFromParent, for a window's depth, class or visual. */
    const val COPY_FROM_PARENT = 0

    private fun x(name: String, returns: NativeFunction.Type, vararg arguments: NativeFunction.Type) =
        NativeFunction(library.getFunctionAddress(name).also { check(it != NULL) { "Xlib has no $name" } }, returns, *arguments)

    private val open = x("XOpenDisplay", POINTER, POINTER)
    private val close = x("XCloseDisplay", INT, POINTER)
    private val screen = x("XDefaultScreen", INT, POINTER)
    private val root = x("XRootWindow", ULONG, POINTER, INT)
    private val create = x("XCreateWindow", ULONG, POINTER, ULONG, INT, INT, UINT, UINT, UINT, INT, UINT, POINTER, ULONG, POINTER)
    private val destroy = x("XDestroyWindow", INT, POINTER, ULONG)
    private val createColormap = x("XCreateColormap", ULONG, POINTER, ULONG, POINTER, INT)
    private val freeColormap = x("XFreeColormap", INT, POINTER, ULONG)

    /** A connection to the X server DISPLAY names; NULL where there is none. */
    fun openDisplay(): Long = open.call(NULL)

    fun closeDisplay(display: Long) {
        close.call(display)
    }

    fun defaultScreen(display: Long): Int = screen.call(display).toInt()

    fun rootWindow(display: Long, screen: Int): Long = root.call(display, screen.toLong())

    /** A window, as XCreateWindow makes it: [visual] is a Visual's address, [attributes] an XSetWindowAttributes'; 0 where it failed. */
    fun createWindow(
        display: Long, parent: Long, x: Int, y: Int, width: Int, height: Int, border: Int, depth: Int,
        windowClass: Int, visual: Long, mask: Long, attributes: Long,
    ): Long = create.call(
        display, parent, x.toLong(), y.toLong(), width.toLong(), height.toLong(), border.toLong(), depth.toLong(),
        windowClass.toLong(), visual, mask, attributes,
    )

    fun destroyWindow(display: Long, window: Long) {
        destroy.call(display, window)
    }

    /** A colormap for [visual], a Visual's address, with AllocNone or AllocAll ([alloc]). */
    fun createColormap(display: Long, window: Long, visual: Long, alloc: Int): Long =
        createColormap.call(display, window, visual, alloc.toLong())

    fun freeColormap(display: Long, colormap: Long) {
        freeColormap.call(display, colormap)
    }
}
