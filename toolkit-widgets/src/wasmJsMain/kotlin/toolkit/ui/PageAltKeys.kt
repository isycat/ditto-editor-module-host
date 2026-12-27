// Compose keeps its window's scene and its making of key events to itself. Were they gone, this would not compile.
@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class, androidx.compose.ui.InternalComposeUiApi::class)

package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.input.key.InternalKeyEvent
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.toComposeEvent
import androidx.compose.ui.scene.ComposeScene
import androidx.compose.ui.scene.LocalComposeScene
import androidx.compose.ui.window.LocalComposeWindow
import kotlinx.browser.document
import kotlinx.browser.window
import org.w3c.dom.Node
import org.w3c.dom.events.Event
import org.w3c.dom.events.KeyboardEvent

/**
 * Tells the interface of Alt with a letter, digit or sign while text is typed, as while none is. Compose for web takes
 * every key of one character without Ctrl or Cmd as typed, tells nothing of it and waits for the browser to put it into
 * the element it types into (its NativeInputEventsProcessor); with Alt no browser on Linux or Windows does, so the key was lost.
 */
@Composable
internal fun AltKeysHeard() {
    val scene = LocalComposeScene.current ?: return
    val canvas = LocalComposeWindow.current?.htmlCanvas ?: return
    DisposableEffect(scene, canvas) {
        val stop = AltKeys(scene, canvas).listen()
        onDispose { stop() }
    }
}

private class AltKeys(private val scene: ComposeScene, private val canvas: Node) {
    /** Whether Compose has input it reads only at the start of the next frame. */
    private var unread = false

    /** Listens to the page until the answer is called. */
    fun listen(): () -> Unit {
        val heard: (Event) -> Unit = { came(it) }
        // The document's hearing comes after all of the window's, whichever began first: a program that hears keys there
        // (the frame's lone modifiers) has the key before what it does here, and may take it.
        for (kind in KINDS) document.addEventListener(kind, heard, true)
        return { for (kind in KINDS) document.removeEventListener(kind, heard, true) }
    }

    private fun came(event: Event) {
        if (!typedBeside(event, canvas)) return
        when {
            event is KeyboardEvent && altWithCharacter(event) -> if (event !== latest) {
                latest = event
                tell(event)
            }
            // Alt repeats while it is held.
            event is KeyboardEvent && isModifier(event) -> Unit
            !unread -> {
                unread = true
                window.requestAnimationFrame { unread = false }
            }
        }
    }

    private fun tell(event: KeyboardEvent) {
        val key = event.untyped()
        if (unread) {
            // What was typed before it goes first: Compose asked for this frame before this does. The browser can't wait
            // to hear whether the key was taken.
            event.preventDefault()
            window.requestAnimationFrame { scene.sendKeyEvent(key) }
        } else if (scene.sendKeyEvent(key)) {
            event.preventDefault()
        }
    }

    private companion object {
        val KINDS = listOf("keydown", "beforeinput", "compositionend")

        /** The key told of last: more than one theme in a window hears each. */
        var latest: KeyboardEvent? = null
    }
}

/** The key without the browser's own event, by which Compose's text fields would type its character. */
private fun KeyboardEvent.untyped(): KeyEvent = KeyEvent((toComposeEvent().nativeKeyEvent as InternalKeyEvent).copy(nativeEvent = null))

/** Whether [event] goes to the hidden element that Compose types into beside [canvas], and not to another editor's in the page. */
private fun typedBeside(event: Event, canvas: Node): Boolean = js(
    """{
    const at = event.composedPath()[0];
    return !!at && !!at.classList && at.classList.contains('compose-backing-field') && at.getRootNode() === canvas.getRootNode();
}""",
)

private fun isModifier(event: KeyboardEvent): Boolean = js("['Alt', 'Shift', 'Control', 'Meta', 'AltGraph'].includes(event.key)")

/**
 * Whether [event] is Alt held with a key of one character where that types nothing: not Option of a Mac, an iPhone or an
 * iPad, nor Alt of an Android keyboard, nor AltGr, which Windows also reports as Ctrl and Alt. In Windows Alt with the
 * number pad's digits types a character by its number.
 */
private fun altWithCharacter(event: KeyboardEvent): Boolean = js(
    """{
    if (event.type !== 'keydown' || !event.altKey || event.ctrlKey || event.metaKey || event.isComposing) return false;
    if (event.key.charAt(0) !== event.key || event.getModifierState('AltGraph')) return false;
    if (/^(Mac|iP)/.test(navigator.platform) || /Android/.test(navigator.userAgent)) return false;
    return !(navigator.platform.startsWith('Win') && /^Numpad[0-9]$/.test(event.code));
}""",
)
