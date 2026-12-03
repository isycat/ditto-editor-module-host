package toolkit.ui

import java.awt.EventQueue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Off the screen, a window opens without asking for the system's focus, so whoever types on the machine keeps it; on
 * Windows it stands on a private desktop, which no one sees and which takes no input, on its main screen, where Windows
 * composes the picture captures read.
 */
class OffScreenFocusTest {
    @Test
    fun aWindowOpenedOffTheScreenTakesNoFocusAndShowsNowhere() {
        OffScreen.install()
        EventQueue.invokeAndWait {
            val frame = java.awt.Frame("off-screen focus test")
            frame.setBounds(OffScreen.spot, OffScreen.spot, 200, 100)
            frame.isVisible = true
            try {
                assertFalse(frame.isAutoRequestFocus, "it was shown asking for focus")
                if (System.getProperty("os.name").startsWith("Windows")) {
                    assertTrue(toolkit.ui.host.PrivateDesktop.holds(frame), "it is on the person's desktop, not a private one")
                    assertEquals(java.awt.Point(0, 0), frame.location, "it stands on the private desktop's main screen, where Windows composes it")
                }
            } finally {
                frame.dispose()
            }
        }
    }

    /**
     * A window put on a screen after it got its native window, as a window's state may place it, still shows nowhere
     * once shown: on a private desktop or display, unviewable on a person's X11 display, off every screen on macOS.
     */
    @Test
    fun aWindowPutOnAScreenBeforeItShowsIsShownNowhere() {
        OffScreen.install()
        val frame = java.awt.Frame("off-screen placed test")
        try {
            EventQueue.invokeAndWait {
                frame.setSize(1500, 920)
                frame.addNotify()
                frame.setLocation(0, 0)
                frame.isVisible = true
            }
            // Its showing handled, as AWT posts it: on X11 once the server has mapped the window, which may be after
            // the event queue has run dry more than once.
            val until = System.nanoTime() + 10_000_000_000L
            var nowhere = false
            while (!nowhere && System.nanoTime() < until) {
                EventQueue.invokeAndWait { nowhere = OffScreen.shownNowhere(frame) }
                if (!nowhere) Thread.sleep(10)
            }
            EventQueue.invokeAndWait { assertTrue(OffScreen.shownNowhere(frame), "the window at ${frame.bounds} shows on a screen") }
        } finally {
            EventQueue.invokeAndWait { frame.dispose() }
        }
    }
}
