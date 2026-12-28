package com.isycat.editormodule.bridge

import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** A thread that draws with OpenGL through EGL, off the screen and without end, as a plugin's Java editor does in its window. Linux alone. */
internal object JvmDrawing {
    private const val SIZE = 512

    fun start(): String {
        val first = CompletableFuture<String>()
        // No daemon, as the thread AWT draws on is none.
        Thread({
            try {
                draw { first.complete("drawing") }
            } catch (failure: Throwable) {
                first.complete("no OpenGL: $failure")
            }
        }, "draws without end").start()
        return first.get(30, TimeUnit.SECONDS)
    }

    private fun draw(drawn: () -> Unit) {
        val egl = NativeLibrary.getInstance("libEGL.so.1")
        val gl = NativeLibrary.getInstance("libGLESv2.so.2")
        fun ask(name: String, vararg arguments: Any?) = check(egl.getFunction(name).invokeInt(arguments) != 0) { "$name failed" }
        fun made(name: String, vararg arguments: Any?): Pointer = checkNotNull(egl.getFunction(name).invokePointer(arguments)) { "$name failed" }
        fun call(name: String, vararg arguments: Any?) = gl.getFunction(name).invoke(arguments)

        val display = made("eglGetPlatformDisplay", SURFACELESS, Pointer.NULL, Pointer.NULL)
        ask("eglInitialize", display, IntByReference(), IntByReference())
        ask("eglBindAPI", OPENGL_ES_API)
        val config = PointerByReference()
        val count = IntByReference()
        ask("eglChooseConfig", display, intArrayOf(SURFACE_TYPE, PBUFFER, RENDERABLE_TYPE, OPENGL_ES2, NONE), config, 1, count)
        check(count.value == 1) { "no config" }
        val surface = made("eglCreatePbufferSurface", display, config.value, intArrayOf(WIDTH, SIZE, HEIGHT, SIZE, NONE))
        val context = made("eglCreateContext", display, config.value, Pointer.NULL, intArrayOf(CLIENT_VERSION, 2, NONE))
        val pixels = Memory(4L * SIZE * SIZE)
        var frames = 0
        while (true) {
            // Mesa asks its EGL how large the surface is at the first call after this, which comes once the frame is painted.
            egl.getFunction("eglMakeCurrent").invokeInt(arrayOf(display, surface, surface, context))
            Thread.sleep(10)
            call("glClearColor", (frames % 100) / 100f, 0f, 0f, 1f)
            call("glClear", COLOR_BUFFER)
            call("glReadPixels", 0, 0, SIZE, SIZE, RGBA, UNSIGNED_BYTE, pixels)
            // Its answer passed over, as a drawing library does: the next frame is drawn whatever became of this one.
            egl.getFunction("eglSwapBuffers").invokeInt(arrayOf(display, surface))
            if (++frames == 3) drawn()
        }
    }

    // egl.h, eglext.h and gl2.h. Mesa's platform that needs no display.
    private const val SURFACELESS = 0x31DD
    private const val OPENGL_ES_API = 0x30A0
    private const val SURFACE_TYPE = 0x3033
    private const val PBUFFER = 1
    private const val RENDERABLE_TYPE = 0x3040
    private const val OPENGL_ES2 = 4
    private const val NONE = 0x3038
    private const val WIDTH = 0x3057
    private const val HEIGHT = 0x3056
    private const val CLIENT_VERSION = 0x3098
    private const val COLOR_BUFFER = 0x4000
    private const val RGBA = 0x1908
    private const val UNSIGNED_BYTE = 0x1401
}
