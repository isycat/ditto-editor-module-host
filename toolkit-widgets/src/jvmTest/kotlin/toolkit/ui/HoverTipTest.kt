package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertSame

/**
 * A tip goes with what it belongs to: a button kept composed but no longer placed, as in a document behind another,
 * hears nothing of the pointer going (EDITOR-73).
 */
@OptIn(ExperimentalTestApi::class)
class HoverTipTest {
    private var placed by mutableStateOf(true)

    private fun ComposeUiTest.show() {
        assertSame(InWindow, widgetPlatform, "tips as native programs and pages show them")
        setContent {
            EditorTheme {
                Layout({ Tip("Saves it") { Box(Modifier.size(80.dp).testTag("button")) } }, Modifier.fillMaxSize()) { kept, constraints ->
                    val button = kept.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
                    layout(constraints.maxWidth, constraints.maxHeight) { if (placed) button.place(0, 0) }
                }
            }
        }
    }

    private fun ComposeUiTest.rest(at: Offset) = onNodeWithTag("button").performMouseInput { moveTo(at) }

    @Test
    fun aTipGoesOnceItsOwnerIsNoLongerPlaced() = runComposeUiTest {
        show()
        rest(Offset(20f, 20f))
        mainClock.advanceTimeBy(1000)
        onNodeWithText("Saves it").assertExists()
        placed = false
        waitForIdle()
        onNodeWithText("Saves it").assertDoesNotExist()
        mainClock.advanceTimeBy(2000)
        onNodeWithText("Saves it").assertDoesNotExist()
        // Placed again, it tips as before.
        placed = true
        waitForIdle()
        rest(Offset(30f, 30f))
        mainClock.advanceTimeBy(1000)
        onNodeWithText("Saves it").assertExists()
    }

    @Test
    fun aTipStillWaitedForNeverShowsOnceItsOwnerIsNoLongerPlaced() = runComposeUiTest {
        show()
        rest(Offset(20f, 20f))
        mainClock.advanceTimeBy(300)
        onNodeWithText("Saves it").assertDoesNotExist()
        placed = false
        waitForIdle()
        mainClock.advanceTimeBy(2000)
        onNodeWithText("Saves it").assertDoesNotExist()
    }
}
