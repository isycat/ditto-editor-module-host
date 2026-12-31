@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputSession
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.browser.window
import org.w3c.dom.HTMLElement
import org.w3c.dom.events.Event

/**
 * Compose types into a hidden element of the page: the browser puts each letter in it at once, and Compose reads from it,
 * a frame later, where the letter went. After each change Compose writes its own text and caret back into the element, as
 * if the element held what it wrote there last. Two things went wrong with that:
 * - Where more was typed meanwhile, that text is older than the element's: the letters not read yet were wiped from it, its
 *   caret went back before them, and what was typed next landed there (`settings.json` became `settisonngs.j`). So a
 *   field's text is written back only once everything typed is read and shown ([Unread]); until then the element is ahead,
 *   and right.
 * - Where the text is again what Compose wrote last, as after a letter typed and taken back by Escape, Compose writes the
 *   caret alone, into an element that holds something else: past its end the browser refuses, which ended every text field
 *   and the editor with it. So the element is first given that text again ([Unread.holds]).
 * A press in the field makes Compose put its last caret back at once, whatever is unread: that one is kept within the
 * element's text ([keepCaretsWithin]), and the press then moves it anyway.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal actual fun TypedInOrder(content: @Composable () -> Unit) {
    val unread = remember { Unread() }
    DisposableEffect(unread) {
        val stop = unread.listen()
        onDispose { stop() }
    }
    val interceptor = remember(unread) {
        object : PlatformTextInputInterceptor {
            override suspend fun interceptStartInputMethod(request: PlatformTextInputMethodRequest, nextHandler: PlatformTextInputSession): Nothing =
                nextHandler.startInputMethod(WrittenOnceRead(request, unread))
        }
    }
    AltKeysHeard()
    InterceptPlatformTextInput(interceptor, content)
}

/** [request] whose text stands still while the page has input that is [unread]. */
@OptIn(ExperimentalComposeUiApi::class)
private class WrittenOnceRead(private val request: PlatformTextInputMethodRequest, private val unread: Unread) : PlatformTextInputMethodRequest by request {
    private var written: TextFieldValue? = null

    // Compose writes a new one as soon as it has it, before any other input comes.
    override val value: () -> TextFieldValue = {
        val before = written
        if (before != null && unread.any) before else request.value().also {
            if (it.text == before?.text) unread.holds(it)
            written = it
        }
    }
}

/**
 * Whether the page has input that Compose has not read and shown yet. It reads all there is at the start of the next frame,
 * and until the frame after that is drawn a field may still say the text it had before.
 */
private class Unread {
    var any by mutableStateOf(false)
        private set
    private var latest = 0
    private var composing = false

    /** The element typed into last, as long as something else has it: a closed document's would keep the whole document. */
    private var element: WeakRef? = null

    /** Listens to the page until the answer is called. */
    fun listen(): () -> Unit {
        keepCaretsWithin()
        val heard: (Event) -> Unit = { came(it) }
        val kinds = READ_LATER + "compositionstart"
        for (kind in kinds) window.addEventListener(kind, heard, true)
        return { for (kind in kinds) window.removeEventListener(kind, heard, true) }
    }

    private fun came(event: Event) {
        element = WeakRef(typedInto(event) ?: return)
        if (event.type == "compositionstart") composing = true
        if (event.type == "compositionend") composing = false
        val mine = ++latest
        any = true
        // Heard before Compose hears it, this frame's callback runs before the one Compose reads in: so once the frame is done.
        window.requestAnimationFrame { window.requestAnimationFrame { window.setTimeout({ if (mine == latest) any = false; null }, 0) } }
    }

    /** Gives the element typed into the text and caret of [value], where it holds another text. */
    fun holds(value: TextFieldValue) {
        val element = element?.deref()?.takeIf { it.isConnected && !composing && it.textContent != value.text } ?: return
        element.textContent = value.text
        putCaret(element, value.selection.min, value.selection.max)
    }

    private companion object {
        /** What Compose's text input puts off to the next frame (its DomInputStrategy). */
        val READ_LATER = listOf("keydown", "keyup", "beforeinput", "compositionend")
    }
}

/** The page's own reference that keeps nothing alive. */
private external class WeakRef(target: HTMLElement) : JsAny {
    fun deref(): HTMLElement?
}

/** The hidden element Compose types into, where [event] is its own. */
private fun typedInto(event: Event): HTMLElement? = js(
    """{
    const at = event.composedPath()[0];
    return at && at.classList && at.classList.contains('compose-backing-field') ? at : null;
}""",
)

private fun putCaret(element: HTMLElement, from: Int, to: Int): Unit = js(
    """{
    const text = element.firstChild;
    if (text) window.getSelection().setBaseAndExtent(text, from, text, to); else window.getSelection().setBaseAndExtent(element, 0, element, 0);
}""",
)

/** From now on a caret put past the end of the text of an element Compose types into stands at its end, where the browser would throw. */
private fun keepCaretsWithin(): Unit = js(
    """{
    const selection = window.getSelection();
    if (Object.hasOwn(selection, 'setBaseAndExtent')) return;
    const typedInto = (node) => node && node.nodeType === 3 && node.parentElement && node.parentElement.classList.contains('compose-backing-field');
    selection.setBaseAndExtent = function (from, start, to, end) {
        if (typedInto(from)) start = Math.min(start, from.length);
        if (typedInto(to)) end = Math.min(end, to.length);
        return Selection.prototype.setBaseAndExtent.call(this, from, start, to, end);
    };
}""",
)
