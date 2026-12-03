package toolkit.ui.host

import org.junit.Assume
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * X11's refreshes pace the interface as Windows' compositor does: each wait ends at the screen's next refresh, so a
 * run of them takes as many refreshes, not less (drawing faster than the screen shows) nor much more. Where the server
 * has Present; skipped where there is no X11.
 */
class X11VblankTest {
    @Test
    fun eachWaitEndsAtTheNextRefresh() {
        Assume.assumeTrue("X11", System.getProperty("os.name").orEmpty().startsWith("Linux") && System.getenv("DISPLAY") != null)
        val refreshes = assertNotNull(X11Vblank.open(), "a server with Present gives its refreshes")
        refreshes.use { clock ->
            assertTrue(clock.next())
            val waits = 30
            val started = System.nanoTime()
            repeat(waits) { assertTrue(clock.next(), "a wait ended without a refresh") }
            val each = (System.nanoTime() - started) / 1e6 / waits
            // Between a 240 Hz screen's refresh and a 30 Hz one's: never back at once, never stuck.
            assertTrue(each in 4.0..34.0, "a wait took $each ms")
        }
    }
}
