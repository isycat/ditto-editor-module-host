package toolkit.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A window's title bar maximises on a double click and not on a single one, however early in the window's clock the
 * click comes: a native window's clock starts at 0, so a press 100 ms in must not count as the second of a pair.
 */
@OptIn(ExperimentalTestApi::class)
class WindowBarClicksTest {
    private class Recorded : WindowControls {
        var toggles = 0
        override val maximised = false
        override fun minimise() {}
        override fun toggleMaximised() { toggles++ }
        override fun move() {}
    }

    @Test
    fun aSingleClickEarlyInTheClockMaximisesNothing() = runComposeUiTest {
        val controls = Recorded()
        setContent { EditorTheme { WindowTabBar(controls, "t", false, menu = {}, tabs = {}, actions = {}, onClose = {}) } }
        mainClock.advanceTimeBy(100)
        onRoot().performMouseInput { click() }
        waitForIdle()
        assertEquals(0, controls.toggles, "one click is not a double click")
    }

    @Test
    fun twoClicksCloseTogetherMaximiseOnce() = runComposeUiTest {
        val controls = Recorded()
        setContent { EditorTheme { WindowTabBar(controls, "t", false, menu = {}, tabs = {}, actions = {}, onClose = {}) } }
        mainClock.advanceTimeBy(100)
        onRoot().performMouseInput { click(); advanceEventTime(120); click() }
        waitForIdle()
        assertEquals(1, controls.toggles, "a double click maximises once")
    }

    @Test
    fun aWindowReadsDoubleClicksAgainstTheSystemsTime() = runComposeUiTest {
        var allowed = 0L
        setContent { EditorTheme { allowed = androidx.compose.ui.platform.LocalViewConfiguration.current.doubleTapTimeoutMillis } }
        waitForIdle()
        assertEquals(systemDoubleClickMillis(), allowed, "the window's double-tap time is the system's")
    }
}
