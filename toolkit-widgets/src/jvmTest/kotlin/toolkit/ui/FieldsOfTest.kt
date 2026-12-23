package toolkit.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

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
        onNode(hasSetTextAction() and isFocused()).performImeAction()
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
        onNode(hasSetTextAction() and isFocused()).performImeAction()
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
}
