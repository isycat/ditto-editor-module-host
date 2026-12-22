package toolkit.ui.host

import org.junit.Assume
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the interface draws on is known as its context is readied, before any window asks for it. */
class InterfaceDeviceTest {
    @Test
    fun theDeviceIsKnownBeforeAnyWindow() {
        Assume.assumeFalse("Metal's device comes with its first window", System.getProperty("os.name").startsWith("Mac"))
        Assume.assumeTrue("another test's window made the context", GlContext.current == null)
        java.awt.Toolkit.getDefaultToolkit()
        GlContext.prepare()
        // Null where this system's OpenGL imports no pictures, which is known as early.
        val device = InterfaceDevice.readied.get(60, TimeUnit.SECONDS)
        assertNull(GlContext.current, "no window made the context")
        assertTrue(!InterfaceDevice.sharing.isDone, "the first window's device is told with the first window, as before")
        if (System.getProperty("os.name").startsWith("Windows")) assertTrue(device != null, "Windows' OpenGL shares pictures")
    }
}
