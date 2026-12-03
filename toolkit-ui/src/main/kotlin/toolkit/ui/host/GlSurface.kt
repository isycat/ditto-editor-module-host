package toolkit.ui.host

import toolkit.lwjgl.SharedPictures
import org.jetbrains.skia.BackendRenderTarget
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.FramebufferFormat
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Surface
import org.jetbrains.skia.SurfaceColorFormat
import org.jetbrains.skia.SurfaceOrigin
import org.lwjgl.opengl.EXTMemoryObject
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GLCapabilities
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.Platform

/**
 * The one OpenGL context an application's interface draws through, and Skia's on it: every [SceneWindow]'s surface
 * draws with it, made current on that window's drawable in turn, so a texture or image made for one window (a 3D view's
 * picture) draws in any. Made by the first window that shows, on AWT's event thread, and used only there.
 *
 * The system's side, the context and each window's drawable, is [Wgl] on Windows and [Egl] on Linux; everything above
 * it is the same OpenGL on both.
 */
internal class GlContext private constructor(private val system: System, firstWindow: NativeWindow.Native) {
    /**
     * The system's half of the context: made on a first window, it makes a [Drawable] of each window and makes the
     * context current on one.
     */
    interface System {
        /** The drawable of the native window [window] (an HWND or an X11 window), in the context's own format. */
        fun drawable(window: NativeWindow.Native): Drawable

        /** Makes the context current on [drawable], or on none. */
        fun makeCurrent(drawable: Drawable?)

        /** Presents [drawable]'s frames at once, unsynchronised; current on it. */
        fun presentAtOnce(drawable: Drawable)

        /** The handles this system shares pictures between APIs by, where the context can import them. */
        fun sharing(capabilities: GLCapabilities): SharedPictures.Transport?

        /** Skia's context on this one, made current: Skia finds OpenGL's functions as this system gives them. */
        fun skia(): DirectContext = DirectContext.makeGL()
    }

    /** A window the context draws on. */
    interface Drawable : AutoCloseable {
        /** The window's size in device pixels, as the system has it. */
        fun deviceSize(): Pair<Int, Int>

        /** Hands the frame drawn to the compositor. */
        fun swap()
    }

    val capabilities: GLCapabilities
    val skia: DirectContext

    /** How this context imports shared pictures ([SharedView]); null where it cannot. */
    val transport: SharedPictures.Transport?

    /** OpenGL's functions as this context has them, once it has been made current and they were looked up. */
    private var found: GLCapabilities? = null

    /** The first window's drawable, made with the context. */
    val first: Drawable = system.drawable(firstWindow)

    init {
        system.makeCurrent(first)
        capabilities = GL.createCapabilities()
        found = capabilities
        skia = system.skia()
        transport = system.sharing(capabilities)
        InterfaceDevice.found(
            if (transport != null) {
                MemoryStack.stackPush().use { stack ->
                    val bytes = stack.malloc(EXTMemoryObject.GL_UUID_SIZE_EXT)
                    EXTMemoryObject.glGetUnsignedBytei_vEXT(EXTMemoryObject.GL_DEVICE_UUID_EXT, 0, bytes)
                    val device = ByteArray(bytes.remaining()) { bytes.get(it) }
                    EXTMemoryObject.glGetUnsignedBytevEXT(EXTMemoryObject.GL_DRIVER_UUID_EXT, bytes)
                    SharedPictures.Device(device, ByteArray(bytes.remaining()) { bytes.get(it) })
                }
            } else {
                null
            },
        )
    }

    /** Draws on [drawable] from here on, or on nothing for null. */
    fun makeCurrent(drawable: Drawable?) {
        system.makeCurrent(drawable)
        // LWJGL calls OpenGL through the functions it found for the thread's context: whatever else on this thread made
        // another context current since (a GLFW window, Compose's own windows), this context's are the ones from here.
        GL.setCapabilities(if (drawable == null) null else found)
    }

    /**
     * Presents [drawable]'s frames at once, unsynchronised: the compositor shows each at its next composition, and the
     * interface's frames wait for that composition themselves ([InterfaceFrames]), once for every window.
     */
    fun presentAtOnce(drawable: Drawable) {
        makeCurrent(drawable)
        system.presentAtOnce(drawable)
    }

    companion object {
        private var made: GlContext? = null

        /** The system's half of the context, being made off AWT's event thread before any window ([prepare]). */
        @Volatile private var preparing: java.util.concurrent.CompletableFuture<System>? = null

        /** The application's context, once a window has made it: current whenever the interface draws. */
        val current: GlContext? get() = made

        /**
         * Starts making the system's half of the context on a thread of its own, as a program starts and before any
         * window, so the first window does not wait on the event thread for the graphics driver to load and the context
         * to be made (50 to 110 ms on Linux). The first window takes it, waiting for it where it is not done; where it
         * failed, that window makes it itself, failing as it would have. Linux for now: WGL's context needs a window's
         * pixel format, so on Windows the first window makes it, and on macOS the interface draws through Metal.
         */
        fun prepare() {
            if (Platform.get() != Platform.LINUX || preparing != null || made != null) return
            val future = java.util.concurrent.CompletableFuture<System>()
            preparing = future
            Thread.ofPlatform().daemon().name("interface OpenGL context").start {
                runCatching { system(null) }.fold(future::complete, future::completeExceptionally)
            }
        }

        /** The application's context and [window]'s drawable on it: the context is made on that window when there is none yet. */
        fun on(window: NativeWindow.Native): Pair<GlContext, Drawable> {
            made?.let { return it to it.system.drawable(window) }
            val prepared = preparing?.let { runCatching { it.join() }.getOrNull() }
            preparing = null
            val context = GlContext(prepared ?: system(window), window)
            made = context
            return context to context.first
        }

        /** The system's half of the context: for the windows of [window]'s kind, or for none yet where it is null. */
        private fun system(window: NativeWindow.Native?): System = when (Platform.get()) {
            Platform.WINDOWS -> Wgl(checkNotNull(window) { "WGL's context is made on a window" }.handle)
            Platform.LINUX -> try {
                Egl(window?.visual ?: 0L)
            } catch (missing: LinkageError) {
                // Said as what the person can do about it, not as the class that failed to load.
                throw IllegalStateException("the interface draws through OpenGL by EGL, and this system has no EGL library (libEGL.so.1): install the system's EGL (on Debian and Ubuntu, libegl1 and libegl-mesa0)", missing)
            }
            else -> error("the interface has no OpenGL host on ${Platform.get()}")
        }
    }
}

