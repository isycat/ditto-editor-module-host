package toolkit.ui.host

import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GLCapabilities
import org.lwjgl.opengl.WGL
import org.lwjgl.opengl.WGLEXTSwapControl
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.windows.GDI32
import org.lwjgl.system.windows.PIXELFORMATDESCRIPTOR
import org.lwjgl.system.windows.RECT
import org.lwjgl.system.windows.User32
import org.lwjgl.system.windows.WinBase
import toolkit.pictures.SharedPictures

/**
 * The interface's OpenGL context on Windows, through WGL: made on a device context of its own, in a pixel format every
 * window's device context then takes, as a context draws only on drawables of its own format. Made on a hidden window
 * of its own, which goes as soon as the context is made, so it can be made before any window is
 * ([GlContext.prepare]), on any thread: a context draws on any device context of its format. Its Linux counterpart is
 * [Egl].
 */
internal class Wgl : GlContext.System {
    init {
        // opengl32.dll before any pixel format is set: one set while Windows has it loaded for that call alone is none to
        // wglCreateContext (error 2000), and the first context, made before any window, failed.
        GL.getFunctionProvider()
    }

    /** The pixel format every window's device context takes, chosen as the context is made: declared before [context], whose initializer sets it. */
    private var pixelFormat = 0

    private val context: Long = onHidden { dc ->
        pixelFormat = MemoryStack.stackPush().use { stack -> GDI32.ChoosePixelFormat(null, dc, descriptor(stack)) }
        check(pixelFormat != 0) { "no pixel format for the interface's surfaces" }
        setFormat(dc)
        MemoryStack.stackPush().use { stack ->
            val error = stack.mallocInt(1)
            WGL.wglCreateContext(error, dc).also { check(it != 0L) { "no OpenGL context for the interface (Windows' error ${error[0]})" } }
        }
    }

    override val handle: Long get() = context

    override fun <T> currentAlone(work: () -> T): T? = onHidden { dc ->
        setFormat(dc)
        check(untilTaken { WGL.wglMakeCurrent(null, dc, context) }) { "the interface's OpenGL context could not be made current" }
        try {
            work()
        } finally {
            WGL.wglMakeCurrent(null, 0L, 0L)
        }
    }

    /**
     * Runs [work] on the device context of a popup of the system's STATIC class, never shown, gone after: a device
     * context for WGL to choose the format on, make the context with and make it current on before any window.
     */
    private fun <T> onHidden(work: (Long) -> T): T {
        val window = User32.CreateWindowEx(null, 0, "STATIC", "", User32.WS_POPUP, 0, 0, 1, 1, 0L, 0L, WinBase.GetModuleHandle(null, null as CharSequence?), 0L)
        check(window != 0L) { "no window to make the interface's OpenGL context on" }
        try {
            val dc = User32.GetDC(window)
            check(dc != 0L) { "no device context to make the interface's OpenGL context on" }
            try {
                return work(dc)
            } finally {
                User32.ReleaseDC(window, dc)
            }
        } finally {
            User32.DestroyWindow(null, window)
        }
    }

    private inner class Window(val hwnd: Long, val dc: Long) : GlContext.Drawable {
        override fun deviceSize(): Pair<Int, Int> = MemoryStack.stackPush().use { stack ->
            val rect = RECT.malloc(stack)
            User32.GetWindowRect(null, hwnd, rect)
            (rect.right() - rect.left()) to (rect.bottom() - rect.top())
        }

        override fun swap() {
            GDI32.SwapBuffers(null, dc)
        }

        override fun close() {
            User32.ReleaseDC(hwnd, dc)
        }
    }

    override fun drawable(window: NativeWindow.Native): GlContext.Drawable = Window(window.handle, User32.GetDC(window.handle).also(::setFormat))

    override fun makeCurrent(drawable: GlContext.Drawable?) {
        val dc = (drawable as Window?)?.dc ?: 0L
        check(untilTaken { WGL.wglMakeCurrent(null, dc, if (dc == 0L) 0L else context) }) { "the interface's OpenGL context could not be made current" }
    }

    override fun presentAtOnce(drawable: GlContext.Drawable) {
        if (GL.getCapabilitiesWGL().WGL_EXT_swap_control) WGLEXTSwapControl.wglSwapIntervalEXT(0)
    }

    override fun sharing(capabilities: GLCapabilities): SharedPictures.Transport? =
        SharedPictures.Transport.WIN32_HANDLE.takeIf {
            capabilities.GL_EXT_memory_object && capabilities.GL_EXT_memory_object_win32 && capabilities.GL_EXT_semaphore && capabilities.GL_EXT_semaphore_win32
        }

    /** Gives [dc] the interface's pixel format, as a window must have before the context draws on it; once a window. */
    private fun setFormat(dc: Long) = MemoryStack.stackPush().use { stack ->
        check(GDI32.SetPixelFormat(null, dc, pixelFormat, descriptor(stack))) { "a window's surface took no pixel format" }
    }

    private fun descriptor(stack: MemoryStack) = PIXELFORMATDESCRIPTOR.calloc(stack).nSize(PIXELFORMATDESCRIPTOR.SIZEOF.toShort()).nVersion(1)
        .dwFlags(GDI32.PFD_DRAW_TO_WINDOW or GDI32.PFD_SUPPORT_OPENGL or GDI32.PFD_DOUBLEBUFFER).iPixelType(GDI32.PFD_TYPE_RGBA)
        .cColorBits(32).cAlphaBits(8).cStencilBits(8)
}

/**
 * Asks again for a short while where [ask] is refused; whether it was taken in the end. Windows refuses `wglMakeCurrent` now and
 * then (error 2004) in the moment another thread shows or moves the window, as AWT's toolkit thread does while the event
 * thread draws, and takes the next call. Refused for good, a frame is held up for [REFUSED_FOR_GOOD_NANOS] and no longer.
 */
internal inline fun untilTaken(ask: () -> Boolean): Boolean {
    if (ask()) return true
    val end = System.nanoTime() + REFUSED_FOR_GOOD_NANOS
    // A few times however long they take: a busy machine can hold the thread up past the end between two.
    var asked = 0
    while (asked++ < 10 || System.nanoTime() - end < 0) {
        Thread.yield()
        if (ask()) return true
    }
    return false
}

/** As long as a person hardly sees a frame late, and thousands of asks: a refusal that passes has passed by then. */
internal const val REFUSED_FOR_GOOD_NANOS = 100_000_000L
