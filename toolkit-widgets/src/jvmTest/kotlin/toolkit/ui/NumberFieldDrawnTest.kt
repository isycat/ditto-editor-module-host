package toolkit.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A number's field is drawn as its text until it takes the keyboard (PERF-35), by a click or Tab as a text field does, its
 * number then selected to type over.
 */
@OptIn(ExperimentalTestApi::class)
class NumberFieldDrawnTest {
    @Test
    fun noTextFieldIsMadeUntilAClickGivesItTheKeyboardWithItsNumberSelected() = runComposeUiTest {
        var value by mutableDoubleStateOf(1.5)
        setContent { EditorTheme { NumberField(value, { value = it }, Modifier.testTag("number")) } }
        waitForIdle()
        assertEquals(0, onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size, "no text field while it shows")
        onNodeWithTag("number").performMouseInput { click(center) }
        waitForIdle()
        assertEquals(1, onAllNodes(hasSetTextAction() and isFocused()).fetchSemanticsNodes().size, "the click gave the text field the keyboard")
        // Its number selected: typing replaces it whole.
        onNode(hasSetTextAction()).performTextInput("7"); onNode(hasSetTextAction()).performImeAction()
        waitForIdle()
        assertEquals(7.0, value)
        // Done with, it is drawn as its text again.
        assertEquals(0, onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size)
    }

    @Test
    fun tabTakesTheKeyboardIntoItAsIntoATextField() = runComposeUiTest {
        var value by mutableDoubleStateOf(2.0)
        setContent {
            EditorTheme {
                Column {
                    TextInput("name", {}, Modifier.testTag("name"))
                    NumberField(value, { value = it }, Modifier.testTag("number"))
                }
            }
        }
        onNodeWithTag("name").performMouseInput { click(center) }
        waitForIdle()
        onNodeWithTag("name").performKeyInput { pressKey(Key.Tab) }
        waitForIdle()
        assertEquals(1, onAllNodes(hasSetTextAction() and isFocused() and SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.EditableText, androidx.compose.ui.text.AnnotatedString("2"))).fetchSemanticsNodes().size)
        onNode(hasSetTextAction() and isFocused()).performTextInput("5"); onNode(hasSetTextAction() and isFocused()).performImeAction()
        waitForIdle()
        assertEquals(5.0, value)
    }

    @Test
    fun aDragScrubsAndMakesNoTextField() = runComposeUiTest {
        var value by mutableDoubleStateOf(0.0)
        setContent { EditorTheme { NumberField(value, { value = it }, Modifier.testTag("number").width(120.dp)) } }
        onNodeWithTag("number").performMouseInput { moveTo(center); press(); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(6f, 0f)) }; release() }
        waitForIdle()
        assertTrue(value > 0.0, "scrubbed: $value")
        assertEquals(0, onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size)
    }
}
