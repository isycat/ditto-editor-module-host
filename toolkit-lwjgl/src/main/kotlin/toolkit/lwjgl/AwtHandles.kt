package toolkit.lwjgl

import org.lwjgl.system.MemoryStack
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

/**
 * The native window behind an AWT component, through AWT's native interface: what the window frames, title bars and the
 * system's file dialogs (toolkit-dialogs) give the system as the window they belong to.
 */
object AwtHandles {
    /** The native window's handle of [window], or of a heavyweight component; null if it has none. */
    fun of(window: java.awt.Component): Long? {
        if (!window.isDisplayable) return null
        // LWJGL sizes every thread's stack as it is first touched, as this may be: the views' GPU needs the size it sets.
        LwjglSetup.ensure()
        MemoryStack.stackPush().use { stack ->
            val awt = JAWT.calloc(stack).version(JAWT_VERSION_9)
            if (!JAWT_GetAWT(awt)) return null
            val drawing = JAWT_GetDrawingSurface(window, awt.GetDrawingSurface()) ?: return null
            try {
                if (JAWT_DrawingSurface_Lock(drawing, drawing.Lock()) and JAWT_LOCK_ERROR != 0) return null
                try {
                    val info = JAWT_DrawingSurface_GetDrawingSurfaceInfo(drawing, drawing.GetDrawingSurfaceInfo()) ?: return null
                    try {
                        return JAWTWin32DrawingSurfaceInfo.create(info.platformInfo()).hwnd()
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
}
