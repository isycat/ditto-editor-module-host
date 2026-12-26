package toolkit.bugs

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The review page's tab, with the browser's `window.open` stood in for: whether a real one opens is the browser's to say. */
class OpenTabTest {
    @AfterTest
    fun putBack() = restoreOpen()

    @Test
    fun theTabLetsGoOfItsOpenerBeforeItGoesToTheAddress() {
        standInForOpen(blocked = false)
        assertTrue(openUrlInDefaultBrowser("https://space.example/report/tok_abc12345"))
        assertEquals("open  _blank; opener null; https://space.example/report/tok_abc12345", done())
    }

    @Test
    fun aBlockedTabIsSaid() {
        standInForOpen(blocked = true)
        assertFalse(openUrlInDefaultBrowser("https://space.example/report/tok_abc12345"))
    }
}

private fun standInForOpen(blocked: Boolean): Unit = js(
    """{
        window.realOpen = window.realOpen || window.open;
        window.tabDone = [];
        window.open = (url, name) => {
            window.tabDone.push('open ' + url + ' ' + name);
            if (blocked) return null;
            return {
                set opener(to) { window.tabDone.push('opener ' + to); },
                location: { replace: (to) => window.tabDone.push(to) },
            };
        };
    }""",
)

private fun done(): String = js("window.tabDone.join('; ')")

private fun restoreOpen(): Unit = js("{ if (window.realOpen) window.open = window.realOpen; }")
