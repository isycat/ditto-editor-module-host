@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.window.ComposeViewport
import kotlinx.browser.document
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import org.khronos.webgl.Int8Array
import org.w3c.dom.HTMLElement
import toolkit.ui.host.IdlePrefetched

/**
 * Draws an app's [content] into the page's element [id], the whole page being the app as a desktop window is: every
 * web app starts here. The page itself never scrolls, zooms or pulls to refresh under the app: wheels,
 * trackpads and fingers move what they are over in the app, as on a desktop, and nothing else. Scrolls read their
 * turn in a desktop's notches ([wheelNotches]), whichever way the browser counts it.
 *
 * The app's first frames come smoothly: the page's loading note (its `note`) stays over the app's canvas while the
 * interface warms up ([WarmUp]) and the app's shell draws its first frames ([AppShell]), and goes once the app is drawn.
 * So the browser's first frames of the app's canvas, and whatever those frames stop to make, are made while the visitor
 * sees only the loading note, and the note going is the app being there (marked `app-shown`).
 */
@OptIn(ExperimentalComposeUiApi::class)
fun showWebApp(id: String, content: @Composable () -> Unit) {
    holdThePage(id)
    var shown by mutableStateOf(false)
    shellDrawn = { shown = true }
    watchTheStart()
    val ui = CoroutineScope(Dispatchers.Main)
    loadInterfaceFonts {
        ComposeViewport(id) {
            EditorTheme {
                var warming by remember { mutableStateOf(true) }
                // The interface's signs ready before any text is laid out, so none is drawn without them (symbolFamily).
                var signs by remember { mutableStateOf(symbolFamily == null) }
                val fonts = LocalFontFamilyResolver.current
                LaunchedEffect(fonts) {
                    symbolFamily?.let { runCatching { fonts.preload(it) } }
                    signs = true
                }
                Box(Modifier.fillMaxSize()) {
                    if (signs) {
                        if (warming) WarmUp { warming = false } else IdlePrefetched(ui, content)
                    }
                }
                LaunchedEffect(Unit) {
                    delay(SHOWN_WITHIN_MS)
                    if (!shown) shellDrawn()
                }
                // The page's note taken away once the app is drawn without its cover, so that the note going is the
                // app being there, its first frames made under it.
                LaunchedEffect(shown) {
                    if (!shown) return@LaunchedEffect
                    withFrameNanos {}
                    hideTheNote()
                    markShown()
                }
            }
        }
        takeTheKeys(id)
    }
}

/** The longest the app waits under its cover: an app that has not shown by then is shown all the same. */
private const val SHOWN_WITHIN_MS = 20_000L

/** The page's own loading note taken away, the app drawn under it. */
private fun hideTheNote(): Unit = js(
    """{
    const note = document.getElementById('note');
    // A note saying the app failed to start stays.
    if (note && !note.querySelector('h1')) note.setAttribute('hidden', '');
}""",
)

/** The moment the app shows, marked on the page's timeline (`app-shown`), from which its first frames are measured. */
private fun markShown(): Unit = js(
    """{
    window.appShown = true;
    performance.mark('app-shown');
}""",
)

/**
 * The loading note kept from hiding a failure: an error before the app shows says what went wrong in the page's note,
 * brought back over the app's cover where that has taken its place, as a failure to load the app does (index.html).
 */
private fun watchTheStart(): Unit = js(
    """{
    const note = document.getElementById('note');
    if (!note) return;
    const failed = (what) => {
        if (window.appShown) return;
        note.innerHTML = '<div><h1></h1><p></p></div>';
        note.querySelector('h1').textContent = document.title + ' did not start';
        note.querySelector('p').textContent = String(what);
        note.removeAttribute('hidden');
    };
    window.addEventListener('error', (event) => failed(event.error ?? event.message));
    window.addEventListener('unhandledrejection', (event) => failed(event.reason));
}""",
)

/**
 * The app given the page's keys as it opens, as a desktop window has them once it opens: the canvas the app draws on
 * focused, so its keys (Ctrl+Space and the rest) work before the first click. A page's keys otherwise go to its body,
 * which the app never hears.
 */
