@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.LocalComposeWindow
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.extension.LocalDocumentShown
import com.isycat.editormodule.extension.SaveType
import com.isycat.editormodule.host.HostMenu
import kotlinx.browser.document
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.await
import kotlinx.coroutines.withTimeoutOrNull
import org.khronos.webgl.Int8Array
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLElement
import org.w3c.dom.events.Event
import toolkit.appshell.PreferencesPage
import toolkit.text.SourceText
import toolkit.ui.Label
import toolkit.ui.LocalTextFocus
import toolkit.ui.LocalPopupPlaces
import toolkit.ui.MenuItem
import toolkit.ui.PagePictures
import toolkit.ui.SearchResult
import toolkit.ui.Theme
import toolkit.ui.WebBytes
import kotlin.js.Promise

/**
 * Another web program on this host whose documents open as tabs of this page's window (docs/page-guests.md): it is loaded
 * from [address], its module beside the page, as something of its first needs it, and never before. Give its
 * [fileType]s to a module of the program's own as any others; what else it has for the window is empty until it is loaded.
 * A page makes it once, and has it for as long as it is open.
 */
class PageGuest(private val address: String) {
    private var place: GuestPlace? = null
    private val tabs = GuestProgramTabs(CoroutineScope(Dispatchers.Main + SupervisorJob()), { PageWindow.documents }, view = { _, shown, modifier -> View(shown, modifier) }, load = ::load)

    /** Whether it is loaded, read as state. */
    val loaded: Boolean get() = tabs.wire != null

    /**
     * Its type of file [id], as it names it itself, with what a window needs of it before it is loaded: the rest as its own
     * type says ([com.isycat.editormodule.extension.FileDocumentType]). The first file opened, made or recovered of it loads
     * the program; one that does not load is not opened, says why as any file does, and is loaded again the next time.
     */
    fun fileType(
        id: String, name: SourceText, icon: ImageVector, extensions: List<String>, imports: List<String> = emptyList(), saveTypes: List<SaveType> = emptyList(), saveTitle: SourceText? = null,
    ): FileDocumentType = tabs.type(GuestType(tabs, id, name, icon, extensions, imports, saveTypes, saveTitle))

    /** Whether [document], one of the window's, is its. */
    fun holds(document: EditorDocument?): Boolean = document is GuestTab && document.isOf(tabs)

    /** Its menu as it has it for its document in front, the window's own rows in it those of [rows] under its names and icons. */
    fun menu(rows: HostMenu): List<MenuItem> = tabs.menu(rows)

    /** What quick search finds in its document in front, besides that document's own actions, which the window has. */
    fun searchables(): List<SearchResult> = tabs.finds()

    /** The pages of its settings, each found by its title. */
    fun pages(): List<PreferencesPage> = tabs.pages()

    /** How far down a notice of the window's stands over its document in front, read as state. */
    val noticeTop: Dp get() = tabs.noticeTop

    private suspend fun load(tabs: GuestProgramTabs): GuestWire = oneAtATime {
        val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        val stage = (document.createElement("div") as HTMLElement).also {
            it.setAttribute("data-ditto-guest", "")
            // Its own layers stay its own, whatever their order, and it is under the window's canvas, which has a hole for it.
            it.style.cssText = "position:fixed;z-index:0;isolation:isolate;overflow:hidden;visibility:hidden;left:0;top:0;width:100vw;height:100vh;outline:none"
        }
        val answers = CompletableDeferred<(Int8Array) -> Int8Array>()
        var ready: ((Int8Array) -> Int8Array)? = null
        val wire = GuestWire(scope) { bytes -> WebBytes.toKotlin((ready ?: error("the program is not there yet"))(WebBytes.toPage(bytes))) }
        tabs.serve(wire)
        val full = absolute(address)
        try {
            document.documentElement!!.appendChild(stage)
            offer(GUEST_MESSAGES, full, stage, { WebBytes.toPage(wire.received(WebBytes.toKotlin(it))) }) { call ->
                ready = call
                answers.complete(call)
            }
            // A module that failed once may stay failed under its address, so another go has one of its own.
            val from = if (tries++ == 0) full else "$full${if ('?' in full) '&' else '?'}again=$tries"
            importOf(from).await<JsAny?>()
            val started = withTimeoutOrNull(STARTED_WITHIN) { answers.await() }
            checkNotNull(started) { refused() ?: "$address did not start as a guest: it is made for another version of the host" }
        } catch (failure: Throwable) {
            stage.remove()
            throw IllegalStateException(if (failure is IllegalStateException) failure.message else "$address did not load: ${failure.message}", failure)
        } finally {
            takeBack()
        }
        place = GuestPlace(stage, tabs)
        PagePictures.join { page, done -> pictured(stage, page, done) }
        wire
    }

