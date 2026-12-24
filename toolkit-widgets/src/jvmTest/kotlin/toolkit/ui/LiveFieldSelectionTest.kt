package toolkit.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextRange
import kotlin.test.Test
import kotlin.test.assertEquals

/** A live field that shows with its text selected, as a find bar's: what is typed comes back as its value at every letter. */
@OptIn(ExperimentalTestApi::class)
class LiveFieldSelectionTest {
    private var query by mutableStateOf("old")

    private fun ComposeUiTest.type(text: String) = text.forEach {
        onNode(hasSetTextAction()).performTextInput(it.toString())
        waitForIdle()
    }

    private fun findBar(test: ComposeUiTest.() -> Unit) = runComposeUiTest {
        val field = FocusRequester()
        setContent {
            EditorTheme { TextInput(query, { query = it }, live = true, focusRequester = field, selection = TextRange(0, query.length)) }
        }
        runOnIdle { field.requestFocus() }
        waitForIdle()
        test()
    }

    @Test
    fun typingReplacesWhatWasSelectedAndThenGoesOn() = findBar {
        type("lamp")
        assertEquals("lamp", query)
    }

    @Test
    fun theCaretStaysWhereTheTypingLeftIt() = findBar {
        type("lp")
        onNode(hasSetTextAction()).performTextInputSelection(TextRange(1))
        type("am")
        assertEquals("lamp", query)
    }

    @Test
    fun aTextSetFromOutsideIsSelectedToTypeOver() = findBar {
        type("lamp")
        runOnIdle { query = "post" }
        waitForIdle()
        type("x")
        assertEquals("x", query)
    }
}
