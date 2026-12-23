package toolkit.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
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
        var minimised = 0
        var moves = 0
        override val maximised = false
        override fun minimise() { minimised++ }
        override fun toggleMaximised() { toggles++ }
        override fun move() { moves++ }
    }

    /** A bar with a tab and an action that count their presses, and the window's own buttons. */
    private class Pressed {
        var tab = 0
        var action = 0
        var closed = 0
    }

    @androidx.compose.runtime.Composable
    private fun Bar(controls: WindowControls?, pressed: Pressed, ownOnly: Boolean) {
        EditorTheme {
            androidx.compose.runtime.CompositionLocalProvider(LocalWindowBarOwnOnly provides ownOnly) { WindowTabBar(
                controls, "t", false, menu = {},
                tabs = { androidx.compose.foundation.layout.Box(Modifier.size(120.dp, 30.dp).testTag("tab").clickable { pressed.tab++ }) },
                actions = { androidx.compose.foundation.layout.Box(Modifier.size(30.dp).testTag("action").clickable { pressed.action++ }) },
                onClose = { pressed.closed++ },
            ) }
        }
    }

    @Test
    fun aBarThatIsTheWindowsAloneMovesPutsAwayAndClosesItAndDoesNothingElse() = runComposeUiTest {
        val controls = Recorded()
        val pressed = Pressed()
        var ownOnly by androidx.compose.runtime.mutableStateOf(true)
        setContent { Bar(controls, pressed, ownOnly) }
        mainClock.advanceTimeBy(1000)
        onNodeWithTag("tab").performMouseInput { click() }
        // Long after, so the two are no double click, which maximises wherever on the bar it falls.
        onNodeWithTag("action").performMouseInput { advanceEventTime(2000); click() }
        waitForIdle()
        assertEquals(0, controls.toggles)
        assertEquals(0, pressed.tab, "a tab takes no press")
        assertEquals(0, pressed.action, "nor an action")
        onNodeWithContentDescription("Minimise").performMouseInput { click() }
        onNodeWithContentDescription("Maximise").performMouseInput { click() }
        onNodeWithContentDescription("Close").performMouseInput { click() }
        waitForIdle()
        assertEquals(1, controls.minimised, "its own buttons act: minimise")
        assertEquals(1, controls.toggles, "maximise")
        assertEquals(1, pressed.closed, "and close")
        onNodeWithTag("tab").performMouseInput { advanceEventTime(2000); moveTo(center); press(); moveBy(androidx.compose.ui.geometry.Offset(60f, 0f)); release() }
        waitForIdle()
        assertEquals(1, controls.moves, "a press dragged on a tab moves the window, as one on the bar's empty part")
        assertEquals(0, pressed.tab)
        ownOnly = false
        waitForIdle()
        mainClock.advanceTimeBy(1000)
        onNodeWithTag("tab").performMouseInput { click() }
        onNodeWithTag("action").performMouseInput { click() }
        waitForIdle()
        assertEquals(1, pressed.tab, "all of it acts again after")
        assertEquals(1, pressed.action)
    }

    @Test
    fun aBarThatIsNoWindowsTitleBarTakesNoPressWhileItIsItsOwnAlone() = runComposeUiTest {
        val pressed = Pressed()
        setContent { Bar(null, pressed, ownOnly = true) }
        onNodeWithTag("tab").performMouseInput { click() }
        onNodeWithTag("action").performMouseInput { click() }
        waitForIdle()
        assertEquals(0, pressed.tab)
        assertEquals(0, pressed.action)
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
