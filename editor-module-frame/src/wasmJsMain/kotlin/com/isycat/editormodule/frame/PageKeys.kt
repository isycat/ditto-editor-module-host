// Compose makes its key events of the browser's for itself alone. Were it gone, this would not compile.
@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package com.isycat.editormodule.frame

import androidx.compose.ui.input.key.toComposeEvent
import com.isycat.editormodule.host.InputRouter
import kotlinx.browser.window
import org.w3c.dom.events.Event
import org.w3c.dom.events.KeyboardEvent

/**
 * Gives [router] each key of the page from the browser itself ([InputRouter.tapped]), before Compose: while text is typed,
 * Compose tells of a key a frame after its press and never of its letting go, and keeps no key from the browser, whose menu
 * a lone Alt opens. A taken key goes no further. The page's losing the keyboard ends a held one. A guest in another program's
 * window hears those pressed [within] its own element alone.
 */
internal class PageKeys(private val router: InputRouter, private val within: org.w3c.dom.HTMLElement? = null) {
    private val key: (Event) -> Unit = { event ->
        if (event is KeyboardEvent && !typesOutsideCompose(event) && (within == null || pressedIn(event, within)) && router.tapped(event.toComposeEvent(), event.timeStamp.toDouble().toLong())) {
            event.preventDefault()
            event.stopImmediatePropagation()
        }
    }

    private val left: (Event) -> Unit = { router.keyboardLeft() }

    /** Listens until what it returns is called. */
    fun listen(): () -> Unit {
        router.toldBySystem = true
        window.addEventListener("keydown", key, true)
        window.addEventListener("keyup", key, true)
        window.addEventListener("blur", left)
        return {
            window.removeEventListener("keydown", key, true)
            window.removeEventListener("keyup", key, true)
            window.removeEventListener("blur", left)
            router.toldBySystem = false
        }
    }
}

private fun pressedIn(event: KeyboardEvent, element: org.w3c.dom.HTMLElement): Boolean = js("event.composedPath().includes(element)")

/** Whether the key goes to a field of the page's own, beside the editor: Compose's stand in a shadow tree. */
private fun typesOutsideCompose(event: KeyboardEvent): Boolean =
    js("(() => { const at = event.composedPath()[0]; return at instanceof Element && at.getRootNode() === document && (at.isContentEditable || at.matches('input, textarea, select')); })()")
