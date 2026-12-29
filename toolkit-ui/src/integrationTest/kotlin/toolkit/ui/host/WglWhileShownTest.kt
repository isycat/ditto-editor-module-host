package toolkit.ui.host

import org.junit.Assume
import org.lwjgl.opengl.WGL
import org.lwjgl.system.windows.User32
import org.lwjgl.system.windows.WinBase
import toolkit.lwjgl.LwjglSetup
import toolkit.ui.OffScreen
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.test.Test

/**
 * On Windows itself (elsewhere it is skipped), the interface's context made current on a window that another thread shows, hides
 * and moves without pause, as AWT's toolkit thread does while the event thread draws: Windows refuses it now and then, and
 * no frame may end by it (EDITOR-66). Off every screen, on the run's private desktop.
 */
class WglWhileShownTest {
    @Test fun aWindowShownAndMovedMeanwhileStopsNoFrame() {
        Assume.assumeTrue("Windows", System.getProperty("os.name").orEmpty().startsWith("Windows"))
        LwjglSetup.ensure()
        val wgl = Wgl()
        val made = CompletableFuture<Long>()
        val done = AtomicBoolean()
        // A window is shown and moved on the thread that made it, as AWT's are.
        val mover = thread(name = "shows and moves the window") {
            val window = User32.CreateWindowEx(null, User32.WS_EX_TOOLWINDOW or User32.WS_EX_NOACTIVATE, "STATIC", "", User32.WS_POPUP,
                OffScreen.spot, OffScreen.spot, 200, 150, 0L, 0L, WinBase.GetModuleHandle(null, null as CharSequence?), 0L)
            made.complete(window)
            var step = 0
            while (!done.get()) {
                User32.ShowWindow(window, if (step % 2 == 0) User32.SW_SHOWNOACTIVATE else User32.SW_HIDE)
                User32.SetWindowPos(null, window, 0L, OffScreen.spot + step % 7, OffScreen.spot, 200 + step % 5, 150, User32.SWP_NOACTIVATE or User32.SWP_NOZORDER)
                step++
            }
            User32.DestroyWindow(null, window)
        }
        try {
            val drawable = wgl.drawable(NativeWindow.Native(java.awt.Canvas(), made.get(15, TimeUnit.SECONDS), 0L))
            try {
                val dc = WGL.wglGetCurrentDC()
                check(dc == 0L) { "a context is current already" }
                repeat(ASKED) {
                    wgl.makeCurrent(drawable)
                    wgl.makeCurrent(null)
                }
                // How often Windows itself refuses it here, for whoever reads the run's log.
                wgl.makeCurrent(drawable)
                val current = WGL.wglGetCurrentDC()
                var refused = 0
                repeat(ASKED) {
                    if (!WGL.wglMakeCurrent(null, current, wgl.handle)) refused++
                    WGL.wglMakeCurrent(null, 0L, 0L)
                }
                println("refused by Windows, asked once each: $refused of $ASKED")
            } finally {
                drawable.close()
            }
        } finally {
            done.set(true)
            mover.join()
            WGL.wglMakeCurrent(null, 0L, 0L)
            WGL.wglDeleteContext(null, wgl.handle)
        }
    }

    private companion object {
        /** The refusals were 1 or 2 in 6,000 asks of a test program in C. */
        const val ASKED = 20_000
    }
}
