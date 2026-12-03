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
import toolkit.lwjgl.SharedPictures

/**
 * The interface's OpenGL context on Windows, through WGL: made on the first window's device context, in a pixel format
 * every window's device context then takes, as a context draws only on drawables of its own format. Its Linux
 * counterpart is [Egl].
 */
internal class Wgl(private val firstWindow: Long) : GlContext.System {
    private val pixelFormat: Int
    private val context: Long

    /** The first window's device context, which the context was made on, until its drawable takes it. */
    private var firstDc: Long = User32.GetDC(firstWindow)

    init {
        pixelFormat = MemoryStack.stackPush().use { stack -> GDI32.ChoosePixelFormat(null, firstDc, descriptor(stack)) }
        check(pixelFormat != 0) { "no pixel format for the interface's surfaces" }
        // A window takes a pixel format once: the first window's drawable keeps this device context.
        setFormat(firstDc)
        context = WGL.wglCreateContext(null, firstDc)
        check(context != 0L) { "no OpenGL context for the interface" }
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

    override fun drawable(window: NativeWindow.Native): GlContext.Drawable {
        val first = firstDc
        if (first != 0L && window.handle == firstWindow) {
            firstDc = 0L
            return Window(firstWindow, first)
        }
        return Window(window.handle, User32.GetDC(window.handle).also(::setFormat))
    }

    override fun makeCurrent(drawable: GlContext.Drawable?) {
        val dc = (drawable as Window?)?.dc ?: 0L
        check(WGL.wglMakeCurrent(null, dc, if (dc == 0L) 0L else context)) { "the interface's OpenGL context could not be made current" }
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
