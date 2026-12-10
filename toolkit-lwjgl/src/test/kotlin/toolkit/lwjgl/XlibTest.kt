package toolkit.lwjgl

import org.junit.Assume
import org.lwjgl.system.MemoryUtil.NULL
import org.lwjgl.system.Platform
import kotlin.test.Test
import kotlin.test.assertNotEquals

/** Xlib's calls through the toolkit's own binding: opened by a plain dlopen, a window made and gone where a display is. */
class XlibTest {
    @Test
    fun aWindowIsMadeAndGone() {
        Assume.assumeTrue("Xlib is Linux's", Platform.get() == Platform.LINUX)
        Assume.assumeTrue("libX11 is installed", runCatching { Xlib.library }.isSuccess)
        val display = Xlib.openDisplay()
        Assume.assumeTrue("an X server is reachable", display != NULL)
        try {
            val root = Xlib.rootWindow(display, Xlib.defaultScreen(display))
            assertNotEquals(0L, root)
            val window = Xlib.createWindow(display, root, 0, 0, 1, 1, 0, Xlib.COPY_FROM_PARENT, Xlib.INPUT_OUTPUT, NULL, 0L, NULL)
            assertNotEquals(0L, window)
            Xlib.destroyWindow(display, window)
        } finally {
            Xlib.closeDisplay(display)
        }
    }
}
