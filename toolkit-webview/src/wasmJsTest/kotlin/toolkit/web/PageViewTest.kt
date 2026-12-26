@file:OptIn(ExperimentalWasmJsInterop::class, ExperimentalComposeUiApi::class)

package toolkit.web

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLIFrameElement
import org.w3c.dom.MessageEvent
import org.w3c.dom.events.Event
import toolkit.files.FilePath
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A page shown as a program shows it: in a frame of the browser's, under the canvas its interface is drawn on. */
class PageViewTest {
    private val place = (document.createElement("div") as HTMLElement).also {
        it.style.cssText = "position:fixed;left:0;top:0;width:500px;height:400px"
        document.body!!.appendChild(it)
    }
    private var text by mutableStateOf("")
    private var shows by mutableStateOf(true)
    private val links = ArrayList<String>()

    /** What the pages themselves told, as any page may. */
    private val told = ArrayList<String>()
    private val hears: (Event) -> Unit = { event -> textOf(event as MessageEvent)?.let(told::add) }

    private fun show(page: String) {
        text = page
        window.addEventListener("message", hears)
        ComposeViewport(place) {
            Box(Modifier.size(300.dp, 200.dp).clipToBounds()) {
                if (shows) Box(Modifier.offset(100.dp, 50.dp)) { WebView(FilePath.of("/page-view/page.html"), text, Modifier.size(250.dp, 120.dp)) { links += it } }
            }
        }
    }

    @AfterTest
    fun away() {
        window.removeEventListener("message", hears)
        place.remove()
    }

    private fun frames(): List<HTMLIFrameElement> = place.querySelectorAll("iframe").let { all -> (0 until all.length).map { all.item(it) as HTMLIFrameElement } }

    private suspend fun until(what: String, holds: () -> Boolean) = withContext(Dispatchers.Default) {
        repeat(60) {
            if (holds()) return@withContext
            delay(25)
        }
        throw AssertionError("$what: never; told $told, ${frames().size} frames")
    }

    @Test
    fun aPageStandsInItsPlaceAndReachesNothing() = runTest {
        show("<script>let reached; try { reached = parent.document.title } catch (e) { reached = e.name } parent.postMessage('reached ' + reached, '*')</script>")
        until("the page runs") { told.isNotEmpty() }
        assertEquals("reached SecurityError", told.single())
        val frame = frames().single()
        assertEquals("allow-scripts", frame.getAttribute("sandbox"))
        val whole = frame.getBoundingClientRect()
        assertEquals(listOf(100.0, 50.0, 250.0, 120.0), listOf(whole.left, whole.top, whole.width, whole.height))
        // The view goes past the box it is in, which clips it.
        val layer = frame.parentElement as HTMLElement
        assertEquals(200.0, layer.getBoundingClientRect().width)
        assertTrue(comesBefore(layer, layer.nextElementSibling as HTMLElement), "the page is under the canvas")
        shows = false
        until("the page goes") { frames().isEmpty() }
    }

    @Test
    fun aNewTextStandsWhereThePageWasScrolledTo() = runTest {
        val tall = "<body style='height:3000px'><script>addEventListener('scroll', () => parent.postMessage(NAME + scrollY, '*'))"
        show("<script>const NAME = 'first '</script>$tall; onload = () => setTimeout(() => scrollTo(0, 700), 200)</script>")
        until("it scrolls") { "first 700" in told }
        text = "<script>const NAME = 'second '</script>$tall</script>"
        until("the new text is scrolled there") { "second 700" in told }
        until("one page is left") { frames().size == 1 }
    }

    @Test
    fun aPageFollowsNoLinkOfItsOwnAccord() = runTest {
        show(
            """<a id=a href="other.html">a</a><script>
            parent.postMessage(['no token', 'link', 'https://web.test/'], '*');
            addEventListener('load', () => { a.click(); setTimeout(() => parent.postMessage('here still', '*'), 200) })</script>""",
        )
        until("it stays") { "here still" in told }
        assertEquals(emptyList(), links)
    }
}

private fun textOf(event: MessageEvent): String? = js("typeof event.data === 'string' && event.origin === 'null' ? event.data : null")

private fun comesBefore(one: HTMLElement, other: HTMLElement): Boolean = js("(one.compareDocumentPosition(other) & 4) !== 0 && other.shadowRoot.querySelector('canvas') !== null")
