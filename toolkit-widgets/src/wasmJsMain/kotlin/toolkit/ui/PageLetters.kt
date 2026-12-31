@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.platform.Font
import com.isycat.compose.ditto.DittoFonts
import org.khronos.webgl.Int8Array

/**
 * [content] once the interface's fonts are there, fetched from beside the page where nothing has read them yet. The
 * host's own page parts stand in it ([showWebApp] and editor-module-frame's `BrowserEditor` and `BrowserScreen`), so a
 * program has the design's fonts however its page starts. Within another it adds nothing.
 */
@Composable
fun InPageLetters(content: @Composable () -> Unit) {
    var here by remember { mutableStateOf(PageLetters.here) }
    if (here) content()
    else LaunchedEffect(Unit) { PageLetters.fetch { here = true } }
}

/**
 * The interface's fonts as a page has them: the ditto design's and the signs they lack ([PageFonts]), which the
 * program's page build lays beside the page from this library's `page` jar. One that does not arrive leaves the text in
 * the browser's own font, and the page's console says so as an error.
 */
internal object PageLetters {
    /** Whether they have been fetched, whatever came of it. */
    var here = false
        private set

    private var waiting: MutableList<() -> Unit>? = null

    /** Fetches them once, however often it is asked, and then runs [then]. */
    fun fetch(then: () -> Unit) {
        if (here) return then()
        waiting?.let { return it.plusAssign(then) }
        waiting = mutableListOf(then)
        // A program may have read the letters itself ([useDittoFonts]).
        val wanted = if (interfaceFonts === DittoFonts.System) PageFonts.ditto else emptyMap()
        val letters = mutableMapOf<String, ByteArray>()
        val missing = mutableListOf<String>()
        var left = wanted.size + 1
        fun arrived() {
            if (--left > 0) return
            if (wanted.isNotEmpty() && letters.keys == wanted.keys) useDittoFonts(letters::getValue)
            if (missing.isNotEmpty()) sayMissing(missing.joinToString())
            here = true
            waiting.orEmpty().also { waiting = null }.forEach { it() }
        }
        for ((name, path) in wanted) fetchFont(path) { bytes ->
            if (bytes != null) letters[name] = WebBytes.toKotlin(bytes) else missing += path
            arrived()
        }
        fetchFont(PageFonts.SYMBOLS) { bytes ->
            if (bytes != null) fetchedSymbolFont = Font("Toolkit Symbols", WebBytes.toKotlin(bytes)) else missing += PageFonts.SYMBOLS
            arrived()
        }
    }
}

private fun sayMissing(files: String): Unit = js(
    "console.error('The interface is drawn without its own fonts: ' + files + ' not found beside the page. Its build unpacks them from the page jar of com.isycat:toolkit-widgets-wasm-js.')",
)

@JsFun(
    """(path, done) => fetch(path).then(r => r.ok ? r.arrayBuffer() : null).then(b => done(b ? new Int8Array(b) : null), () => done(null))""",
)
private external fun fetchFont(path: String, done: (Int8Array?) -> Unit)
