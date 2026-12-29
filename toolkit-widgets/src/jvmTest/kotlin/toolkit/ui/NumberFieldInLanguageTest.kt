package toolkit.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.AfterTest
import com.isycat.compose.ditto.Sums
import kotlin.test.Test
import kotlin.test.assertEquals
import toolkit.text.Catalog
import toolkit.text.English
import toolkit.text.Languages

/** A number's field in German: it shows a comma, and takes a comma typed or a point pasted as the same decimal mark. */
@OptIn(ExperimentalTestApi::class)
class NumberFieldInLanguageTest {
    @AfterTest
    fun english() {
        Languages.current = English
    }

    /** Clicks the field, whose number is then selected, and puts [text] in its place at once, as typing or a paste does. */
    private fun ComposeUiTest.enter(text: String) {
        onNodeWithTag("number").performMouseInput { click() }
        waitForIdle()
        onNode(isFocused()).performTextInput(text)
        onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
    }

    @Test
    fun aCommaTypedAndAPointPastedSetTheSameNumber() = runComposeUiTest {
        Languages.current = Catalog.of("de", emptyList())
        var value by mutableDoubleStateOf(1.25)
        setContent { EditorTheme { NumberField(value, { value = it }, Modifier.testTag("number")) } }
        onNodeWithText("1,25").assertExists()
        enter("4,5")
        assertEquals(4.5, value)
        onNodeWithText("4,5").assertExists()
        enter("0.75")
        assertEquals(0.75, value)
        onNodeWithText("0,75").assertExists()
    }

    @Test
    fun aNumberLeftAsItReadsStaysAsItIs() = runComposeUiTest {
        Languages.current = Catalog.of("de", emptyList())
        var value by mutableDoubleStateOf(-12.5)
        setContent { EditorTheme { NumberField(value, { value = it }, Modifier.testTag("number")) } }
        enter("-12,5")
        assertEquals(-12.5, value)
    }

    @Test
    fun aDialReadsACommaAndAPoint() {
        Languages.current = Catalog.of("de", emptyList())
        assertEquals(4.5, typedValue("4,5 dB", "dB", percent = false))
        assertEquals(4.5, typedValue("4.5", "dB", percent = false))
        assertEquals(0.125, typedValue("12,5%", null, percent = true))
    }

    @Test
    fun aDialTakesASum() {
        assertEquals(6.0, typedNumber("5+1", "dB", percent = false, Sums()))
        assertEquals(0.06, typedNumber("5+1", null, percent = true, Sums()))
        assertEquals(0.5, typedNumber("0.25*2", null, percent = true, Sums()))
        assertEquals(null, typedNumber("loud", "dB", percent = false, Sums()))
    }
}
