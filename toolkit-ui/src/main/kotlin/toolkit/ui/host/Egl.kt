package toolkit.ui.host

import toolkit.lwjgl.NativeFunction
import toolkit.pictures.SharedPictures
import org.lwjgl.egl.EGL
import org.lwjgl.egl.EGL10.EGL_ALPHA_SIZE
import org.lwjgl.egl.EGL10.EGL_BAD_ACCESS
import org.lwjgl.egl.EGL10.EGL_BLUE_SIZE
import org.lwjgl.egl.EGL10.EGL_DEPTH_SIZE
import org.lwjgl.egl.EGL10.EGL_GREEN_SIZE
import org.lwjgl.egl.EGL10.EGL_NATIVE_VISUAL_ID
import org.lwjgl.egl.EGL10.EGL_NONE
import org.lwjgl.egl.EGL10.EGL_NO_CONTEXT
import org.lwjgl.egl.EGL10.EGL_NO_DISPLAY
import org.lwjgl.egl.EGL10.EGL_NO_SURFACE
import org.lwjgl.egl.EGL10.EGL_RED_SIZE
import org.lwjgl.egl.EGL10.EGL_STENCIL_SIZE
import org.lwjgl.egl.EGL10.EGL_SURFACE_TYPE
import org.lwjgl.egl.EGL10.EGL_WINDOW_BIT
import org.lwjgl.egl.EGL10.eglChooseConfig
import org.lwjgl.egl.EGL10.eglCreateContext
import org.lwjgl.egl.EGL10.eglCreateWindowSurface
import org.lwjgl.egl.EGL10.eglDestroyContext
import org.lwjgl.egl.EGL10.eglDestroySurface
import org.lwjgl.egl.EGL10.eglGetConfigAttrib
import org.lwjgl.egl.EGL10.eglGetError
import org.lwjgl.egl.EGL10.eglGetProcAddress
import org.lwjgl.egl.EGL10.eglInitialize
import org.lwjgl.egl.EGL10.eglMakeCurrent
import org.lwjgl.egl.EGL10.eglQueryString
import org.lwjgl.egl.EGL10.eglSwapBuffers
import org.lwjgl.egl.EGL10.EGL_EXTENSIONS
import org.lwjgl.egl.EGL11.eglSwapInterval
import org.lwjgl.egl.EGL14.EGL_OPENGL_BIT
import org.lwjgl.egl.EGL12.EGL_RENDERABLE_TYPE
import org.lwjgl.egl.EGL14.EGL_OPENGL_API
import org.lwjgl.egl.EGL14.eglBindAPI
import org.lwjgl.egl.EGL15.eglGetPlatformDisplay
import org.lwjgl.egl.KHRPlatformX11.EGL_PLATFORM_X11_KHR
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.GLAssembledInterface
import org.jetbrains.skia.makeGLWithInterface
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GLCapabilities
import org.lwjgl.system.APIUtil.apiClosureRetP
import org.lwjgl.system.APIUtil.apiCreateCIF
import org.lwjgl.system.Callback
import org.lwjgl.system.CallbackI
import org.lwjgl.system.MemoryUtil.memGetAddress
import org.lwjgl.system.Pointer.POINTER_SIZE
import org.lwjgl.system.libffi.FFICIF
import org.lwjgl.system.libffi.LibFFI.FFI_DEFAULT_ABI
import org.lwjgl.system.libffi.LibFFI.ffi_type_pointer
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.JNI
import org.lwjgl.system.MemoryUtil.NULL
import org.lwjgl.system.MemoryUtil.memAddress
import org.lwjgl.system.linux.DynamicLinkLoader
import org.lwjgl.system.linux.LinuxLibrary
import org.lwjgl.system.Configuration
import org.lwjgl.system.FunctionProvider
import toolkit.lwjgl.Xlib

/**
 * The interface's OpenGL context on Linux, through EGL on X11: AWT draws its windows through X11 there, natively or
 * under XWayland, so every window is an X11 window. EGL works on its own connection to the X server, never AWT's, so
 * its calls never run into AWT's own on that connection; window ids are the server's, so it draws on AWT's windows all
 * the same. The context is desktop OpenGL, as on Windows ([Wgl]), in the config whose X visual is the windows' own, so
 * it draws on every AWT window. It can be made before any window ([GlContext.prepare]), for the screen's default
 * visual, which AWT's windows draw in; a first window in another visual has the context made again in its own.
 */
