@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.window.ComposeViewport
import androidx.compose.ui.window.LocalComposeWindow
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.EditorSession
import com.isycat.editormodule.host.GuestDocuments
import com.isycat.editormodule.host.HostPlatform
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.host.SessionHome
import com.isycat.editormodule.host.sessionHome
import kotlinx.browser.document
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.khronos.webgl.Int8Array
import org.w3c.dom.HTMLElement
import toolkit.appshell.keys.KeyRecording
import toolkit.appshell.keys.chordOf
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import toolkit.ui.InPageLetters
import toolkit.ui.LocalInterfaceSize
import toolkit.ui.LocalPageFiles
import toolkit.ui.LocalTextFocus
import toolkit.ui.PageFiles
import toolkit.ui.PagePictures
import toolkit.ui.WebBytes
import toolkit.ui.host.IdlePrefetched

/**
 * Where the program's own module was loaded from: as another program's guest ([PageGuest]) not the page's own directory.
 * What it loads beside itself, a worker of its own say, it names from here: `new URL('./worker.mjs', address)`.
 */
val programAddress: String get() = guestAddress ?: document.baseURI

private var guestAddress: String? = null

private val LocalBehindInterface = staticCompositionLocalOf<HTMLElement?> { null }

/**
 * The element for a canvas the program draws itself, seen through the interface's canvas where that is cleared: put in it
 * with `position: absolute` and a negative `z-index`, it stands at its place in the interface, in a page of the program's
 * own and as a guest in another's window alike.
 */
@Composable
fun behindInterface(): HTMLElement = LocalBehindInterface.current ?: checkNotNull(document.body) { "the page has no body" }

/** Runs [program] as a guest of the page's, where the page offers that as it loads it ([PageGuest]): whether it does. */
@OptIn(ExperimentalComposeUiApi::class)
internal fun runsAsGuest(program: EditorProgram, modules: List<EditorExtension>, settings: HostSettings<Command>?, platform: HostPlatform): Boolean {
    val offer = takeOffer() ?: return false
    if (messagesOf(offer) != GUEST_MESSAGES) {
        refuse("${program.name} is made for another version of the host than this page")
        return true
    }
    guestAddress = addressOf(offer)
    val stage = stageOf(offer)
    val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    val wire = GuestWire(scope) { bytes -> WebBytes.toKotlin(callOf(offer, WebBytes.toPage(bytes))) }
    val numbers = GuestNumbers(wire, scope)
    val window = GuestWindow(wire, scope, numbers)
    val dialogs = BrowserDialogs(platform, BrowserComputerFiles(platform))
    // Its window keeps its unsaved work, and is asked before the page closes.
    val home = sessionHome(FilePath.of("/"), program.id, scope).let { SessionHome(it.preferences, null, it.log) }
    val session = EditorSession(program, modules, scope, dialogs, home, onQuit = {}, platform = platform, shared = settings, makeDocuments = { GuestDocuments(it, window) })
    session.settings.keymap.leaveOut(GuestDocuments.LEFT)
    val state = session.documents as GuestDocuments

    val behind = layer(stage)
    val view = layer(stage)
    val guest = GuestProgram(state, program, wire, numbers, scope) { canvasIn(view)?.let(::keysTo) }
    val ui = CoroutineScope(Dispatchers.Main)
    ComposeViewport(view) {
        IdlePrefetched(ui) {
            CompositionLocalProvider(LocalBehindInterface provides behind) { GuestView(state, program, platform, dialogs, window, stage) }
        }
    }
    readyOf(offer) { WebBytes.toPage(wire.received(WebBytes.toKotlin(it))) }
    guest.start()
    return true
}

/** [program]'s interface as a guest has it: the document its window shows, and what opens over that. */
@Composable
private fun GuestView(state: GuestDocuments, program: EditorProgram, platform: HostPlatform, dialogs: BrowserDialogs, window: GuestWindow, stage: HTMLElement) {
    val files = remember { PageFiles(platform.files) { state.workspace } }
    val frames = rememberCoroutineScope()
    DisposableEffect(stage) {
        picturing(stage) { page, done ->
            frames.launch {
                try {
                    PagePictures.keepIn(page, stage)
                } finally {
                    done()
                }
            }
        }
        onDispose {}
    }
    CompositionLocalProvider(LocalInterfaceSize provides state.settings.interfaceSize.toFloat(), LocalPageFiles provides files, *programColors(program)) {
        EditorTheme {
            InPageLetters {
                val text = checkNotNull(LocalTextFocus.current)
                val search = { state.searchAsked = true }
                val keys = remember { InputRouter(state, text, search) }
                DisposableEffect(keys) {
                    val stop = PageKeys(keys, within = stage).listen()
                    onDispose { stop() }
                }
                LaunchedEffect(Unit) {
                    snapshotFlow { state.searchAsked }.collect { asked ->
                        if (asked) {
                            state.searchAsked = false
                            window.run(Command.QUICK_SEARCH)
                        }
                    }
                }
                // The window's own keys reach it before what has the keyboard here, as if it had them; the rest once nothing here took them.
                fun hands(event: KeyEvent, preview: Boolean): Boolean {
                    if (event.type != KeyEventType.KeyDown || KeyRecording.active || text.behindDialog) return false
                    val chord = chordOf(event) ?: return false
                    return !keys.leavesToField(chord) && window.pressed(chord, preview, text.typing)
                }
                CompositionLocalProvider(LocalEditorParent provides { THE_STAGE }) {
                    Box(Modifier.fillMaxSize().onKeyEvent { hands(it, preview = false) }) {
                        EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search, searching = false, onSearched = {}, onPreviewKey = { hands(it, preview = true) })
                    }
                }
                BrowserDialogLayer(dialogs)
            }
        }
    }
}

/** What an embedded editor of a guest's is placed in ([EditorBounds.parent]). */
private const val THE_STAGE = 1L

/** An element over all of [stage], after those in it. */
private fun layer(stage: HTMLElement): HTMLElement = (document.createElement("div") as HTMLElement).also {
    it.style.cssText = "position:absolute;left:0;top:0;width:100%;height:100%"
    stage.appendChild(it)
}

/** Compose's canvas in [view], which stands in a shadow tree of an element there. */
private fun canvasIn(view: HTMLElement): HTMLElement? = js(
    """(() => {
        const look = (root) => {
            for (const at of root.querySelectorAll('*')) {
                if (at.matches('canvas')) return at;
                const found = at.shadowRoot && look(at.shadowRoot);
                if (found) return found;
            }
            return null;
        };
        return look(view);
    })()""",
)

private fun takeOffer(): JsAny? = js("(() => { const offer = globalThis.document && globalThis.dittoGuestOffer; if (offer) delete globalThis.dittoGuestOffer; return offer || null; })()")

private fun messagesOf(offer: JsAny): Int = js("offer.messages")

private fun addressOf(offer: JsAny): String = js("offer.address")

private fun stageOf(offer: JsAny): HTMLElement = js("offer.stage")

private fun callOf(offer: JsAny, bytes: Int8Array): Int8Array = js("offer.call(bytes)")

private fun readyOf(offer: JsAny, answers: (Int8Array) -> Int8Array): Unit = js("offer.ready(answers)")

private fun refuse(why: String): Unit = js("{ globalThis.dittoGuestRefusal = why; }")

private fun picturing(stage: HTMLElement, keep: (page: JsAny, done: () -> Unit) -> Unit): Unit = js("{ stage.pictured = keep; }")
