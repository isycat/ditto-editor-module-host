package toolkit.ui.host

import org.junit.Assume
import toolkit.ui.OffScreen
import java.awt.EventQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * On Windows a window stays hidden from the screen (cloaked) until its first frame is on it, so it never shows white or
 * blank first; it then shows with that frame, put on it with GDI before the graphics card's present
 * ([toolkit.ui.WindowFrames.cloak], [toolkit.ui.WindowFrames.showFirst], as [SceneWindow] uses them). A plain AWT window
 * stands for the scene's: the runners have no OpenGL to draw a scene with. Off every screen.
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
        val width = 160
        val height = 120
        // As the interface's windows are set up (toolkit.ui.InterfaceSetup): AWT erases nothing itself.
        System.setProperty("sun.awt.noerasebackground", "true")
        // A canvas that draws nothing of its own, as the scene's, in a window white where nothing paints over it.
        val surface = object : java.awt.Canvas() {
            override fun paint(g: java.awt.Graphics) {}

            override fun update(g: java.awt.Graphics) {}
        }
        val window = onAwt {
            java.awt.Frame("cloak test").apply {
                isUndecorated = true
                background = java.awt.Color.WHITE
                add(surface)
                setBounds(OffScreen.spot, OffScreen.spot, width, height)
                addNotify()
            }
        }
        try {
            val hidden = onAwt {
                assertTrue(toolkit.ui.WindowFrames.cloak(window), "cloaked")
                window.isVisible = true
                toolkit.ui.WindowFrames.hidden(window)
            }
            assertTrue(hidden, "hidden as it is shown, before any frame")
            // The first frame: dark, BGRA.
            val pixels = org.lwjgl.system.MemoryUtil.memAlloc(width * height * 4)
            try {
                repeat(width * height) { pixels.put(0x22).put(0x1F).put(0x1E).put(0xFF.toByte()) }
                pixels.flip()
                onAwt { toolkit.ui.WindowFrames.showFirst(window, surface, pixels, width, height) }
            } finally {
                org.lwjgl.system.MemoryUtil.memFree(pixels)
            }
            assertFalse(onAwt { toolkit.ui.WindowFrames.hidden(window) }, "shown once its first frame is on it")
            // What is painted on the window, as GDI reads it back: the first frame's colour (COLORREF, 0x00BBGGRR), not white.
            assertEquals(0x221F1E, onAwt { toolkit.ui.WindowFrames.painted(surface, width / 2, height / 2) }, "the window holds its first frame")
        } finally {
            onAwt { window.dispose() }
        }
    }
}