internal class Egl(
    /** The X visual AWT's windows are taken to draw in, as far as is known before the first; 0 for the screen's default. */
    expected: Long,
) : GlContext.System {
    /** The X connection EGL works through. */
    private val x: Long = Xlib.openDisplay().also { check(it != NULL) { "the X server could not be reached (DISPLAY=${System.getenv("DISPLAY")})" } }
    private val display: Long

    /** Xlib's XGetGeometry, which LWJGL does not bind. */
    private val getGeometry: Long = Xlib.library.getFunctionAddress("XGetGeometry").also { check(it != NULL) { "Xlib has no XGetGeometry" } }

    /** The X visual AWT's windows draw in, and the config and context made for it. */
    private var visual = 0L
    private var config = 0L
    private var context = EGL_NO_CONTEXT

    /** Whether a window has drawn with the context, which then keeps its visual. */
    private var drawn = false

    init {
        try {
            MemoryStack.stackPush().use { stack ->
                display = eglGetPlatformDisplay(EGL_PLATFORM_X11_KHR, x, null as org.lwjgl.PointerBuffer?)
                check(display != EGL_NO_DISPLAY) { "no EGL display on the X server" }
                val major = stack.mallocInt(1)
                val minor = stack.mallocInt(1)
                check(eglInitialize(display, major, minor)) { "EGL could not be initialised (${error()})" }
                // 1.5: platform displays, and eglGetProcAddress finding core functions too, which Skia's lookup takes.
                check(major.get(0) > 1 || minor.get(0) >= 5) { "EGL ${major.get(0)}.${minor.get(0)} is older than 1.5" }
                check(eglBindAPI(EGL_OPENGL_API)) { "EGL offers no desktop OpenGL (${error()})" }
            }
            // The default visual is a guess, made good by the first window: where no config has it, that window makes one.
            if (expected != 0L) makeFor(expected) else runCatching { makeFor(defaultVisual()) }
        } catch (failure: Throwable) {
            Xlib.closeDisplay(x)
            throw failure
        }
    }

    /** Makes the config and the context for windows of the X visual [wanted], in place of any made before. */
    private fun makeFor(wanted: Long) {
        MemoryStack.stackPush().use { stack ->
            val chosen = chooseConfig(stack, wanted)
            val made = eglCreateContext(display, chosen, EGL_NO_CONTEXT, null as java.nio.IntBuffer?)
            check(made != EGL_NO_CONTEXT) { "no OpenGL context for the interface (${error()})" }
            if (context != EGL_NO_CONTEXT) eglDestroyContext(display, context)
            visual = wanted
            config = chosen
            context = made
        }
    }

    /** The X visual id of the default screen's default visual, through Xlib's calls LWJGL does not bind. */
    private fun defaultVisual(): Long {
        val library = Xlib.library
        fun call(name: String, returns: NativeFunction.Type, vararg arguments: NativeFunction.Type) =
            NativeFunction(library.getFunctionAddress(name).also { check(it != NULL) { "Xlib has no $name" } }, returns, *arguments)
        val screen = call("XDefaultScreen", NativeFunction.Type.INT, NativeFunction.Type.POINTER).call(x)
        val default = call("XDefaultVisual", NativeFunction.Type.POINTER, NativeFunction.Type.POINTER, NativeFunction.Type.INT).call(x, screen)
        return call("XVisualIDFromVisual", NativeFunction.Type.ULONG, NativeFunction.Type.POINTER).call(default)
    }

    /** The RGBA8 window config with stencil and the least depth, whose X visual is [visual]. */
    private fun chooseConfig(stack: MemoryStack, visual: Long): Long {
        val wanted = stack.ints(
            EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
            EGL_RENDERABLE_TYPE, EGL_OPENGL_BIT,
            EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8,
            EGL_STENCIL_SIZE, 8,
            EGL_NONE,
        )
        val count = stack.mallocInt(1)
        check(eglChooseConfig(display, wanted, null, count) && count.get(0) > 0) { "no EGL config draws the interface (${error()})" }
        val configs = stack.mallocPointer(count.get(0))
        check(eglChooseConfig(display, wanted, configs, count)) { "no EGL config draws the interface (${error()})" }
        val value = stack.mallocInt(1)
        fun attribute(config: Long, name: Int): Int = if (eglGetConfigAttrib(display, config, name, value)) value.get(0) else -1
        val all = (0 until count.get(0)).map { configs.get(it) }
        // Exactly 8 bits a channel, among those of the windows' visual: no depth buffer before any, then 8-bit alpha,
        // the framebuffer format Skia draws into, before none.
        return all.filter { attribute(it, EGL_NATIVE_VISUAL_ID).toLong() == visual }
            .filter { attribute(it, EGL_RED_SIZE) == 8 && attribute(it, EGL_GREEN_SIZE) == 8 && attribute(it, EGL_BLUE_SIZE) == 8 }
            .minByOrNull { attribute(it, EGL_DEPTH_SIZE) * 2 + if (attribute(it, EGL_ALPHA_SIZE) == 8) 0 else 1 }
            ?: error("no EGL config has the X visual 0x${visual.toString(16)} AWT's windows draw in")
    }

    private inner class Window(window: NativeWindow.Native) : GlContext.Drawable {
        private val id = window.handle

        init {
            check(window.visual == visual) { "a window draws in X visual 0x${window.visual.toString(16)}, not the interface's 0x${visual.toString(16)}" }
        }

        val surface: Long = eglCreateWindowSurface(display, config, id, null as java.nio.IntBuffer?).also {
            check(it != EGL_NO_SURFACE) { "a window's surface could not be made (${error()})" }
        }

        /** The size last read, until AWT says the window was resized. */
        @Volatile private var known: Pair<Int, Int>? = null
        private val resized = object : java.awt.event.ComponentAdapter() {
            override fun componentResized(e: java.awt.event.ComponentEvent) {
                known = null
            }
        }

        init {
            window.component.addComponentListener(resized)
        }

        private val component = window.component

        /** The X window's size as the server has it (XGetGeometry), in device pixels: asked again only once it was resized. */
        override fun deviceSize(): Pair<Int, Int> = known ?: geometry().also { known = it }

        private fun geometry(): Pair<Int, Int> = MemoryStack.stackPush().use { stack ->
            val root = stack.mallocPointer(1)
            val at = stack.mallocInt(2)
            val size = stack.mallocInt(2)
            val more = stack.mallocInt(2)
            // Display* and the 64-bit window id go alike, in integer registers.
            val ok = JNI.callJPPPPPPPPI(
                x, id, memAddress(root), memAddress(at), memAddress(at) + 4, memAddress(size), memAddress(size) + 4,
                memAddress(more), memAddress(more) + 4, getGeometry,
            )
            check(ok != 0) { "the X server knows no window 0x${id.toString(16)}" }
            size.get(0) to size.get(1)
        }

        override fun swap() {
            eglSwapBuffers(display, surface)
        }

        override fun close() {
            component.removeComponentListener(resized)
            eglDestroySurface(display, surface)
        }
    }

    override fun drawable(window: NativeWindow.Native): GlContext.Drawable {
        // A first window in another visual than the one the context was made for has it made again in its own.
        if (window.visual != visual && !drawn) makeFor(window.visual)
        drawn = true
        return Window(window)
    }

    /**
     * Lets go of a GLX context left current on this thread, where the process has GLX loaded and one is; whether one
     * was. glvnd lets a thread have one window system's context current at a time: a GLX context left current on it
     * (Compose's own windows draw through GLX) makes eglMakeCurrent fail with EGL_BAD_ACCESS. It is let go of as making
     * another context current on the thread would let go of it anyway; whoever drew with it makes it current again
     * before they next draw. Looked up only once EGL has failed so, not on every frame: GLX can be loaded at any time
     * in a program's life (after this context was made, GlContext.prepare), and a lookup of a library not loaded opens
     * files on the library path (about 15 us and 18 system calls each, measured).
     */
    private fun releasedGlx(): Boolean {
        var library = DynamicLinkLoader.dlopen("libGLX.so.0", DynamicLinkLoader.RTLD_LAZY or DynamicLinkLoader.RTLD_NOLOAD)
        if (library == NULL) library = DynamicLinkLoader.dlopen("libGL.so.1", DynamicLinkLoader.RTLD_LAZY or DynamicLinkLoader.RTLD_NOLOAD)
        if (library == NULL) return false
        try {
            val current = DynamicLinkLoader.dlsym(library, "glXGetCurrentContext")
            val currentDisplay = DynamicLinkLoader.dlsym(library, "glXGetCurrentDisplay")
            val makeCurrent = DynamicLinkLoader.dlsym(library, "glXMakeCurrent")
            if (current == NULL || currentDisplay == NULL || makeCurrent == NULL || JNI.callP(current) == NULL) return false
            check(JNI.callPJPI(JNI.callP(currentDisplay), 0L, NULL, makeCurrent) != 0) { "the GLX context current on this thread could not be let go of" }
            return true
        } finally {
            DynamicLinkLoader.dlclose(library)
        }
    }

    override val handle: Long get() = context

    /** Current with no surface, where the display offers EGL_KHR_surfaceless_context (Mesa and NVIDIA's drivers do). */
    override fun <T> currentAlone(work: () -> T): T? {
        if (context == EGL_NO_CONTEXT || eglQueryString(display, EGL_EXTENSIONS)?.split(' ')?.contains("EGL_KHR_surfaceless_context") != true) return null
        if (!eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, context)) return null
        try {
            return work()
        } finally {
            eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
        }
    }

    override fun makeCurrent(drawable: GlContext.Drawable?) {
        val surface = (drawable as Window?)?.surface ?: EGL_NO_SURFACE
        val wanted = if (drawable == null) EGL_NO_CONTEXT else context
        if (eglMakeCurrent(display, surface, surface, wanted)) return
        // The one failure a GLX context left current here makes: let go of it, then make this one current.
        val failure = eglGetError()
        if (failure == EGL_BAD_ACCESS && drawable != null && releasedGlx() && eglMakeCurrent(display, surface, surface, wanted)) return
        error("the interface's OpenGL context could not be made current (EGL error 0x${failure.toString(16)})")
    }

    override fun presentAtOnce(drawable: GlContext.Drawable) {
        eglSwapInterval(display, 0)
    }

    override fun sharing(capabilities: GLCapabilities): SharedPictures.Transport? =
        SharedPictures.Transport.FILE_DESCRIPTOR.takeIf {
            capabilities.GL_EXT_memory_object && capabilities.GL_EXT_memory_object_fd && capabilities.GL_EXT_semaphore && capabilities.GL_EXT_semaphore_fd
        }

    /**
     * Skia's own lookup on Linux goes through GLX and makes nothing without a GLX context current, so it is handed EGL's
     * lookup (eglGetProcAddress, which since EGL 1.5 finds core functions too) through a two-argument shim of its shape.
     */
    override fun skia(): DirectContext {
        val lookup = Lookup(EGL.getFunctionProvider().getFunctionAddress("eglGetProcAddress").also { check(it != NULL) { "EGL has no eglGetProcAddress" } })
        try {
            val assembled = GLAssembledInterface.createFromNativePointers(0L, lookup.address())
            return DirectContext.makeGLWithInterface(assembled).also { assembled.close() }
        } finally {
            // Skia looks every function up as it assembles the interface, and keeps none of the lookup.
            lookup.free()
        }
    }

    /** `GrGLFuncPtr (*)(void* ctx, const char* name)`, as Skia's assembled interface calls it: eglGetProcAddress(name). */
    private class Lookup(private val getProcAddress: Long) : Callback(CIF), CallbackI {
        override fun getCallInterface(): FFICIF = CIF

        override fun address(): Long = super<Callback>.address()

        override fun callback(ret: Long, args: Long) {
            val name = memGetAddress(memGetAddress(args + POINTER_SIZE))
            apiClosureRetP(ret, JNI.invokePP(name, getProcAddress))
        }

        companion object {
            val CIF: FFICIF = apiCreateCIF(FFI_DEFAULT_ABI, ffi_type_pointer, ffi_type_pointer, ffi_type_pointer)
        }
    }

    private fun error() = "EGL error 0x${eglGetError().toString(16)}"

    private companion object {
        init {
            // LWJGL is handed libEGL, and finds OpenGL's functions through eglGetProcAddress, as Skia does, so it never
            // looks for either library itself (it would load libGLX, for a GLX context this is not). A library LWJGL
            // finds on the system's paths it then names by calling dlopen inside dl_iterate_phdr, which takes glibc's two
            // loader locks in the opposite order to a dlopen on any other thread: beside AWT's own loading as the first
            // window opens, the two threads waited on each other for ever (2 starts in 80). A plain dlopen takes them in
            // order. Xlib is opened likewise, by the toolkit's own binding (toolkit.lwjgl.Xlib), not by LWJGL's X11 class.
            Configuration.EGL_EXPLICIT_INIT.set(true)
            Configuration.OPENGL_EXPLICIT_INIT.set(true)
            EGL.create(runCatching { LinuxLibrary("libEGL.so.1") }.getOrElse { LinuxLibrary("libEGL.so") })
            if (GL.getFunctionProvider() == null) GL.create(FunctionProvider { name -> eglGetProcAddress(name) })
        }
    }
}
