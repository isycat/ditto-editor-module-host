package toolkit.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

/** A number field's thousands stand apart while it is looked at, and it is a plain number while it is typed in. */
@OptIn(ExperimentalTestApi::class)
class ThousandsInFieldsTest {
    @Test
    fun thousandsStandApartUntilItIsTypedIn() = runComposeUiTest {
        var far by mutableDoubleStateOf(10000.0)
        setContent { EditorTheme { Column(Modifier.width(300.dp)) { NumberField(far, { far = it }, unit = "m", name = "Far") } } }
        onNodeWithText("10\u00A0000", substring = true, useUnmergedTree = true).assertExists()
        onNodeWithText("m", substring = true, useUnmergedTree = true).assertExists()
        onNodeWithContentDescription("Far").performClick()
        waitForIdle()
        onNode(hasSetTextAction()).assertTextContains("10000")
        onNode(hasSetTextAction()).performTextReplacement("100000")
        onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(100000.0, far)
        onNodeWithText("100\u00A0000", substring = true, useUnmergedTree = true).assertExists()
    }

    @Test
    fun pixelsSeedsAndNamesAreOneNumber() = runComposeUiTest {
        setContent {
            EditorTheme {
                Column(Modifier.width(300.dp)) {
                    SeedField(48213, {})
                    NumberField(2048.0, {}, integer = true, unit = "px")
                    NumberField(8080.0, {}, integer = true, thousands = false)
                }
            }
        }
        for (reads in listOf("48213", "2048", "8080")) onNodeWithText(reads, substring = true, useUnmergedTree = true).assertExists()
    }
}
