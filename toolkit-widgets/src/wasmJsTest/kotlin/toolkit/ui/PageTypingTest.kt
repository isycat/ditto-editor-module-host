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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.w3c.dom.HTMLElement

/** Typing into a page's text field faster than its frames ([TypedInOrder]), put in by the browser as a key's is. */
@OptIn(ExperimentalComposeUiApi::class)
class PageTypingTest {
    private var typed by mutableStateOf(TextFieldValue(""))
    private var keyboard: SoftwareKeyboardController? = null

    /** The keys pressed with Alt that the field left. */
    private val said = ArrayList<String>()

    /** Whether they are taken. */
    private var takes = true

    /** Runs [then] with a field in the page that has the keyboard, showing [typed] and telling [heard] what is typed. */
    private fun inAField(heard: (TextFieldValue) -> Unit = { typed = it }, then: suspend () -> Unit) = runTest {
        val page = document.createElement("div") as HTMLElement
        page.style.width = "300px"
        page.style.height = "100px"
        document.body!!.appendChild(page)
        ComposeViewport(page) {
            EditorTheme {
                keyboard = LocalSoftwareKeyboardController.current
                val keys = remember { FocusRequester() }
                val pressed = Modifier.onKeyEvent {
                    // A field takes what it types itself: what it leaves is told here.
                    if (it.type == KeyEventType.KeyDown && it.isAltPressed && it.key != Key.AltLeft) said += "${it.key} after ${typed.text}"
                    takes && it.isAltPressed
                }
                BasicTextField(typed, heard, pressed.size(200.dp, 30.dp).focusRequester(keys))
                LaunchedEffect(Unit) { keys.requestFocus() }
            }
        }
        try {
            withContext(Dispatchers.Default) {
                var waited = 0
                while (inElement() == null && waited++ < 100) delay(10)
                delay(100)
                then()
            }
        } finally {
            page.remove()
        }
    }

    @Test
    fun lettersTypedFasterThanFramesKeepTheirOrder() = inAField {
        val text = "the quick brown fox jumps over the lazy dog, twice".replace(' ', '-')
        inEachFrame(text.length) { put(text[it].toString()) }
        delay(200)
        assertEquals(text, typed.text)
    }

    @Test
    fun aValueTypedOverAndPutBackLeavesTheFieldWorking(): TestResult {
        var refuses = true
        typed = TextFieldValue(COLOUR, TextRange(0, COLOUR.length))
        // The letter that took the place of the value is not taken: the value stands again, the caret at its end.
        return inAField({ typed = if (refuses) TextFieldValue(COLOUR, TextRange(COLOUR.length)) else it }) {
            put("x")
            // Other keys keep the letter's outcome from the element until the value stands again.
            inEachFrame(10) { shift() }
            delay(200)
            assertEquals(COLOUR, typed.text)
            assertEquals(COLOUR, inElement(), "the page's element holds what the field shows")
            refuses = false
            put("y")
            delay(200)
            assertEquals(COLOUR + "y", typed.text)
        }
    }

    @Test
    fun theKeyboardAskedForAsAValueIsTypedOverLeavesTheFieldWorking(): TestResult {
        typed = TextFieldValue(COLOUR, TextRange(0, COLOUR.length))
        return inAField {
            put("x")
            // As a press in the field does, before the letter is read.
            checkNotNull(keyboard).show()
            delay(200)
            put("y")
            delay(200)
            assertEquals("xy", typed.text)
        }
    }

    @Test
    fun altWithACharacterIsHeardWhileTextIsTyped(): TestResult {
        typed = TextFieldValue("a", TextRange(1))
        return inAField {
            assertTrue(alt("1", "Digit1"), "the browser's own use of a key that is taken")
            assertTrue(alt("j", "KeyJ"))
            assertTrue(alt("+", "Equal"))
            takes = false
            assertFalse(alt("k", "KeyK"), "the browser's own use of a key nothing takes")
            delay(200)
            assertEquals(listOf(Key.One, Key.J, Key.Equals, Key.K).map { "$it after a" }, said)
            assertEquals("a", typed.text, "nothing of it is typed")
        }
    }

    @Test
    fun altWithACharacterComesAfterWhatWasTypedBefore() = inAField {
        put("x")
        alt("j", "KeyJ")
        delay(200)
        assertEquals("x", typed.text)
        assertEquals(1, said.size)
        delay(200)
        put("y")
        delay(200)
        assertEquals("xy", typed.text)
    }

    @Test
    fun whatTypesWithAltStaysTyped() = inAField {
        assertFalse(alt("@", "KeyQ", altGraph = true), "AltGr")
        onPlatform("MacIntel") { assertFalse(alt("∆", "KeyJ"), "Option on a Mac") }
        onPlatform("Win32") { assertFalse(alt("1", "Numpad1"), "a character by its number on Windows") }
        delay(200)
        assertEquals(emptyList(), said)
        assertEquals("", typed.text)
    }

    private companion object {
        const val COLOUR = "#FF0000"
    }
}

/**
 * Runs [then] in each of the next [times] frames, once Compose has read what came before and not yet written it back: where
 * keys come while a frame is slow.
 */
private suspend fun inEachFrame(times: Int, then: (Int) -> Unit) {
    val done = CompletableDeferred<Unit>()
    fun next(at: Int) {
        window.requestAnimationFrame {
            then(at)
            if (at + 1 < times) next(at + 1) else done.complete(Unit)
        }
    }
    next(0)
    done.await()
}

/** What the element Compose types into holds, or null where none has the page's keyboard. */
private fun inElement(): String? = js(
    """{
    let at = document.activeElement;
    while (at && at.shadowRoot && at.shadowRoot.activeElement) at = at.shadowRoot.activeElement;
    return at && at.isContentEditable ? at.textContent : null;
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
    const where = new StaticRange(caret.getRangeAt(0));
    const typed = new InputEvent('beforeinput', { data: letter, inputType: 'insertText', bubbles: true, composed: true, cancelable: true });
    Object.defineProperty(typed, 'getTargetRanges', { value: () => [where] });
    at.dispatchEvent(typed);
    document.execCommand('insertText', false, letter);
}""",
)

private fun shift(): Unit = js(
    """{
    let at = document.activeElement;
    while (at.shadowRoot && at.shadowRoot.activeElement) at = at.shadowRoot.activeElement;
    at.dispatchEvent(new KeyboardEvent('keyup', { key: 'Shift', code: 'ShiftLeft', keyCode: 16, bubbles: true, composed: true }));
}""",
)

/** Alt with [key], pressed as the browser tells of it. Whether the page kept it from the browser. */
private fun alt(key: String, code: String, altGraph: Boolean = false): Boolean = js(
    """{
    let at = document.activeElement;
    while (at.shadowRoot && at.shadowRoot.activeElement) at = at.shadowRoot.activeElement;
    const pressed = new KeyboardEvent('keydown', {
        key: key, code: code, altKey: true, modifierAltGraph: altGraph, bubbles: true, composed: true, cancelable: true,
    });
    return !at.dispatchEvent(pressed);
}""",
)

/** Runs [then] in a page that says it is on [platform]. */
private inline fun onPlatform(platform: String, then: () -> Unit) {
    sayPlatform(platform)
    try {
        then()
    } finally {
        sayPlatform(null)
    }
}

private fun sayPlatform(platform: String?): Unit = js(
    "{ if (platform === null) delete navigator.platform; else Object.defineProperty(navigator, 'platform', { value: platform, configurable: true }); }",
)
