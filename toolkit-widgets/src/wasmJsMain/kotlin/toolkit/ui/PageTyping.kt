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
import org.w3c.dom.events.Event

/**
 * Keeps letters typed fast in [content]'s text fields in the order they were typed, where frames are slow.
 *
 * Compose types into a hidden element of the page: the browser puts each letter in it at once, and Compose reads from it,
 * a frame later, where the letter went. After each change Compose writes its own text back into the element. Where more
 * was typed meanwhile, that text is older than the element's: the letters not read yet were wiped from it, its caret went
 * back before them, and what was typed next landed there (`settings.json` became `settisonngs.j`). So a field's text is
 * written back only once everything typed is read ([Unread]); until then the element is ahead, and right.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TypedInOrder(content: @Composable () -> Unit) {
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
    InterceptPlatformTextInput(interceptor, content)
}

/** [request] whose text stands still while the page has input that is [unread]. */
@OptIn(ExperimentalComposeUiApi::class)
private class WrittenOnceRead(private val request: PlatformTextInputMethodRequest, private val unread: Unread) : PlatformTextInputMethodRequest by request {
    private var written: TextFieldValue? = null

    override val value: () -> TextFieldValue = { written.takeIf { unread.any } ?: request.value().also { written = it } }
}

/** Whether the page has input that Compose has not read yet: it reads all there is at the start of the next frame. */
private class Unread {
    var any by mutableStateOf(false)
        private set
    private var latest = 0

    /** Listens to the page until the answer is called. */
    fun listen(): () -> Unit {
        val heard: (Event) -> Unit = { came() }
        for (kind in READ_LATER) window.addEventListener(kind, heard, true)
        return { for (kind in READ_LATER) window.removeEventListener(kind, heard, true) }
    }

    private fun came() {
        val mine = ++latest
        any = true
        // Heard before Compose hears it, this frame's callback runs before the one Compose reads in: so once the frame is done.
        window.requestAnimationFrame { window.setTimeout({ if (mine == latest) any = false; null }, 0) }
    }

    private companion object {
        /** What Compose's text input puts off to the next frame (its DomInputStrategy). */
        val READ_LATER = listOf("keydown", "keyup", "beforeinput", "compositionend")
    }
}