    private var tries = 0

    /** Its one view, where the window shows [shown]; the rest of the window's canvas stays over it, cleared here so that it is seen. */
    @Composable
    private fun View(shown: GuestShown?, modifier: Modifier) {
        val canvas = LocalComposeWindow.current?.htmlCanvas
        val place = place.takeIf { tabs.wire != null }
        if (canvas == null || place == null || shown == null) return Box(modifier)
        val keys = LocalEmbeddedKeyHandler.current
        val inSight = LocalDocumentShown.current
        val popups = LocalPopupPlaces.current
        // A dialog, the window's own, the feedback panel or its file picker.
        val obscured = LocalEmbeddedObscured.current
        val text = LocalTextFocus.current
        val covered = { obscured() || text?.behindDialog == true }
        val saidOver = LocalSaidOver.current
        val here = remember(shown) { Any() }
        var whole by remember { mutableStateOf<Rect?>(null) }
        var seen by remember { mutableStateOf(Rect.Zero) }
        val pages = shown is GuestShown.Page
        SideEffect { tabs.keys = place.handing(keys, canvas) }
        DisposableEffect(here, inSight, place) {
            if (inSight) place.show(here, shown, canvas, takesKeys = !covered() && !pages)
            onDispose { place.leave(here) }
        }
        val shows = inSight && place.holder === here
        LaunchedEffect(here, shows, canvas) {
            if (!shows) return@LaunchedEffect
            snapshotFlow {
                val at = whole
                // While a menu, a dialog or a popup is over it, a press anywhere is the window's, which puts those away.
                val open = covered() || saidOver() || popups?.over(seen) == true
                Standing(at, seen, popups?.noticesOver(seen).orEmpty(), open, covered())
            }.collect { place.stand(canvas, it) }
        }
        Box(
            modifier.onFocusChanged { if (it.isFocused && place.holder === here) tabs.focus() }.focusable().onGloballyPositioned {
                whole = Rect(it.positionInWindow(), it.size.toSize())
                seen = it.boundsInWindow()
            }.drawBehind { if (place.holder === here) drawRect(Color.Transparent, blendMode = BlendMode.Clear) },
            contentAlignment = Alignment.Center,
        ) {
            // The program has one view: another of its documents beside this one waits for it.
            if (inSight && place.holder !== here) Label((shown as? GuestShown.Document)?.let { tabs.tabOf(it.number)?.title }.orEmpty(), color = Theme.colors.textSecondary)
        }
    }

    private companion object {
        /** How long a program loaded may take to say it is there. */
        const val STARTED_WITHIN = 30_000L

        /** One program loads at a time: each takes the offer it finds as it starts. */
        private val turn = kotlinx.coroutines.sync.Mutex()

        suspend fun <T> oneAtATime(work: suspend () -> T): T {
            turn.lock()
            try {
                return work()
            } finally {
                turn.unlock()
            }
        }
    }
}

/** The page's own window, whose tabs a guest's documents are. */
internal object PageWindow {
    var documents: com.isycat.editormodule.host.HostDocuments? = null
}

/** How a guest's view stands in the window, in its canvas's pixels: [whole], and what is [seen] of it, but for the window's [notices]; [open] and [covered] while something is over it. */
private data class Standing(val whole: Rect?, val seen: Rect, val notices: List<Rect>, val open: Boolean, val covered: Boolean)

/** A guest's element in the page, [stage], under the window's canvas: where it stands, who shows in it, and where presses and the keyboard go. */
private class GuestPlace(private val stage: HTMLElement, private val tabs: GuestProgramTabs) {
    /** What the window shows in it, a place of its own each time; null for nothing. */
    var holder: Any? by mutableStateOf(null)
        private set
    private var shown: GuestShown? = null
    private var canvas: HTMLCanvasElement? = null

    /** Whether the keyboard goes back to it once what is over it has gone. */
    private var lent = false
    private var takesKeys = false

    init {
        val pressed: (Event) -> Unit = { turnsTo() }
        stage.addEventListener("pointerdown", pressed, true)
    }

    /** A press in it is one in the document in front, or in the one on the other side of the window, which comes into use. */
    private fun turnsTo() {
        val window = tabs.window ?: return
        window.keysToFront = true
        val document = (shown as? GuestShown.Document)?.let { tabs.tabOf(it.number) } ?: return
        if (window.front === document) return
        val at = window.windows.windowOf(document)
        window.active = at
        window.turnTo(at, window.windows.inSecond(document))
    }

    fun show(by: Any, shown: GuestShown, canvas: HTMLCanvasElement, takesKeys: Boolean) {
        holder = by
        this.shown = shown
        this.canvas = canvas
        this.takesKeys = takesKeys
        tabs.front(shown)
    }

