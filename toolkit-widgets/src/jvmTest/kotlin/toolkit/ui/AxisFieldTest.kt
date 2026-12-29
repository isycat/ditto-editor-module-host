package toolkit.ui

import androidx.compose.ui.test.onNodeWithText
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** X, Y and Z in one row: each sets its own number, and what is done in one of them is one step to undo. */
@OptIn(ExperimentalTestApi::class)
class AxisFieldTest {
    private var place by mutableStateOf(Triple(1.0, 2.0, 3.0))
    private val steps = mutableListOf<String>()

    private fun ComposeUiTest.shown() = setContent {
        EditorTheme {
            Box(Modifier.width(420.dp)) {
                AxisField(
                    "Position", AxisNumber(place.first, { place = place.copy(first = it) }), AxisNumber(place.second, { place = place.copy(second = it) }), AxisNumber(place.third, { place = place.copy(third = it) }),
                    unit = "m", onScrubStart = { steps += "start" }, onScrubEnd = { steps += "end" },
                    reset = RowReset("0, 0, 0", place != Triple(0.0, 0.0, 0.0)) { place = Triple(0.0, 0.0, 0.0) },
                )
            }
        }
    }

    @Test
    fun eachStandsInTheRowAndSetsItsOwn() = runComposeUiTest {
        shown()
        val tops = listOf("X", "Y", "Z").map { onNodeWithContentDescription("Position $it").getUnclippedBoundsInRoot().top }
        assertEquals(1, tops.distinct().size)
        onNodeWithContentDescription("Position Y").performClick()
        waitForIdle()
        onNode(hasSetTextAction()).performTextReplacement("7")
        onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(Triple(1.0, 7.0, 3.0), place)
    }

    @Test
    fun escapeAndAScrubAreEachOneStep() = runComposeUiTest {
        shown()
        onNodeWithContentDescription("Position Z").performClick()
        waitForIdle()
        onNode(hasSetTextAction()).performTextReplacement("9")
        mainClock.advanceTimeBy(2000)
        waitForIdle()
        assertEquals(9.0, place.third)
        onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertEquals(3.0, place.third)
        assertEquals(listOf("start", "end"), steps)
        steps.clear()
        onNodeWithContentDescription("Position X").performMouseInput {
            moveTo(center)
            press()
            repeat(5) { moveBy(androidx.compose.ui.geometry.Offset(8f, 0f)) }
            release()
        }
        waitForIdle()
        assertNotEquals(1.0, place.first)
        assertEquals(listOf("start", "end"), steps)
    }

    /** Several things chosen whose numbers differ: the field says so, and what is typed is all of theirs. */
    @Test
    fun numbersThatDifferReadMixedUntilOneIsTyped() = runComposeUiTest {
        var set = 0.0
        setContent {
            EditorTheme {
                Box(Modifier.width(420.dp)) { AxisField("Position", AxisNumber(5.0, { set = it }, mixed = true), AxisNumber(2.0, {}), AxisNumber(3.0, {}), unit = "m") }
            }
        }
        onNodeWithText("Mixed").assertExists()
        onNodeWithText("5", substring = true).assertDoesNotExist()
        onNodeWithContentDescription("Position X").performClick()
        waitForIdle()
        onNode(hasSetTextAction()).performTextReplacement("7")
        onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(7.0, set)
    }

    @Test
    fun itGoesBackToItsDefault() = runComposeUiTest {
        shown()
        onNodeWithContentDescription("0, 0, 0", substring = true).performClick()
        waitForIdle()
        assertEquals(Triple(0.0, 0.0, 0.0), place)
    }
}
