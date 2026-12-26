@file:OptIn(ExperimentalWasmJsInterop::class)

package toolkit.web

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLIFrameElement
import org.w3c.dom.MessageEvent
import org.w3c.dom.ShadowRoot
import org.w3c.dom.events.Event
import kotlin.random.Random

/**
 * The browser's frames a view's page is shown in, under the [canvas] the interface is drawn on: the view leaves its place
 * there empty, so the page is seen through it, and what the interface draws over the view is over the page, whatever it is.
 *
 * **What the page reaches.** Its frame is sandboxed with scripts alone, so it has an origin of its own: no file, storage or
 * element of the program's, no window, dialog, form or download. Its script ([PAGE_SCRIPT]) tells the program things, and
 * the page could say them too: they are the pointer's place, which is kept to the view, a press and Escape, which move the
 * keyboard alone, and a link, which is heard only within a moment of the person doing something in the page.
 *
 * **The pointer.** The canvas lies over the page and is given the pointer. As the interface finds it over the view, with
 * nothing of its own between ([reached]), the canvas lets it through to the frame, whose own it is then, wheel, shape and
 * all. While it is, the interface is asked every so often whether the view is still what is under it ([ask]): where a menu
 * opened there, the canvas has it back.
 *
 * **A new text** is a new frame, under the one shown until it is drawn and scrolled as that one was, so that typing
 * neither flashes nor jumps.
 */
internal class PageFrames(private val canvas: HTMLCanvasElement, private val onLink: (String) -> Unit) {
    private class Frame(val element: HTMLIFrameElement, val token: String) {
        val stands = CompletableDeferred<Unit>()
        var stoodAt = Double.NaN
        var gone = false
        var x = 0.0
        var y = 0.0
    }

    /** Whether a page shows: its place on the canvas is left empty from then on. */
    var standing by mutableStateOf(false)
        private set

    /** Counted up as the page left for another address, whose place it is not: it is to be shown again. */
    var left by mutableStateOf(0)
        private set

    /** Whether the page leaves as soon as it is shown: none shows until its text changes or the person asks ([again]). */
    var leaves by mutableStateOf(false)
        private set

    private val root = canvas.getRootNode() as ShadowRoot

    /** The element the canvas is in, whose being hit the canvas takes from it. */
    private val host = root.host as HTMLElement
    private val layer = document.createElement("div") as HTMLElement

    private var shown: Frame? = null
    private var coming: Frame? = null

    /** What of the program's had the keyboard last: the canvas, or the field Compose types in. */
    private var typedIn: HTMLElement = canvas

    private val focused: (Event) -> Unit = { event -> (event.target as? HTMLElement)?.let { typedIn = it } }
    private val message: (Event) -> Unit = { event -> hear(event as MessageEvent) }

    /** The frame took the keyboard: a page may, as it opens, though the person types beside it. */
    private val blurred: (Event) -> Unit = {
        if (hasKeyboard() && now() - pressedAt > PRESSED) {
            if (!through) giveBack() else window.setTimeout({ if (hasKeyboard() && now() - pressedAt > PRESSED) giveBack(); null }, PRESS_HEARD)
        }
    }

    fun open() {
        layer.style.cssText = "position:absolute;overflow:hidden;display:none"
        host.parentNode!!.insertBefore(layer, host)
        root.addEventListener("focusin", focused)
        window.addEventListener("message", message)
        window.addEventListener("blur", blurred)
    }

    fun close() {
        val typing = hasKeyboard()
        through(false)
        root.removeEventListener("focusin", focused)
        window.removeEventListener("message", message)
        window.removeEventListener("blur", blurred)
        layer.remove()
        if (typing) giveBack()
    }

    // The page.

    /** Shows the page whose text [page] makes around the script to run first in it; [file] is its address. Until it stands. */
    suspend fun show(address: String, page: suspend (String) -> String) {
        val token = Random.nextLong().toULong().toString(36) + Random.nextLong().toULong().toString(36)
        val before = shown
        // Its scripts may scroll it from the first; where it goes is where the page shown is by now.
        val (x, y) = if (before != null) before.x to before.y else last?.takeIf { it.address == address }.let { (it?.x ?: 0.0) to (it?.y ?: 0.0) }
        val text = page("($PAGE_SCRIPT)({token:\"$token\",address:${quoted(address)},x:$x,y:$y})")
        val frame = Frame(framed(text), token).also { it.x = x; it.y = y }
        try {
            coming = frame
            layer.insertBefore(frame.element, layer.firstChild)
            placeFrames()
            withTimeoutOrNull(STANDS_WITHIN) { frame.stands.await() }
        } catch (gone: Throwable) {
            frame.element.remove()
            throw gone
        } finally {
            coming = null
        }
        if (frame.gone) return stop(frame)
        val typing = before != null && document.activeElement === before.element
        frame.stoodAt = now()
        shown = frame
        this.address = address
        held = false
        standing = true
        if (typing) {
            pressedAt = now()
            frame.element.focus()
        }
        before?.element?.remove()
    }

