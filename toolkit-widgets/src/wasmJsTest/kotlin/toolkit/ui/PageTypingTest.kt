@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package toolkit.ui

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.browser.document
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.w3c.dom.HTMLElement

/** Letters typed into a page's text field faster than its frames ([TypedInOrder]), put in by the browser as a key's are. */
@OptIn(ExperimentalComposeUiApi::class)
class PageTypingTest {
    @Test
    fun lettersTypedFasterThanFramesKeepTheirOrder() = runTest {
        val page = document.createElement("div") as HTMLElement
        page.style.width = "300px"
        page.style.height = "100px"
        document.body!!.appendChild(page)
        var typed by mutableStateOf(TextFieldValue(""))
        ComposeViewport(page) {
            TypedInOrder {
                val keys = remember { FocusRequester() }
                BasicTextField(typed, { typed = it }, Modifier.size(200.dp, 30.dp).focusRequester(keys))
                LaunchedEffect(Unit) { keys.requestFocus() }
            }
        }
        val text = "the quick brown fox jumps over the lazy dog, twice".replace(' ', '-')
        withContext(Dispatchers.Default) {
            var waited = 0
            while (!inField() && waited++ < 100) delay(10)
            for (letter in text) {
                put(letter.toString())
                delay(3)
            }
            delay(200)
        }
        assertEquals(text, typed.text)
        page.remove()
    }
}

/** Whether the element Compose types into has the page's keyboard. */
private fun inField(): Boolean = js(
    """{
    let at = document.activeElement;
    while (at && at.shadowRoot && at.shadowRoot.activeElement) at = at.shadowRoot.activeElement;
    return !!at && at.isContentEditable;
}""",
)

/**
 * [letter] typed where the element's caret stands, as the browser does it: it first tells where the letter goes, which it
 * leaves out where a script types, and then puts it in.
 */
private fun put(letter: String): Unit = js(
    """{
    let at = document.activeElement, caret = window.getSelection();
    while (at.shadowRoot && at.shadowRoot.activeElement) {
        caret = at.shadowRoot.getSelection ? at.shadowRoot.getSelection() : caret;
        at = at.shadowRoot.activeElement;
    }
    const where = caret.getRangeAt(0).cloneRange();
    const typed = new InputEvent('beforeinput', { data: letter, inputType: 'insertText', bubbles: true, composed: true, cancelable: true });
    Object.defineProperty(typed, 'getTargetRanges', { value: () => [where] });
    at.dispatchEvent(typed);
    document.execCommand('insertText', false, letter);
}""",
)
