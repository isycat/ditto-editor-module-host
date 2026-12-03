package toolkit.ui.host

import org.lwjgl.system.JNI
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.windows.WindowsLibrary
import toolkit.lwjgl.LwjglSetup
import java.awt.image.BufferedImage

/**
 * What a window shows as the system composites it, read from the system rather than from the screen, wherever the
 * window is, off every screen as well: on Windows PrintWindow with PW_RENDERFULLCONTENT, which draws the window's OpenGL
 * and Vulkan content too; on X11 the pixels the server keeps of a window run off the screen
 * (toolkit.ui.host.X11WindowPixels); on macOS the picture the window server keeps of it
 * (toolkit.ui.host.MacWindowPixels, not yet run on a Mac). A capture of the editor run off the screen reads its windows so, as the screen
 * does not show them.
 */
object WindowPrint {
    private class Calls {
        init {
            LwjglSetup.ensure()
        }

        private val user32 = WindowsLibrary("user32")
        private val gdi32 = WindowsLibrary("gdi32")
        val getDc = user32.getFunctionAddress("GetDC")
        val releaseDc = user32.getFunctionAddress("ReleaseDC")
        val printWindow = user32.getFunctionAddress("PrintWindow")
        val createCompatibleDc = gdi32.getFunctionAddress("CreateCompatibleDC")
        val createCompatibleBitmap = gdi32.getFunctionAddress("CreateCompatibleBitmap")
        val getBitmapBits = gdi32.getFunctionAddress("GetBitmapBits")
        val selectObject = gdi32.getFunctionAddress("SelectObject")
        val deleteObject = gdi32.getFunctionAddress("DeleteObject")
        val deleteDc = gdi32.getFunctionAddress("DeleteDC")
        val all = listOf(getDc, releaseDc, printWindow, createCompatibleDc, createCompatibleBitmap, getBitmapBits, selectObject, deleteObject, deleteDc)
    }

    /** Windows' own calls, where this is Windows and LWJGL reaches them; null elsewhere. */
    private val calls: Calls? by lazy {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) null
        else runCatching { Calls().takeIf { calls -> calls.all.none { it == 0L } } }.getOrNull()
    }

    /** Whether windows can be read so here. */
    val available: Boolean get() = calls != null || toolkit.ui.host.X11WindowPixels.available || toolkit.ui.host.MacWindowPixels.available

    /**
     * [window], [width] by [height] device pixels, as the system composites it; fails where it cannot be read, as a
     * window hidden on a person's X11 display ([X11Hidden]) is not: it is unviewable, so the server keeps no pixels of
     * it, and only a [SceneWindow]'s interface, drawn off screen there, is read back ([SceneWindow.capture]).
     */
    fun image(window: java.awt.Window, width: Int, height: Int): BufferedImage =
        if (toolkit.ui.OffScreen.running && X11Hidden.holds(window)) error("\"${(window as? java.awt.Frame)?.title ?: (window as? java.awt.Dialog)?.title ?: window.name}\" is hidden on this X11 display, which keeps no pixels of it; only a SceneWindow's interface is read back there")
        else if (toolkit.ui.host.MacWindowPixels.available) toolkit.ui.host.MacWindowPixels.image(window, width, height)
        else image(checkNotNull(toolkit.ui.WindowFrames.handleOf(window)) { "no window handle" }, width, height)

    /**
     * The window [hwnd], [width] by [height] device pixels, as the system composites it; fails where it cannot be read.
     */
    private fun image(hwnd: Long, width: Int, height: Int): BufferedImage {
        if (calls == null && toolkit.ui.host.X11WindowPixels.available) return toolkit.ui.host.X11WindowPixels.image(hwnd, width, height)
        val calls = checkNotNull(calls) { "windows cannot be read here" }
        require(width > 0 && height > 0) { "the window is ${width}x$height" }
        val screen = JNI.invokePP(0L, calls.getDc)
        check(screen != 0L) { "GetDC failed" }
        val dc = JNI.invokePP(screen, calls.createCompatibleDc)
        try {
            check(dc != 0L) { "CreateCompatibleDC failed" }
            // A bitmap as the screen's, 32 bits a pixel (B, G, R, unused) in rows top down, as GetBitmapBits gives it.
            val bitmap = JNI.invokePP(screen, width, height, calls.createCompatibleBitmap)
            check(bitmap != 0L) { "CreateCompatibleBitmap failed for ${width}x$height" }
            val before = JNI.invokePPP(dc, bitmap, calls.selectObject)
            val bytes = width * height * 4
            val bits = MemoryUtil.memAlloc(bytes)
            try {
                check(JNI.invokePPI(hwnd, dc, PW_RENDERFULLCONTENT, calls.printWindow) != 0) { "PrintWindow failed" }
                check(JNI.invokePPI(bitmap, bytes, MemoryUtil.memAddress(bits), calls.getBitmapBits) == bytes) { "GetBitmapBits failed" }
                val pixels = bits.asIntBuffer()
                val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
                val row = IntArray(width)
                for (y in 0 until height) {
                    pixels.get(y * width, row)
                    image.setRGB(0, y, width, 1, row, 0, width)
                }
                return image
            } finally {
                MemoryUtil.memFree(bits)
                JNI.invokePPP(dc, before, calls.selectObject)
                JNI.invokePI(bitmap, calls.deleteObject)
            }
        } finally {
            if (dc != 0L) JNI.invokePI(dc, calls.deleteDc)
            JNI.invokePPI(0L, screen, calls.releaseDc)
        }
    }

    private const val PW_RENDERFULLCONTENT = 2
}
