package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Middle button autoscroll on a list, as a person gives it, headless: held and moved it scrolls towards the pointer and
 * stops when let go; a click keeps it on until the next press; a row that takes the middle button keeps it.
 */
@OptIn(ExperimentalTestApi::class)
class MiddleButtonAutoScrollTest {
    private val list = LazyListState()
    private val offset get() = list.firstVisibleItemIndex * 1000 + list.firstVisibleItemScrollOffset

    private fun ComposeUiTest.screen() {
        // Autoscroll asks for every frame while on: the clock moves only as each test moves it.
        mainClock.autoAdvance = false
        setContent {
            LazyColumn(Modifier.size(300.dp, 300.dp).testTag("list").middleButtonAutoScroll(list), state = list) {
                item {
                    // Takes the middle button as a tab does, to close on it.
                    Box(Modifier.fillMaxWidth().height(40.dp).testTag("tab").pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
                                if (event.type == PointerEventType.Press && event.button == PointerButton.Tertiary) event.changes.forEach { it.consume() }
                            }
                        }
                    })
                }
                items(200) { Box(Modifier.fillMaxWidth().height(30.dp)) }
            }
        }
        mainClock.advanceTimeBy(50)
    }

    @Test
    fun heldAndMovedItScrollsTowardsThePointerUntilLetGo() = runComposeUiTest {
        screen()
        onNodeWithTag("list").performMouseInput {
            moveTo(Offset(100f, 100f))
            press(MouseButton.Tertiary)
            moveTo(Offset(100f, 200f))
        }
        mainClock.advanceTimeBy(500)
        val scrolled = offset
        assertTrue(scrolled > 0, "scrolled down")
        onNodeWithTag("list").performMouseInput { release(MouseButton.Tertiary) }
        mainClock.advanceTimeBy(500)
        assertEquals(scrolled, offset, "let go after moving, it stopped")
    }

    @Test
    fun aClickKeepsItOnUntilTheNextPress() = runComposeUiTest {
        screen()
        onNodeWithTag("list").performMouseInput {
            moveTo(Offset(100f, 100f))
            press(MouseButton.Tertiary)
            release(MouseButton.Tertiary)
            moveTo(Offset(100f, 250f))
        }
        mainClock.advanceTimeBy(500)
        val scrolled = offset
        assertTrue(scrolled > 0, "on after a click")
        onNodeWithTag("list").performMouseInput {
            press(MouseButton.Primary)
            release(MouseButton.Primary)
        }
        mainClock.advanceTimeBy(500)
        assertEquals(scrolled, offset, "a press stopped it")
    }

    @Test
    fun aRowTakingTheMiddleButtonKeepsIt() = runComposeUiTest {
        screen()
        onNodeWithTag("tab").performMouseInput {
            moveTo(Offset(100f, 10f))
            press(MouseButton.Tertiary)
        }
        onNodeWithTag("list").performMouseInput { moveTo(Offset(100f, 250f)) }
        mainClock.advanceTimeBy(500)
        assertEquals(0, offset)
    }

    @Test
    fun speedGrowsPastTheStillCircle() {
        assertEquals(0f, autoScrollSpeed(8f, 2f))
        assertEquals(-autoScrollSpeed(30f, 2f), autoScrollSpeed(-30f, 2f))
        assertTrue(autoScrollSpeed(200f, 2f) > 2 * autoScrollSpeed(100f, 2f))
    }
}
