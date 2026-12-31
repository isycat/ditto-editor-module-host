@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import androidx.compose.ui.window.Popup
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.browser.document
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.w3c.dom.HTMLElement

/** What the page tells screen readers of lies over the control it is of, at each interface size, in a popup as in the window. */
@OptIn(ExperimentalComposeUiApi::class)
class ReadersPlacesTest {
    @Test
    fun eachElementLiesOverItsControl() = runTest {
        val page = document.createElement("div") as HTMLElement
        page.setAttribute("style", "position: absolute; left: 0; top: 0; width: 600px; height: 300px")
        document.body!!.appendChild(page)
        var size by mutableStateOf(1.25f)
        ComposeViewport(page) {
            CompositionLocalProvider(LocalInterfaceSize provides size) {
                EditorTheme {
                    Box(Modifier.offset(80.dp, 40.dp).size(120.dp, 60.dp).semantics { contentDescription = "outer" }) {
                        Box(Modifier.offset(40.dp, 20.dp).size(40.dp, 20.dp).semantics { contentDescription = "inner" })
                    }
                    Popup(offset = IntOffset(300, 100)) { Box(Modifier.size(80.dp, 40.dp).semantics { contentDescription = "popup" }) }
                }
            }
        }
        try {
            withContext(Dispatchers.Default) {
                for (at in listOf(1.25f, 1f, 0.5f)) {
                    size = at
                    // The page's elements follow what is drawn after a while of their own.
                    fun said() = listOf("outer", "inner", "popup").map { "$it ${placeOf(it)}" }
                    fun place(vararg numbers: Int) = numbers.joinToString(" ") { (it * at).roundToInt().toString() }
                    val expected = listOf("outer ${place(80, 40, 120, 60)}", "inner ${place(120, 60, 40, 20)}", "popup 300 100 ${place(80, 40)}")
                    var waited = 0
                    while (said() != expected && waited++ < 100) delay(50)
                    assertEquals(expected, said(), "at $at")
                }
            }
        } finally {
            page.remove()
        }
    }
}

/** Where the page has the element called [name]: left, top, width and height. */
private fun placeOf(name: String): String = js(
    """{
    for (const view of document.querySelectorAll('compose-component, compose-component > div')) {
        const element = view.shadowRoot && view.shadowRoot.querySelector('[aria-label="' + name + '"]');
        if (!element) continue;
        const at = element.getBoundingClientRect();
        return [at.left, at.top, at.width, at.height].map(Math.round).join(' ');
    }
    return 'nowhere';
}""",
)
