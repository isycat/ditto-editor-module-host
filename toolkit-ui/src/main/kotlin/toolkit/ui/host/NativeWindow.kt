package toolkit.ui.host

import org.lwjgl.system.MemoryStack
import org.lwjgl.system.Platform
import org.lwjgl.system.jawt.JAWT
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_DrawingSurface_FreeDrawingSurfaceInfo
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_DrawingSurface_GetDrawingSurfaceInfo
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_DrawingSurface_Lock
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_DrawingSurface_Unlock
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_FreeDrawingSurface
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_GetAWT
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_GetDrawingSurface
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_LOCK_ERROR
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_VERSION_9
import org.lwjgl.system.jawt.JAWTWin32DrawingSurfaceInfo
import org.lwjgl.system.jawt.JAWTX11DrawingSurfaceInfo
import java.awt.Component

/**
 * The system's own window behind an AWT component, read through AWT's native interface (JAWT): a Windows HWND, or an X11
 * window (AWT on Linux draws through X11, natively or under XWayland). The id is the server's, so another connection
 * to the same X server can draw on it.
 */
internal object NativeWindow {
    /** The native window AWT made for [component], a window or a canvas: an HWND on Windows, an X11 window id on Linux. */
    fun of(component: Component): Long = read(component).handle

    /** [component]'s native window and, on X11, the visual it draws in (0 elsewhere). */
    class Native(val component: Component, val handle: Long, val visual: Long)

    /** The native window AWT made for [component], with its visual. */
    fun read(component: Component): Native = locked(component) { info ->
        when (Platform.get()) {
            Platform.WINDOWS -> Native(component, JAWTWin32DrawingSurfaceInfo.create(info).hwnd(), 0L)
            Platform.LINUX -> JAWTX11DrawingSurfaceInfo.create(info).let { Native(component, it.drawable(), it.visualID()) }
            else -> error("no native window access on ${Platform.get()}")
        }
    }

    /**
     * Runs [work] with AWT's own X connection and [component]'s window on it, while AWT is locked out of that connection
     * (JAWT's lock), as JAWT lets native code use it: for what only AWT's connection can do, such as letting go of the
     * pointer AWT's window holds. On X11 only.
     */
    fun <T> withAwtDisplay(component: Component, work: (display: Long, window: Long) -> T): T = locked(component) { info ->
        check(Platform.get() == Platform.LINUX) { "AWT draws through X11 only on Linux" }
        val x11 = JAWTX11DrawingSurfaceInfo.create(info)
        work(x11.display(), x11.drawable())
    }

    /** Runs [work] with [component]'s platform drawing surface information, its drawing surface locked. */
    private fun <T> locked(component: Component, work: (platformInfo: Long) -> T): T = MemoryStack.stackPush().use { stack ->
        val awt = JAWT.calloc(stack).version(JAWT_VERSION_9)
        check(JAWT_GetAWT(awt)) { "AWT offers no native drawing surfaces" }
        val drawing = checkNotNull(JAWT_GetDrawingSurface(component, awt.GetDrawingSurface())) { "$component has no drawing surface" }
        try {
            check(JAWT_DrawingSurface_Lock(drawing, drawing.Lock()) and JAWT_LOCK_ERROR == 0) { "$component's drawing surface could not be locked" }
            try {
                val info = checkNotNull(JAWT_DrawingSurface_GetDrawingSurfaceInfo(drawing, drawing.GetDrawingSurfaceInfo())) { "$component has no drawing surface information" }
                try {
                    work(info.platformInfo())
                } finally {
                    JAWT_DrawingSurface_FreeDrawingSurfaceInfo(info, drawing.FreeDrawingSurfaceInfo())
                }
            } finally {
                JAWT_DrawingSurface_Unlock(drawing, drawing.Unlock())
            }
        } finally {
            JAWT_FreeDrawingSurface(drawing, awt.FreeDrawingSurface())
        }
    }
}
