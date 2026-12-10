package toolkit.ui.host

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import org.junit.Assume
import java.awt.EventQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A window hidden on X11 as an off-screen run hides it on a person's display: AWT has it shown, at its size, while
 * the server shows none of it, and its interface draws off screen, where a capture reads every pixel it drew.
 */
class X11HiddenTest {
    private fun <T> onAwt(block: () -> T): T {
        val done = java.util.concurrent.CompletableFuture<T>()
        EventQueue.invokeLater { runCatching(block).fold({ done.complete(it) }, { done.completeExceptionally(it) }) }
        try {
            return done.get(60, TimeUnit.SECONDS)
        } catch (failed: java.util.concurrent.ExecutionException) {
            throw failed.cause ?: failed
        }
    }

    @Test
    fun aHiddenWindowIsShownToAwtNotByTheServerAndItsPixelsAreRead() {
        Assume.assumeTrue("X11", System.getProperty("os.name").orEmpty().startsWith("Linux") && System.getenv("DISPLAY") != null && X11Hidden.available)
        val before = System.getProperty("toolkit.offScreen")
        System.setProperty("toolkit.offScreen", "true")
        val scene = onAwt {
            SceneWindow("hidden", java.awt.datatransfer.Clipboard("hidden test"), content = { Box(Modifier.fillMaxSize().background(Color.Red)) }).also { hosted ->
                // As an off-screen run hides each window on a person's display, once it has its native window.
                hosted.window.addNotify()
                assertTrue(X11Hidden.hide(hosted.window))
                hosted.show(java.awt.Rectangle(0, 0, 320, 240))
            }
        }
        try {
            val picture = onAwt { scene.capture() }.get(60, TimeUnit.SECONDS)
            onAwt {
                assertTrue(scene.window.isShowing, "AWT has it shown")
                assertTrue(X11Hidden.holds(scene.window))
                assertFalse(X11Hidden.viewable(scene.window), "the server shows none of it")
                assertEquals(320 to 240, scene.window.width to scene.window.height)
                // Its frame's insets are AWT's own, as a window manager's frame would give them: its content fills the rest.
                val insets = scene.window.insets
                assertEquals(320 - insets.left - insets.right to 240 - insets.top - insets.bottom, scene.canvas.width to scene.canvas.height)
                assertFailsWith<IllegalStateException> { WindowPrint.image(scene.window, 320, 240) }
            }
            val state = onAwt { "window ${scene.window.width}x${scene.window.height}, canvas ${scene.canvas.width}x${scene.canvas.height}, surface ${scene.surfaceSize}, laid out ${scene.laidOut}, frames ${scene.frames}" }
            assertEquals(onAwt { scene.laidOut }?.let { it.width to it.height }, picture.width to picture.height, "the capture is the surface whole ($state; picture ${picture.width}x${picture.height})")
            for ((x, y) in listOf(1 to 1, picture.width / 2 to picture.height / 2, picture.width - 2 to picture.height - 2)) {
                assertEquals(0xFFFF0000.toInt(), picture.getRGB(x, y), "the pixel at $x,$y")
            }
        } finally {
            onAwt { scene.close() }
            if (before == null) System.clearProperty("toolkit.offScreen") else System.setProperty("toolkit.offScreen", before)
        }
    }
}
