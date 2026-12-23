package toolkit.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A number's field is drawn as its text until it takes the keyboard (PERF-35): drawn exactly as the text field draws
 * it, taking the keyboard by a click or Tab as the text field does, its number then selected to type over.
 */
@OptIn(ExperimentalTestApi::class)
class NumberFieldDrawnTest {
    /**
     * The fields each case draws: plain, with a unit, a slider's fill, an accent, a long value cut short, one with a
     * control, a long value cut short before its unit, one as wide as its column, and one in a row with its label.
     */
    private val cases: List<@androidx.compose.runtime.Composable () -> Unit> = listOf(
        { NumberField(1.5, {}) },
        { NumberField(110.0, {}, unit = "Hz") },
        { NumberField(0.25, {}, Modifier.width(180.dp), fill = 0.25f, range = 0.0..1.0) },
        { NumberField(-3.0, {}, accent = Color(0xFFE05555), unit = "m") },
        { NumberField(123456.789, {}, Modifier.width(60.dp), fill = 0.5f) },
        { NumberField(42.0, {}, integer = true, trailing = { Icon(Icons.Close, size = 12.dp) }) },
        { NumberField(123456.789, {}, Modifier.width(70.dp), unit = "mm") },
        { NumberField(0.0, {}, Modifier.fillMaxWidth(), unit = "\u00B0") },
        { FieldRow("Reach") { NumberField(12.25, {}, Modifier.weight(1f), unit = "m", fill = 0.4f) } },
    )

    /** Fields with too little room for what they hold, down to none, and numbers alike in one row, as a vector's on a graph's card. */
    private val narrow: List<@androidx.compose.runtime.Composable () -> Unit> = listOf(
        {
            for (width in 8..44 step 2) Row {
                NumberField(0.0, {}, Modifier.width(width.dp))
                NumberField(12.5, {}, Modifier.width(width.dp), unit = "m")
                NumberField(110.0, {}, Modifier.width(width.dp), unit = "Hz", fill = 0.5f)
            }
        },
        { for (width in listOf(24, 60, 120)) Row(Modifier.width(width.dp)) { repeat(3) { NumberField(0.0, {}, Modifier.weight(1f)) } } },
    )

    private fun ComposeUiTest.picture(drawn: Boolean, density: Float, direction: LayoutDirection, cases: List<@androidx.compose.runtime.Composable () -> Unit> = this@NumberFieldDrawnTest.cases): IntArray {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(density), LocalLayoutDirection provides direction) {
                EditorTheme {
                    CompositionLocalProvider(LocalFieldsDrawnUntilFocused provides drawn) {
                        Column(Modifier.testTag("fields").width(240.dp)) { cases.forEach { it() } }
                    }
                }
            }
        }
        waitForIdle()
        val map = onNodeWithTag("fields").captureToImage().toPixelMap()
        return IntArray(map.width * map.height) { map[it % map.width, it / map.width].hashCode() }
    }

    @Test
    fun drawnAsItsTextItLooksExactlyAsTheTextFieldDoes() = assertDrawnAsWritten(width = 240) { drawn, density, direction ->
        runComposeUiTestFor { picture(drawn, density, direction) }
    }

    /** However little room a graph's card or a crowded row leaves: what fits, and nothing over anything else. */
    @Test
    fun narrowerThanItsNumberOrItsUnitItLooksAsTheTextFieldDoesToo() = assertDrawnAsWritten(width = 240) { drawn, density, direction ->
        runComposeUiTestFor {
            picture(drawn, density, direction, narrow)
        }
    }

    private fun runComposeUiTestFor(block: ComposeUiTest.() -> IntArray): IntArray {
        var out = IntArray(0)
        runComposeUiTest { out = block() }
        return out
    }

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
