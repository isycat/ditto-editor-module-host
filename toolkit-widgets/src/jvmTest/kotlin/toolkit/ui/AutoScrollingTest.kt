package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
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
 * Autoscroll as a person gives it, headless: a middle press on a view that leaves it turns the window's wheel at the
 * press while the pointer is away, towards the pointer; a click keeps it on until the next press; a view that takes the
 * middle button itself (a tab closing on it) never starts it.
 */
@OptIn(ExperimentalTestApi::class)
class AutoScrollingTest {
    private val turns = mutableListOf<Pair<Offset, Offset>>()
    private val wheel = WindowWheel { at, notches -> turns += at to notches }

    private fun androidx.compose.ui.test.ComposeUiTest.screen() {
        // Autoscroll asks for every frame while on: the clock moves only as each test moves it.
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalWindowWheel provides wheel) {
                AutoScrolling {
                    Column(Modifier.size(400.dp, 400.dp)) {
                        Box(Modifier.fillMaxWidth().height(200.dp).testTag("view"))
                        // Takes the middle button as a tab does, to close on it.
                        Box(Modifier.fillMaxWidth().height(200.dp).testTag("tab").pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
                                    if (event.type == PointerEventType.Press && event.button == PointerButton.Tertiary) event.changes.forEach { it.consume() }
                                }
                            }
                        })
                    }
                }
            }
        }
    }

    @Test
    fun aHeldPressScrollsTowardsThePointerUntilLetGo() = runComposeUiTest {
        screen()
        onNodeWithTag("view").performMouseInput {
            moveTo(Offset(100f, 50f))
            press(MouseButton.Tertiary)
            moveTo(Offset(100f, 190f))
        }
        mainClock.advanceTimeBy(200)
        assertTrue(turns.isNotEmpty(), "the wheel turned")
        assertTrue(turns.all { (at, notches) -> at == Offset(100f, 50f) && notches.y > 0f && notches.x == 0f }, "down, at the press: $turns")
        onNodeWithTag("view").performMouseInput { release(MouseButton.Tertiary) }
        mainClock.advanceTimeBy(100)
        turns.clear()
        mainClock.advanceTimeBy(200)
        assertEquals(emptyList(), turns, "let go after moving away, it stopped")
    }

    @Test
    fun aClickKeepsItOnUntilTheNextPress() = runComposeUiTest {
        screen()
        onNodeWithTag("view").performMouseInput {
            moveTo(Offset(100f, 100f))
            press(MouseButton.Tertiary)
            release(MouseButton.Tertiary)
            moveTo(Offset(100f, 10f))
        }
        mainClock.advanceTimeBy(200)
        assertTrue(turns.isNotEmpty() && turns.all { it.second.y < 0f }, "up, towards the pointer: $turns")
        onNodeWithTag("view").performMouseInput {
            press(MouseButton.Primary)
            release(MouseButton.Primary)
        }
        mainClock.advanceTimeBy(100)
        turns.clear()
        mainClock.advanceTimeBy(200)
        assertEquals(emptyList(), turns, "a press stopped it")
    }

    @Test
    fun aViewTakingTheMiddleButtonKeepsIt() = runComposeUiTest {
        screen()
        onNodeWithTag("tab").performMouseInput {
            moveTo(Offset(100f, 50f))
            press(MouseButton.Tertiary)
            moveTo(Offset(100f, 190f))
        }
        mainClock.advanceTimeBy(200)
        assertEquals(emptyList(), turns)
    }
}
