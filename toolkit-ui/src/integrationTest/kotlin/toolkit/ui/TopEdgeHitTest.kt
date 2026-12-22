package toolkit.ui

import java.awt.EventQueue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * On Windows, a window whose caption came off ([CustomTitleBar]) answers the system's hit test along its top as its top
 * resize border, so the system resizes it from there, stretches it to the screen's height on a double-click and snaps
 * it to the screen's height when dragged to the screen's top. The canvas over the window passes the top through to the
 * frame and keeps the rest. Asked through messages alone, on a private desktop: nothing shows and no input is made.
 */
class TopEdgeHitTest {
    @Test
    fun theTopOfTheWindowIsItsTopBorderToTheSystem() {
        if (!System.getProperty("os.name").startsWith("Windows")) return
        OffScreen.install()
        EventQueue.invokeAndWait {
            val frame = javax.swing.JFrame("top edge hit test")
            val canvas = java.awt.Canvas()
            frame.contentPane.add(canvas)
            frame.setBounds(OffScreen.spot + 100, OffScreen.spot + 100, 600, 400)
            frame.isVisible = true
            try {
                check(CustomTitleBar.install(frame)) { "the caption did not come off" }
                val hwnd = checkNotNull(WindowFrames.handleOf(frame))
                val child = checkNotNull(WindowFrames.handleOf(canvas))
                val top = canvas.locationOnScreen
                val scale = org.lwjgl.system.windows.User32.GetDpiForWindow(hwnd).coerceAtLeast(96) / 96.0
                val middle = (canvas.width * scale / 2).toInt()
                val y = top.y
                fun at(handle: Long, dx: Int, dy: Int) = hit(handle, (top.x * scale).toInt() + dx, (y * scale).toInt() + dy)

                assertEquals(org.lwjgl.system.windows.User32.HTTRANSPARENT, at(child, middle, 1), "the canvas kept the top edge")
                assertEquals(org.lwjgl.system.windows.User32.HTTOP, at(hwnd, middle, 1), "the top is not the top border")
                assertEquals(org.lwjgl.system.windows.User32.HTTOPLEFT, at(hwnd, 1, 1), "the top left is not the corner")
                assertEquals(org.lwjgl.system.windows.User32.HTCLIENT, at(hwnd, middle, (20 * scale).toInt()), "below the edge is not the window's content")
                assertEquals(org.lwjgl.system.windows.User32.HTCLIENT, at(child, middle, (20 * scale).toInt()), "the canvas passed on its content")
            } finally {
                CustomTitleBar.remove(frame)
                frame.dispose()
            }
        }
    }

