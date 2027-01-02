// The canvas a composition is drawn on, and its key events of the browser's, are Compose's alone. Were they gone, this would not compile.
@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.toComposeEvent
import androidx.compose.ui.window.LocalComposeWindow
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLElement
import org.w3c.dom.events.Event
import org.w3c.dom.events.KeyboardEvent
import toolkit.appshell.keys.chordOf

/**
 * [element] of the page as an embedded editor's view, over the canvas the program is drawn on: what a module draws and
 * hears itself. A document makes it once, shows it by [EmbeddedElement] and closes it with itself. The page is given the
 * element as it first shows; from then on it is only moved and hidden, so what it holds stays.
 */
class ElementSurface(val element: HTMLElement) : EditorSurface, AutoCloseable {
    /** The canvas of the program that shows it, whose pixels its place is told in. */
    internal var canvas: HTMLCanvasElement? = null
    private var focusPending = false

    override fun place(bounds: EditorBounds?) {
        val canvas = canvas
        if (bounds == null || canvas == null) return hide()
        val scale = if (canvas.clientWidth == 0) 1.0 else canvas.width.toDouble() / canvas.clientWidth
        val over = canvas.getBoundingClientRect()
        element.style.apply {
            position = "fixed"
            boxSizing = "border-box"
            margin = "0"
            left = "${over.left + bounds.x / scale}px"
            top = "${over.top + bounds.y / scale}px"
            width = "${bounds.width / scale}px"
            height = "${bounds.height / scale}px"
            // Over the canvas also where that is over a guest's view ([PageGuest]).
            zIndex = "1"
            visibility = "visible"
        }
        // Beside the element whose shadow tree the canvas is in, and after it, so over it.
        if (!element.isConnected) shownWith(canvas).let { it.parentNode!!.insertBefore(element, it.nextSibling) }
        if (focusPending) focus()
    }

    /** Hidden, it has no keyboard: the program has it, but where something else took it already, as the field of what opened over it. */
    private fun hide() {
        focusPending = false
        if (!element.isConnected || element.style.visibility == "hidden") return
        val typedIn = hasKeyboard(element)
        element.style.visibility = "hidden"
        if (typedIn) canvas?.let(::focusStill)
    }

    /** Gives [element] the keyboard, once it shows: what its document's `takeKeyboard` does. */
    fun focus() {
        focusPending = !element.isConnected || element.style.visibility == "hidden"
        if (!focusPending) focusStill(element)
    }

    /** Takes [element] out of the page. */
    override fun close() {
        hide()
        element.remove()
    }
}

/**
 * Shows [surface]'s element in this place, as [EmbeddedEditor] places any editor: in its tab alone, and hidden while a
 * menu, a dialog or a popup is over it. A key pressed in it that it does not take (its event's default not prevented) is
 * the program's ([LocalEmbeddedKeyHandler]). An element with a page of its own in it (an iframe) keeps its keys.
 */
@Composable
fun EmbeddedElement(surface: ElementSurface, modifier: Modifier = Modifier) {
    // Null where the program is drawn on no page, as in a test of its own: then nothing shows.
    surface.canvas = LocalComposeWindow.current?.htmlCanvas
    val program = rememberUpdatedState(LocalEmbeddedKeyHandler.current)
    DisposableEffect(surface) {
        val pressed: (Event) -> Unit = { event ->
            if (event is KeyboardEvent && !event.defaultPrevented && !event.isComposing) {
                val chord = chordOf(event.toComposeEvent())
                if (chord != null && program.value.pressed(chord, preview = false)) {
                    // Else the browser does what the key is for in its own window too.
                    event.preventDefault()
                    event.stopPropagation()
                }
            }
        }
        surface.element.addEventListener("keydown", pressed)
        onDispose { surface.element.removeEventListener("keydown", pressed) }
    }
    EmbeddedEditor(surface, modifier)
}

/** The element of the page that [canvas] is drawn in: its shadow tree's, where it is in one. */
private fun shownWith(canvas: HTMLCanvasElement): HTMLElement = js("canvas.getRootNode() instanceof ShadowRoot ? canvas.getRootNode().host : canvas")

private fun hasKeyboard(element: HTMLElement): Boolean = js("element.contains(document.activeElement)")

private fun focusStill(element: HTMLElement): Unit = js("element.focus({ preventScroll: true })")