private fun takeTheKeys(id: String): Unit = js(
    """{
    const focus = () => {
        const app = document.getElementById(id);
        if (!app) return false;
        const hosts = [app, ...app.querySelectorAll('*')].filter((e) => e.shadowRoot);
        const canvas = hosts.map((e) => e.shadowRoot.querySelector('canvas')).find((c) => c) ?? app.querySelector('canvas');
        if (!canvas) return false;
        canvas.focus({ preventScroll: true });
        return canvas.getRootNode().activeElement === canvas;
    };
    let tries = 0;
    const attempt = () => { if (!focus() && ++tries < 300) requestAnimationFrame(attempt); };
    attempt();
}""",
)

/**
 * The interface's text, drawn as on the desktop: a desktop draws it in the system's font, Segoe UI on Windows, which a
 * page cannot reach, so the page draws it in Selawik, Microsoft's open font made to Segoe UI's measures, in its
 * weights, given Segoe UI's line measures too so that lines stand as tall as the desktop's (`fonts/` beside the page,
 * as the program's page build gathers them; fonts/README.txt says how they are made). Then [then]; with the browser's
 * default where a weight does not arrive, which only the text's look would show.
 */
private fun loadInterfaceFonts(then: () -> Unit) {
    val weights = listOf(
        "light" to FontWeight.Light, "semilight" to FontWeight(350), "regular" to FontWeight.Normal,
        "semibold" to FontWeight.SemiBold, "bold" to FontWeight.Bold,
    )
    val fonts = arrayOfNulls<Font>(weights.size)
    var left = weights.size + 1
    fun arrived() {
        if (--left > 0) return
        val loaded = fonts.filterNotNull()
        if (loaded.isNotEmpty()) interfaceFamily = FontFamily(loaded)
        then()
    }
    weights.forEachIndexed { index, (file, weight) ->
        fetchFont("fonts/interface-$file.ttf") { bytes ->
            if (bytes != null) fonts[index] = Font("Toolkit Interface ${weight.weight}", WebBytes.toKotlin(bytes), weight)
            arrived()
        }
    }
    // The signs the letters lack, carried rather than fetched from elsewhere (symbolFamily).
    fetchFont("fonts/toolkit-symbols.ttf") { bytes ->
        if (bytes != null) fetchedSymbolFont = Font("Toolkit Symbols", WebBytes.toKotlin(bytes))
        arrived()
    }
}

@JsFun(
    """(path, done) => fetch(path).then(r => r.ok ? r.arrayBuffer() : null).then(b => done(b ? new Int8Array(b) : null), () => done(null))""",
)
private external fun fetchFont(path: String, done: (Int8Array?) -> Unit)

/**
 * The page held still under the app in [id]:
 * - no overscroll: a glide or a swipe past an end neither bounces the page, pulls it to refresh nor goes back;
 * - no touch gestures of the browser's own on the app: a finger's drag and pinch reach the app alone, which scrolls
 *   its lists and zooms its views itself, flinging as a desktop's touch screen does;
 * - no zooming the page with Ctrl and the wheel, or a trackpad's pinch (which browsers send as such): those reach the
 *   app, which zooms what it shows where it zooms anything, as a desktop app does;
 * - each wheel event's mode read before its deltas, so that a browser that would count a wheel in lines (Firefox)
 *   does, rather than in pixels it makes up from them.
 */
private fun holdThePage(id: String) {
    for (element in listOf(document.documentElement, document.body)) {
        (element as? HTMLElement)?.style?.setProperty("overscroll-behavior", "none")
    }
    (document.getElementById(id) as? HTMLElement)?.style?.setProperty("touch-action", "none")
    holdWheels()
}

private fun holdWheels(): Unit = js(
    """{
    window.addEventListener('wheel', (event) => {
        event.deltaMode;
        if (event.ctrlKey && event.cancelable) event.preventDefault();
    }, { capture: true, passive: false });
}""",
)
