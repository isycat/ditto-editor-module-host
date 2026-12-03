package toolkit.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import org.lwjgl.system.JNI
import org.lwjgl.system.Library
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.MemoryUtil.memAddress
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
import toolkit.lwjgl.LwjglSetup
import java.awt.Window

/**
 * The system's own window frames, through which an application colours its windows' frames and cuts them to shapes:
 * Windows' desktop window manager, and on Linux X11's window managers and its Shape extension (X11Shape).
 */
object WindowFrames {
    private const val IMMERSIVE_DARK_MODE = 20
    private const val IMMERSIVE_DARK_MODE_BEFORE_20H1 = 19
    private const val BORDER_COLOR = 34
    private const val CAPTION_COLOR = 35
    private const val TEXT_COLOR = 36
    private const val CORNER_PREFERENCE = 33
    private const val ROUND = 2

    /** DwmSetWindowAttribute, or 0 where there is none. */
    private val setAttribute: Long by lazy {
        // LWJGL sizes every thread's stack once, when first touched; the views' GPU needs the size it sets.
        LwjglSetup.ensure()
        if (Platform.get() != Platform.WINDOWS) 0L
        else runCatching { Library.loadNative(WindowFrames::class.java, "org.lwjgl", "dwmapi").getFunctionAddress("DwmSetWindowAttribute") }.getOrDefault(0L)
    }

    fun colour(window: Window, caption: Color, text: Color, border: Color) {
        // X11 takes no colours for the frames its window managers draw, only their dark or light variant.
        if (Platform.get() == Platform.LINUX) return toolkit.ui.host.X11Frame.themeVariant(window, dark = caption.luminance() < 0.5f)
        // macOS takes no colours for its title bars either, only their appearance, dark or light, which AWT sets from
        // the window's root pane.
        if (Platform.get() == Platform.MACOSX) {
            val appearance = if (caption.luminance() < 0.5f) "NSAppearanceNameDarkAqua" else "NSAppearanceNameAqua"
            (window as? javax.swing.RootPaneContainer)?.rootPane?.putClientProperty("apple.awt.windowAppearance", appearance)
            return
        }
        val function = setAttribute
        if (function == 0L) return
        val hwnd = handle(window) ?: return
        MemoryStack.stackPush().use { stack ->
            val value = stack.mallocInt(1)
            fun set(attribute: Int, to: Int): Boolean {
                value.put(0, to)
                return JNI.callPPI(hwnd, attribute, memAddress(value), Int.SIZE_BYTES, function) == 0
            }
            if (!set(IMMERSIVE_DARK_MODE, 1)) set(IMMERSIVE_DARK_MODE_BEFORE_20H1, 1)
            // Windows 10 takes no exact colours; dark is as near as it comes.
            set(CAPTION_COLOR, colorRef(caption))
            set(TEXT_COLOR, colorRef(text))
            set(BORDER_COLOR, colorRef(border))
        }
    }

    /**
     * Rounds [window]'s corners as Windows 11 rounds its own windows'. X11 rounds no window of its own: there the window
     * is cut to a rounded rectangle Windows 11's radius, cut again as its size changes and not cut while it fills the
     * screen. macOS draws its windows' corners itself.
     */
    fun round(window: Window) {
        if (Platform.get() == Platform.LINUX) return roundOnX11(window)
        val function = setAttribute
        if (function == 0L) return
        val hwnd = handle(window) ?: return
        MemoryStack.stackPush().use { stack ->
            val value = stack.mallocInt(1).put(0, ROUND)
            JNI.callPPI(hwnd, CORNER_PREFERENCE, memAddress(value), Int.SIZE_BYTES, function)
        }
    }

    /** Windows rounded on X11, each kept rounded by one listener. */
    private val rounded = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Window, Boolean>())

    private fun roundOnX11(window: Window) {
        fun apply() {
            if (!window.isDisplayable) return
            val filling = window is java.awt.Frame && window.extendedState and java.awt.Frame.MAXIMIZED_BOTH != 0
            val scale = window.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
            toolkit.ui.host.X11Shape.round(window, if (filling) 0 else kotlin.math.round(CORNER_RADIUS * scale).toInt())
        }
        apply()
        if (!rounded.add(window)) return
        window.addComponentListener(object : java.awt.event.ComponentAdapter() {
            override fun componentResized(event: java.awt.event.ComponentEvent) = apply()
            override fun componentShown(event: java.awt.event.ComponentEvent) = apply()
        })
        window.addWindowStateListener { apply() }
    }

    /** Windows 11's corners' radius, in pixels at a scale of one. */
    private const val CORNER_RADIUS = 8.0

    /** [color] as a Windows COLORREF, 0x00BBGGRR. */
    private fun colorRef(color: Color): Int {
        val argb = color.toArgb()
        return (argb shr 16 and 0xFF) or (argb and 0xFF00) or (argb and 0xFF shl 16)
    }

    /** [window]'s handle, through AWT's native interface, or null if it has none. */
    fun handleOf(window: java.awt.Component): Long? = handle(window)

    /** The native window's handle of [window], or of a heavyweight component, through AWT's native interface; null if it has none. */
    private fun handle(window: java.awt.Component): Long? {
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