    /**
     * A double-click on the top border stretches the window to the screen's height, as on any window's border; so does
     * one on its bottom border, which is the system's. As on any window: a Windows that leaves a plain window as it was
     * (Windows Server, on CI's runner) leaves this one too. Each is sent with the code the window's hit test answers there,
     * the canvas's first, as the system sends it on a real double-click.
     */
    @Test
    fun aDoubleClickOnTheTopOrBottomBorderStretchesTheWindowToTheScreensHeight() {
        if (!System.getProperty("os.name").startsWith("Windows")) return
        OffScreen.install()
        for (top in listOf(true, false)) {
            lateinit var frame: javax.swing.JFrame
            var screen = 0
            EventQueue.invokeAndWait {
                frame = javax.swing.JFrame("vertical maximise test")
                val canvas = java.awt.Canvas()
                frame.contentPane.add(canvas)
                frame.setBounds(OffScreen.spot + 100, OffScreen.spot + 100, 600, 400)
                frame.isVisible = true
                check(CustomTitleBar.install(frame)) { "the caption did not come off" }
                val hwnd = checkNotNull(WindowFrames.handleOf(frame))
                val child = checkNotNull(WindowFrames.handleOf(canvas))
                val scale = org.lwjgl.system.windows.User32.GetDpiForWindow(hwnd).coerceAtLeast(96) / 96.0
                val x = ((frame.x + frame.width / 2) * scale).toInt()
                // The top edge a pixel inside the canvas; the bottom border a pixel inside the window's lower edge.
                val y = if (top) (canvas.locationOnScreen.y * scale).toInt() + 1 else ((frame.y + frame.height) * scale).toInt() - 2
                // The system asks the window under the point: the canvas on the top edge, which passes it to the frame;
                // the frame itself on its bottom border, which lies outside the canvas.
                val code = if (top) {
                    assertEquals(org.lwjgl.system.windows.User32.HTTRANSPARENT, hit(child, x, y), "the canvas kept the top edge")
                    hit(hwnd, x, y)
                } else {
                    hit(hwnd, x, y)
                }
                val expected = if (top) org.lwjgl.system.windows.User32.HTTOP else org.lwjgl.system.windows.User32.HTBOTTOM
                assertEquals(expected, code, "the system is told the ${if (top) "top" else "bottom"} is $code")
                val point = ((y.toLong() and 0xFFFF) shl 16) or (x.toLong() and 0xFFFF)
                org.lwjgl.system.windows.User32.nSendMessage(0L, hwnd, org.lwjgl.system.windows.User32.WM_NCLBUTTONDBLCLK, code.toLong(), point)
                val config = frame.graphicsConfiguration
                val insets = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(config)
                screen = config.bounds.height - insets.top - insets.bottom
            }
            try {
                val until = System.nanoTime() + 5_000_000_000L
                var height = 0
                while (System.nanoTime() < until) {
                    EventQueue.invokeAndWait { height = frame.height }
                    if (height >= screen - 2) break
                    Thread.sleep(20)
                }
                // Within two pixels: AWT rounds both sizes to its own units at fractional scales.
                val edge = if (top) "top" else "bottom"
                if (stretchesPlain(top)) assertTrue(height >= screen - 2, "a double-click on the $edge left the window $height tall of the screen's $screen")
                else assertEquals(400, height, "a double-click on the $edge, which leaves a plain window as it was, changed this one")
            } finally {
                EventQueue.invokeAndWait {
                    CustomTitleBar.remove(frame)
                    frame.dispose()
                }
            }
        }
    }

    /** Whether this Windows stretches a plain window, its caption its own, on a double-click on its [top] or bottom border. */
    private fun stretchesPlain(top: Boolean): Boolean {
        lateinit var frame: javax.swing.JFrame
        EventQueue.invokeAndWait {
            frame = javax.swing.JFrame("plain window")
            frame.setBounds(OffScreen.spot + 100, OffScreen.spot + 100, 600, 400)
            frame.isVisible = true
            val hwnd = checkNotNull(WindowFrames.handleOf(frame))
            val scale = org.lwjgl.system.windows.User32.GetDpiForWindow(hwnd).coerceAtLeast(96) / 96.0
            val x = ((frame.x + frame.width / 2) * scale).toInt()
            val y = ((if (top) frame.y else frame.y + frame.height) * scale).toInt() + if (top) 1 else -2
            val code = if (top) org.lwjgl.system.windows.User32.HTTOP else org.lwjgl.system.windows.User32.HTBOTTOM
            org.lwjgl.system.windows.User32.nSendMessage(0L, hwnd, org.lwjgl.system.windows.User32.WM_NCLBUTTONDBLCLK, code.toLong(), ((y.toLong() and 0xFFFF) shl 16) or (x.toLong() and 0xFFFF))
        }
        try {
            val until = System.nanoTime() + 5_000_000_000L
            var height = 400
            while (height <= 400 && System.nanoTime() < until) {
                Thread.sleep(20)
                EventQueue.invokeAndWait { height = frame.height }
            }
            return height > 400
        } finally {
            EventQueue.invokeAndWait { frame.dispose() }
        }
    }

    /** What [handle] answers the system's hit test at the screen pixel [x], [y]. */
    private fun hit(handle: Long, x: Int, y: Int): Int {
        val point = ((y.toLong() and 0xFFFF) shl 16) or (x.toLong() and 0xFFFF)
        return org.lwjgl.system.windows.User32.nSendMessage(0L, handle, org.lwjgl.system.windows.User32.WM_NCHITTEST, 0L, point)
    }
}