    /** Shows no page, as [frame]'s leaves at once. */
    private fun stop(frame: Frame) {
        val typing = hasKeyboard()
        through(false)
        for (each in listOfNotNull(shown, frame)) each.element.remove()
        shown = null
        standing = false
        leaves = true
        if (typing) giveBack()
    }

    /** Has the page shown again, though it left at once before. */
    fun again() {
        leaves = false
    }

    private var address = ""

    private fun hear(event: MessageEvent) {
        val frame = listOfNotNull(shown, coming).firstOrNull { sentBy(it.element, event) && said(event, it.token) != null } ?: return
        val said = said(event, frame.token)!!
        when (kindOf(said)) {
            "stands" -> frame.stands.complete(Unit)
            "scrolled" -> {
                frame.x = number(said, 2)
                frame.y = number(said, 3)
                if (frame === shown) last = Scrolled(address, frame.x, frame.y)
            }
            "gone" -> when {
                frame !== shown -> {
                    frame.gone = true
                    frame.stands.complete(Unit)
                }
                now() - frame.stoodAt < LEAVES_AT_ONCE -> stop(frame)
                else -> left++
            }
            "pointer" -> if (frame === shown) {
                val at = frame.element.getBoundingClientRect()
                val over = layer.getBoundingClientRect()
                pointerX = (at.left + number(said, 2) * zoom).coerceIn(over.left, maxOf(over.left, over.right - 1))
                pointerY = (at.top + number(said, 3) * zoom).coerceIn(over.top, maxOf(over.top, over.bottom - 1))
                held = number(said, 4) != 0.0
                ask()
            }
            "pressed" -> if (through) pressedAt = now()
            "escape" -> if (hasKeyboard()) giveBack()
            "link" -> if (acted() && (hasKeyboard() || now() - pressedAt < PRESSED) && now() - followedAt > ONE_LINK) {
                val link = text(said, 2)
                if (link.length <= LONGEST_LINK && NOT_FOLLOWED.none { link.startsWith(it, ignoreCase = true) }) {
                    followedAt = now()
                    onLink(link)
                }
            }
        }
    }

    private var followedAt = Double.NEGATIVE_INFINITY

    // Its place.

    private var whole = Rect.Zero
    private var scale = 1.0

    /** How large the page is drawn: the interface's size, over the browser's own zoom, which the frame has already. */
    private var zoom = 1.0

    /** Puts the page where the view is: at [whole] on the canvas, seen within [seen], its pixels [density] of the canvas's each. */
    fun place(whole: Rect, seen: Rect, density: Float) {
        scale = if (canvas.clientWidth == 0) 1.0 else canvas.width.toDouble() / canvas.clientWidth
        zoom = density / scale
        this.whole = whole
        this.seen = seen
        val hidden = seen.width <= 0 || seen.height <= 0
        layer.style.display = if (hidden) "none" else "block"
        if (hidden) return through(false)
        layer.style.left = "${seen.left / scale}px"
        layer.style.top = "${seen.top / scale}px"
        layer.style.width = "${seen.width / scale}px"
        layer.style.height = "${seen.height / scale}px"
        placeFrames()
    }

    private var seen = Rect.Zero

    private fun placeFrames() {
        for (frame in listOfNotNull(shown, coming)) frame.element.style.apply {
            left = "${(whole.left - seen.left) / scale}px"
            top = "${(whole.top - seen.top) / scale}px"
            width = "${whole.width / scale / zoom}px"
            height = "${whole.height / scale / zoom}px"
            transform = "scale($zoom)"
        }
    }

    // The pointer.

    /** Whether the canvas lets the pointer through to the page. */
    private var through = false
    private var asking = false
    private var found = false
    private var timer = 0
    private var pointerX = 0.0
    private var pointerY = 0.0
    private var nudge = NUDGE

    /** Whether the page has a button held: the frame has the pointer to its end, wherever it goes. */
    private var held = false

    /** The interface finds the pointer over the view, at [at] in it, no button held: nothing of its own is between. */
    fun reached(at: Offset) {
        if (asking) {
            found = true
            return
        }
        val over = canvas.getBoundingClientRect()
        pointerX = over.left + (whole.left + at.x) / scale
        pointerY = over.top + (whole.top + at.y) / scale
        if (standing) through(true)
    }

    private fun through(on: Boolean) {
        if (on == through) return
        through = on
        held = false
        host.style.setProperty("pointer-events", if (on) "none" else "")
        if (on) timer = window.setInterval({ ask(); null }, ASKED_EVERY) else window.clearInterval(timer)
    }

