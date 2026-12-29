package toolkit.ui

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** What is typed for one object is set on it, though the panel shows another with an equal value by then. */
@OptIn(ExperimentalTestApi::class)
class FieldsOfTest {
    private val set = ArrayList<String>()
    private var chosen by mutableStateOf("lamp")
    /** Something else the panel shows, which composes it again with new callbacks for the same object. */
    private var ticks by mutableStateOf(0)

    private fun ComposeUiTest.typeInto(text: String) {
        onNodeWithTag("field").performMouseInput { click(center) }
        waitForIdle()
        onNode(hasSetTextAction() and isFocused()).performTextReplacement(text)
        waitForIdle()
    }

    @Test
    fun textTypedForOneIsSetOnItAsAnotherShows() = runComposeUiTest {
        setContent { EditorTheme { FieldsOf(chosen) { val of = chosen; TextInput("same", { set += "$of: $it" }, Modifier.testTag("field")) } } }
        typeInto("typed")
        chosen = "door"
        waitForIdle()
        assertEquals(listOf("lamp: typed"), set)
        assertEquals(0, onAllNodes(isFocused()).fetchSemanticsNodes().size, "fresh, without the keyboard")
        typeInto("later")
        onNode(hasSetTextAction() and isFocused()).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(listOf("lamp: typed", "door: later"), set)
    }

    @Test
    fun aNumberPreviewedIsSetAndItsPreviewEndedOnItsOwnObject() = runComposeUiTest {
        setContent {
            EditorTheme {
                FieldsOf(chosen) {
                    val of = chosen
                    NumberField(1.0, { set += "$of: $it" }, Modifier.testTag("field"), onScrubStart = { set += "$of starts" }, onScrubEnd = { set += "$of ends" })
                }
            }
        }
        typeInto("7")
        mainClock.advanceTimeBy(5_000)
        waitForIdle()
        assertEquals(listOf("lamp starts", "lamp: 7.0"), set)
        chosen = "door"
        waitForIdle()
        mainClock.advanceTimeBy(5_000)
        waitForIdle()
        assertEquals(listOf("lamp starts", "lamp: 7.0", "lamp: 7.0", "lamp ends"), set)
    }

    @Test
    fun aPreviewTheValueFollowedEndsAsAnotherObjectShows() = runComposeUiTest {
        var value by mutableStateOf(1.0)
        setContent {
            EditorTheme {
                FieldsOf(chosen) {
                    val of = chosen
                    NumberField(if (of == "lamp") value else 1.0, { value = it }, Modifier.testTag("field"), onScrubStart = { set += "$of starts" }, onScrubEnd = { set += "$of ends" })
                }
            }
        }
        typeInto("7")
        mainClock.advanceTimeBy(5_000)
        waitForIdle()
        chosen = "door"
        waitForIdle()
        assertEquals(7.0, value)
        assertEquals(listOf("lamp starts", "lamp ends"), set)
    }

    @Test
    fun theSameObjectShownAgainNeverCutsTypingShort() = runComposeUiTest {
        setContent { EditorTheme { FieldsOf(chosen) { val at = ticks; TextInput("same", { set += "$at: $it" }, Modifier.testTag("field")) } } }
        typeInto("typ")
        repeat(3) { ticks++; waitForIdle() }
        onNode(hasSetTextAction() and isFocused()).performTextInput("ed")
        assertEquals(emptyList(), set)
        onNode(hasSetTextAction() and isFocused()).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(listOf("3: typed"), set, "with what sets it now")
    }

    @Test
    fun aPanelThatGoesSetsWhatWasTypedOnce() = runComposeUiTest {
        var shown by mutableStateOf(true)
        setContent { EditorTheme { if (shown) FieldsOf(chosen) { TextInput("same", { set += it }, Modifier.testTag("field")) } } }
        typeInto("typed")
        shown = false
        waitForIdle()
        assertEquals(listOf("typed"), set)
    }

    /** What [chosen] is shown by: each object's own value, bounds and callbacks, and how often a scrub of it starts and ends. */
    private fun ComposeUiTest.showNumbers(value: (String) -> Double = { 1.0 }) = setContent {
        EditorTheme {
            FieldsOf(chosen) {
                val of = chosen
                NumberField(
                    value(of), { set += "$of: $it" }, Modifier.width(200.dp).testTag("field"), step = 1.0, range = if (of == "lamp") 0.0..2.0 else 0.0..5.0,
                    onScrubStart = { set += "$of starts" }, onScrubEnd = { set += "$of ends" },
                )
            }
        }
    }

    private fun ComposeUiTest.fieldId() = onNodeWithTag("field").fetchSemanticsNode().id

    @Test
    fun aNumberNobodyUsedStaysAndIsTheNewObjects() = runComposeUiTest {
        showNumbers { if (it == "lamp") 1.0 else 3.0 }
        waitForIdle()
        val before = fieldId()
        chosen = "door"
        waitForIdle()
        assertEquals(before, fieldId(), "the same field")
        onNodeWithText("3").assertExists()
        // Scrubbed far past its bounds, it is the new object's that are kept to, and it that is told.
        onNodeWithTag("field").performMouseInput { moveTo(center); press(); moveBy(Offset(30f, 0f)); moveBy(Offset(60f, 0f)); release() }
        waitForIdle()
        assertEquals("door starts", set.first())
        assertEquals("door: 5.0", set[set.size - 2])
        assertEquals("door ends", set.last())
        set.clear()
        typeInto("4")
        onNode(hasSetTextAction() and isFocused()).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals("door: 4.0", set.first { ':' in it })
        assertEquals(emptyList(), set.filter { "lamp" in it })
    }

    @Test
    fun aNumberUsedIsMadeAnewOnce() = runComposeUiTest {
        showNumbers()
        waitForIdle()
        // Typed in and left with a value its object refuses: nothing of it shows on the next.
        typeInto("2")
        onNode(hasSetTextAction() and isFocused()).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        val used = fieldId()
        chosen = "door"
        waitForIdle()
        val fresh = fieldId()
        assertNotEquals(used, fresh)
        onNodeWithText("1").assertExists()
        chosen = "chair"
        waitForIdle()
        assertEquals(fresh, fieldId())
    }

    @Test
    fun aScrubNeverGoesOnToAnotherObject() = runComposeUiTest {
        showNumbers()
        onNodeWithTag("field").performMouseInput { moveTo(center); press(); moveBy(Offset(30f, 0f)) }
        waitForIdle()
        assertEquals("lamp starts", set.first())
        chosen = "door"
        waitForIdle()
        onNodeWithTag("field").performMouseInput { moveBy(Offset(30f, 0f)); release() }
        waitForIdle()
        assertEquals(emptyList(), set.filter { "door" in it })
    }

    /** Its text field keeps what it showed to undo to, so one object's text would come back on another. */
    @Test
    fun undoingNeverPutsOneObjectsTextOnAnother() = runComposeUiTest {
        setContent { EditorTheme { FieldsOf(chosen) { val of = chosen; TextInput("text of $of", { set += "$of: $it" }, Modifier.testTag("field")) } } }
        waitForIdle()
        chosen = "door"
        waitForIdle()
        onNodeWithTag("field").performMouseInput { click(center) }
        waitForIdle()
        val held = if (System.getProperty("os.name").startsWith("Mac")) Key.MetaLeft else Key.CtrlLeft
        onNode(isFocused()).performKeyInput { keyDown(held); pressKey(Key.Z); keyUp(held) }
        onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(emptyList(), set)
        onNodeWithText("text of door").assertExists()
    }
}
