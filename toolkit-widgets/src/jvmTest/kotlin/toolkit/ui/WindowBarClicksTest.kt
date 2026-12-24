package toolkit.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.runtime.mutableStateOf
import com.isycat.compose.ditto.TitleBar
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

    @androidx.compose.runtime.Composable
    private fun Bar(controls: WindowControls, wide: Boolean = false, onClose: () -> Unit = {}) =
        EditorTheme { TitleBar("t", window = rememberTitleWindow(controls, wide, onClose)) }

    @Test
    fun itsButtonsActOnTheWindowAndStandAsFarApartAsThePersonAsks() = runComposeUiTest {
        val controls = Recorded()
        var closed = 0
        var wide by mutableStateOf(false)
        setContent { Bar(controls, wide) { closed++ } }
        onNodeWithContentDescription("Minimise").performMouseInput { click() }
        onNodeWithContentDescription("Maximise").performMouseInput { click() }
        onNodeWithContentDescription("Close").performMouseInput { click() }
        waitForIdle()
        assertEquals(listOf(1, 1, 1), listOf(controls.minimised, controls.toggles, closed))
        fun apart() = onNodeWithContentDescription("Close").getUnclippedBoundsInRoot().left - onNodeWithContentDescription("Maximise").getUnclippedBoundsInRoot().left
        val close = apart()
        wide = true
        waitForIdle()
        assertEquals(12f, (apart() - close).value, 1.5f)
    }

    @Test
    fun aSingleClickEarlyInTheClockMaximisesNothing() = runComposeUiTest {
        val controls = Recorded()
        setContent { Bar(controls) }
        mainClock.advanceTimeBy(100)
        onRoot().performMouseInput { click() }
        waitForIdle()
        assertEquals(0, controls.toggles, "one click is not a double click")
    }

    @Test
    fun twoClicksCloseTogetherMaximiseOnce() = runComposeUiTest {
        val controls = Recorded()
        setContent { Bar(controls) }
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