    /** The pointer went from the frame to something else of the page's: the interface has it from there. */
    private fun pointerLeft() {
        if (!through) return
        through(false)
        tellCanvas(canvas, "pointerleave", pointerX, pointerY)
    }

    /** Asks the interface what is under the pointer, by a move there it can't tell from the person's; it takes no notice of one that goes nowhere. */
    private fun ask() {
        if (!through || held || asking) return
        asking = true
        found = false
        nudge = -nudge
        try {
            tellCanvas(canvas, "pointermove", pointerX + nudge, pointerY)
        } finally {
            asking = false
        }
        if (!found) through(false)
    }

    /** A finger's tap, or a press of the mouse before it moved, at [at] in the view, which reached the canvas: done in the page. */
    fun tap(at: Offset) {
        val frame = shown ?: return
        pressedAt = now()
        frame.element.focus()
        tell(frame, "tap", at, Offset.Zero)
    }

    /** A finger at [at] in the view dragged by [by]: the page scrolls. */
    fun pan(at: Offset, by: Offset) {
        shown?.let { tell(it, "pan", at, by) }
    }

    private fun tell(frame: Frame, kind: String, at: Offset, by: Offset) {
        val size = scale * zoom
        tellPage(frame.element, kind, at.x / size, at.y / size, -by.x / size, -by.y / size)
    }

    // The keyboard.

    private var pressedAt = Double.NEGATIVE_INFINITY

    private fun hasKeyboard(): Boolean = document.activeElement.let { at -> at != null && (at === shown?.element || at === coming?.element) }

    private fun giveBack() = (if (typedIn.isConnected) typedIn else canvas).let { focusStill(it) }

    private fun framed(text: String): HTMLIFrameElement = (document.createElement("iframe") as HTMLIFrameElement).apply {
        setAttribute("sandbox", "allow-scripts")
        setAttribute("tabindex", "-1")
        style.cssText = "position:absolute;border:0;background:white;transform-origin:0 0"
        addEventListener("mouseleave", { pointerLeft() })
        srcdoc = text
    }

    private class Scrolled(val address: String, val x: Double, val y: Double)

    private companion object {
        /** Where the page shown last was scrolled to: going from a page's preview to its source and back shows it as it was. */
        var last: Scrolled? = null

        /** The longest a page that waits on something slow, as a script from the web, is waited for before it shows. */
        const val STANDS_WITHIN = 1500L

        /** A page gone within this many milliseconds of standing goes whenever it is shown. */
        const val LEAVES_AT_ONCE = 2000

        const val ASKED_EVERY = 150
        const val NUDGE = 0.25

        /** How long after a press in the page its frame may take the keyboard, and how long the word of the press may take, in milliseconds. */
        const val PRESSED = 1000
        const val PRESS_HEARD = 100

        const val ONE_LINK = 300
        const val LONGEST_LINK = 8192

        /** Addresses that hold a page or a script of the page's own making, which would run wherever a program opened them. */
        val NOT_FOLLOWED = listOf("javascript:", "data:", "blob:", "vbscript:")
    }
}

private fun now(): Double = js("performance.now()")

private fun quoted(text: String): String = js("JSON.stringify(text).replaceAll('<', '\\\\u003c')")

/** Whether [event] was sent by the page in [frame], or by one that has gone since, whom the browser names no more. */
private fun sentBy(frame: HTMLIFrameElement, event: MessageEvent): Boolean = js("event.source === null || event.source === frame.contentWindow")

/** What [event] says, where it comes of a sandboxed frame's own origin and carries [token]. */
private fun said(event: MessageEvent, token: String): JsAny? =
    js("event.origin === 'null' && Array.isArray(event.data) && event.data[0] === token ? event.data : null")

private fun kindOf(said: JsAny): String = js("String(said[1])")

private fun number(said: JsAny, at: Int): Double = js("Number.isFinite(said[at]) ? said[at] : 0")

private fun text(said: JsAny, at: Int): String = js("typeof said[at] === 'string' ? said[at] : ''")

/** Whether the person pressed something a moment ago, in this page or a frame of it. */
private fun acted(): Boolean = js("!navigator.userActivation || navigator.userActivation.isActive")

private fun focusStill(element: HTMLElement): Unit = js("element.focus({ preventScroll: true })")

private fun tellCanvas(canvas: HTMLCanvasElement, kind: String, x: Double, y: Double): Unit =
    js("{ canvas.dispatchEvent(new PointerEvent(kind, { clientX: x, clientY: y, pointerType: 'mouse', pointerId: 1, isPrimary: true })); }")

private fun tellPage(frame: HTMLIFrameElement, kind: String, x: Double, y: Double, across: Double, down: Double): Unit =
    js("{ frame.contentWindow.postMessage([kind, x, y, across, down], '*'); }")
