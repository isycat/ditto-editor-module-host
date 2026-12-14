package toolkit.ui.host

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import org.junit.Assume
import toolkit.ui.OffScreen
import java.awt.EventQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * On Windows a window stays hidden from the screen (cloaked) until its first frame is on it, so it never shows white or
 * blank first; it then shows with that frame, put on it with GDI before the graphics card's present. Off every screen.
 */
class FirstFrameCloakTest {
    private fun <T> onAwt(block: () -> T): T {
        val done = CompletableFuture<T>()
        EventQueue.invokeLater { runCatching(block).fold({ done.complete(it) }, { done.completeExceptionally(it) }) }
        return done.get(60, TimeUnit.SECONDS)
    }

    @Test
    fun aWindowIsHiddenUntilItsFirstFrameIsOnItThenShowsThatFrame() {
        Assume.assumeTrue("Windows' cloaking", System.getProperty("os.name").orEmpty().startsWith("Windows"))
        val dark = Color(0xFF1E1F22)
        val (window, hiddenAtShow) = onAwt {
            val made = SceneWindow("cloak test", java.awt.datatransfer.Clipboard("cloak test")) {
                Box(Modifier.fillMaxSize().background(dark))
            }
            made.show(java.awt.Rectangle(OffScreen.spot, OffScreen.spot, 320, 240))
            made to toolkit.ui.WindowFrames.hidden(made.window)
        }
        try {
            assertTrue(hiddenAtShow, "hidden as it is shown, before any frame")
            // Its next frame, then the system's word on it; the frame read below its title bar.
            onAwt { window.capture() }.get(60, TimeUnit.SECONDS)
            assertTrue(onAwt { window.frames } >= 1)
            assertFalse(onAwt { toolkit.ui.WindowFrames.hidden(window.window) }, "shown once its first frame is on it")
            val (width, height) = onAwt { window.surfaceSize!! }
            val picture = WindowPrint.image(window.window, width, height)
            var light = 0
            for (y in picture.height / 2 until picture.height step 8) for (x in 0 until picture.width step 8) {
                val rgb = picture.getRGB(x, y)
                if ((rgb shr 16 and 0xFF) + (rgb shr 8 and 0xFF) + (rgb and 0xFF) > 3 * 128) light++
            }
            assertTrue(light == 0, "the window as the system composites it is its dark frame, $light light samples")
        } finally {
            onAwt { window.close() }
        }
    }
}