/**
 * What a window's interface draws on: [canvas]'s own native window, through the system's graphics API, with Skia. A
 * frame is [makeCurrent], [fit] to the size [deviceSize] reports, drawn on [surface] and [present]ed. Made, used and
 * closed on AWT's event thread.
 */
internal interface InterfaceSurface : AutoCloseable {
    /** The size, in device pixels, the [surface] was last made at; the scene is laid out at exactly this size. */
    val width: Int
    val height: Int

    /** What this frame draws on, once [fit] has made it. */
    val surface: Surface?

    /** The canvas's native window's size, in device pixels, as the system has it. */
    fun deviceSize(): Pair<Int, Int>

    /** Draws on this window from here on. */
    fun makeCurrent()

    /** Makes the drawing surface ready for a frame at this size; true where the size changed. Current only. */
    fun fit(deviceWidth: Int, deviceHeight: Int): Boolean

    /** Sends what was drawn to the GPU and hands it to the compositor. Current only. */
    fun present()

    /**
     * Draws each of [parts] in turn on a surface of [width] by [height] pixels off screen, made like [surface] on the same
     * GPU context, and sends each to the GPU on its own: what they draw is never seen, and the GPU's programs for them
     * are built. Each is sent alone because the GPU draws a shape by another program where few are sent together than
     * where many are. Current, once [fit].
     */
    fun offscreen(width: Int, height: Int, parts: List<(org.jetbrains.skia.Canvas) -> Unit>)

    companion object {
        /** [canvas]'s surface: Skia on Metal on macOS ([MetalSurface]), on OpenGL elsewhere ([GlSurface]). */
        fun of(canvas: java.awt.Canvas): InterfaceSurface =
            if (Platform.get() == Platform.MACOSX) MetalSurface(canvas) else GlSurface(canvas)
    }
}

/**
 * A window's surface: [canvas]'s own native window, drawn through the application's [GlContext] with Skia into its
 * default framebuffer; or, for a window the server shows nowhere ([X11Hidden]), which owns no pixels there, into a
 * render target of the context's own at the window's size, which nothing presents and captures read back. Made, used
 * and closed on AWT's event thread.
 */
internal class GlSurface(canvas: java.awt.Canvas) : InterfaceSurface {
    /** Whether it draws off screen: its window is unviewable ([X11Hidden]). */
    private val offscreen = toolkit.ui.OffScreen.running && X11Hidden.holds(canvas)

    val gl: GlContext
    private val drawable: GlContext.Drawable

    override var width = 0
        private set
    override var height = 0
        private set
    private var target: BackendRenderTarget? = null
    override var surface: Surface? = null
        private set

    init {
        val (context, made) = GlContext.on(NativeWindow.read(canvas))
        gl = context
        drawable = made
        gl.presentAtOnce(drawable)
    }

    override fun deviceSize(): Pair<Int, Int> = drawable.deviceSize()

    override fun makeCurrent() = gl.makeCurrent(drawable)

    /** Remakes the drawing surface where the canvas's size in device pixels changed; true if it did. Current only. */
    override fun fit(deviceWidth: Int, deviceHeight: Int): Boolean {
        if (deviceWidth == width && deviceHeight == height && surface != null) return false
        surface?.close()
        target?.close()
        width = deviceWidth.coerceAtLeast(1)
        height = deviceHeight.coerceAtLeast(1)
        if (offscreen) {
            target = null
            surface = Surface.makeRenderTarget(gl.skia, false, ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.PREMUL, ColorSpace.sRGB))
        } else {
            target = BackendRenderTarget.makeGL(width, height, 0, 8, 0, FramebufferFormat.GR_GL_RGBA8)
            surface = Surface.makeFromBackendRenderTarget(gl.skia, target!!, SurfaceOrigin.BOTTOM_LEFT, SurfaceColorFormat.RGBA_8888, ColorSpace.sRGB)
        }
        return true
    }

    override fun present() {
        gl.skia.flushAndSubmit(surface ?: return, false)
        // Off screen there is nothing to present: the frame stays on its target for a capture to read.
        if (!offscreen) drawable.swap()
    }

    override fun offscreen(width: Int, height: Int, parts: List<(org.jetbrains.skia.Canvas) -> Unit>) {
        val made = surface?.makeSurface(width, height) ?: return
        made.use {
            for (part in parts) {
                it.canvas.clear(0)
                part(it.canvas)
                gl.skia.flushAndSubmit(it, false)
            }
        }
    }

    override fun close() {
        makeCurrent()
        surface?.close()
        target?.close()
        gl.skia.flush()
        gl.skia.submit(true)
        gl.makeCurrent(null)
        drawable.close()
    }
}