    fun leave(by: Any) {
        if (holder !== by) return
        holder = null
        shown = null
        lent = false
        val had = hasKeys(stage)
        stage.style.visibility = "hidden"
        canvas?.let {
            it.style.removeProperty("clip-path")
            if (had) keysTo(it)
        }
        tabs.front(null)
    }

    fun stand(canvas: HTMLCanvasElement, now: Standing) {
        val whole = now.whole ?: return
        val scale = if (canvas.clientWidth == 0) 1.0 else canvas.width.toDouble() / canvas.clientWidth
        val over = canvas.getBoundingClientRect()
        // Over the guest in the page's order, whatever else of the page's is beneath both.
        canvas.style.position = "relative"
        canvas.style.zIndex = "1"
        stage.style.apply {
            left = "${over.left + whole.left / scale}px"
            top = "${over.top + whole.top / scale}px"
            width = "${whole.width / scale}px"
            height = "${whole.height / scale}px"
            visibility = "visible"
        }
        // The canvas is clear there, and where it is cut away a press goes to what is beneath.
        if (now.open || now.seen.isEmpty) canvas.style.removeProperty("clip-path")
        else canvas.style.setProperty("clip-path", cut(over.width, over.height, now.seen.scaled(scale), now.notices.map { it.inflate(NOTICE_EDGE * scale.toFloat()).scaled(scale) }))
        keyboard(canvas, now.covered)
    }

    private fun keyboard(canvas: HTMLCanvasElement, covered: Boolean) {
        if (covered) {
            if (hasKeys(stage)) {
                lent = true
                keysTo(canvas)
            }
        } else if (lent || takesKeys) {
            val back = takesKeys || !typesElsewhere(canvas)
            lent = false
            takesKeys = false
            if (back) tabs.focus()
        }
    }

    /** [keys] for the guest, whose browser's keyboard a command for the window's own parts takes from it first. */
    fun handing(keys: EmbeddedKeyHandler, canvas: HTMLCanvasElement) = EmbeddedKeyHandler { chord, preview ->
        val command = tabs.window?.settings?.keymap?.command(chord)
        if (!preview && (command == Command.NEXT_AREA || command == Command.PREVIOUS_AREA)) keysTo(canvas)
        keys.pressed(chord, preview)
    }

    private fun Rect.scaled(scale: Double) = Rect(Offset(left, top) / scale.toFloat(), Size(width, height) / scale.toFloat())

    /** A path of the whole canvas but for [hole], with [kept] in it: drawn the other way round, the hole takes away what it covers. */
    private fun cut(width: Double, height: Double, hole: Rect, kept: List<Rect>): String {
        fun Rect.round() = "M$left ${top}H${right}V${bottom}H${left}Z"
        return "path(\"M0 0H${width}V${height}H0Z M${hole.left} ${hole.top}V${hole.bottom}H${hole.right}V${hole.top}Z ${kept.joinToString(" ") { it.round() }}\")"
    }

    private companion object {
        /** How far round a notice its shadow shows, in the page's pixels. */
        const val NOTICE_EDGE = 16f
    }
}

private fun absolute(address: String): String = js("new URL(address, document.baseURI).href")

/** Loads a module as the page's own, not one the page was packed with. */
private fun importOf(address: String): Promise<JsAny?> = js("import(/* webpackIgnore: true */ address)")

private fun offer(messages: Int, address: String, stage: HTMLElement, call: (Int8Array) -> Int8Array, ready: ((Int8Array) -> Int8Array) -> Unit): Unit =
    js("{ globalThis.dittoGuestOffer = { messages, address, stage, call, ready }; globalThis.dittoGuestRefusal = null; }")

private fun takeBack(): Unit = js("{ delete globalThis.dittoGuestOffer; }")

private fun refused(): String? = js("globalThis.dittoGuestRefusal")

/** Has the guest in [stage] keep what its canvases hold in [page], as [PagePictures.keepIn] does there; done at once where it has none to say. */
private fun pictured(stage: HTMLElement, page: JsAny, done: () -> Unit): Unit = js("{ if (stage.pictured && stage.style.visibility !== 'hidden') stage.pictured(page, done); else done(); }")

internal fun hasKeys(element: HTMLElement): Boolean = js("element.contains(document.activeElement)")

internal fun keysTo(element: HTMLElement): Unit = js("element.focus({ preventScroll: true })")

/** Whether a field has the keyboard that is neither [canvas]'s program's canvas itself nor nothing. */
private fun typesElsewhere(canvas: HTMLElement): Boolean =
    js("(() => { let at = document.activeElement; while (at && at.shadowRoot && at.shadowRoot.activeElement) at = at.shadowRoot.activeElement; return !!at && at !== canvas && at.matches('input, textarea, [contenteditable]'); })()")
