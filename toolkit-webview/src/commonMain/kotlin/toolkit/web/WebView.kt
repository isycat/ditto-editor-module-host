package toolkit.web

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.skiaCanvas
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.Image
import toolkit.files.FilePath
import toolkit.text.loc
import toolkit.ui.Button
import toolkit.ui.Label
import toolkit.ui.LocalTextFocus
import toolkit.ui.MenuItem
import toolkit.ui.PopupMenu
import toolkit.ui.Theme
import toolkit.ui.isAltGraph
import toolkit.ui.wheelLines
import toolkit.ui.wheelNotches
import toolkit.ui.widgetPlatform

/**
 * [text] as the web page [file] holds, drawn by the system's own web engine (WebView2 on Windows, WKWebView on macOS,
 * WebKitGTK on Linux) as the person's browser would draw it, in a process of its own. What the page names beside itself
 * (its pictures, styles and scripts) loads from [file]'s directory, as a browser loads it. A new [text] shows as it is
 * given, scrolled where the page was.
 *
 * The page stays the page: a link out of it goes to [onLink], a menu or dialog of the engine's own never opens, and
 * nothing it stores is kept. It is a view as any other: what the interface draws above it shows above it.
 */
@Composable
fun WebView(file: FilePath, text: String, modifier: Modifier = Modifier, onLink: (String) -> Unit) {
    // Counted up to start the engine again after it ended.
    var run by remember { mutableIntStateOf(0) }
    val engine = remember(run) { WebEngines.take() }
    DisposableEffect(engine) { onDispose { engine?.let(WebEngines::give) } }
    var failed by remember(engine) { mutableStateOf(if (engine == null) WebNews.Failed(WebFailure.NO_ENGINE, "") else null) }
    Box(modifier) {
        val why = failed
        if (engine == null || why != null) Unshown(why ?: WebNews.Failed(WebFailure.ENDED, ""), Modifier.align(Alignment.Center)) { run++ }
        else Page(engine, file, text, onLink) { failed = it }
    }
}

/** Says why no page shows, and starts the engine again as asked. */
@Composable
private fun Unshown(failed: WebNews.Failed, modifier: Modifier, again: () -> Unit) {
    Column(modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Label(
            when (failed.why) {
                WebFailure.NO_ENGINE -> missingEngine.loc
                WebFailure.NO_DISPLAY -> "The page has no display to draw on".loc
                else -> "The page stopped".loc
            },
            maxLines = 3,
        )
        if (failed.said.isNotEmpty()) Label(failed.said, Modifier.padding(top = 4.dp), color = Theme.colors.textSecondary, maxLines = 3)
        Box(Modifier.padding(top = 12.dp)) { Button("Show it again".loc, onClick = again) }
    }
}

/** What to install where the system has no web engine. */
internal expect val missingEngine: String

internal const val NO_WEBVIEW2 = "Install Microsoft Edge WebView2 Runtime to see the page"
internal const val NO_WKWEBVIEW = "macOS did not start its web engine"
internal const val NO_WEBKITGTK = "Install WebKitGTK (libwebkit2gtk-4.1) to see the page"

@Composable
private fun Page(engine: WebEngine, file: FilePath, text: String, onLink: (String) -> Unit, onFailed: (WebNews.Failed) -> Unit) {
    val density = LocalDensity.current.density
    val link = rememberUpdatedState(onLink)
    var pointer by remember { mutableStateOf<PointerIcon>(PointerIcon.Default) }
    var choice by remember { mutableStateOf<WebNews.Choice?>(null) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val focus = remember { FocusRequester() }
    val textFocus = LocalTextFocus.current
    val typing = remember { Any() }

    if (size != IntSize.Zero) LaunchedEffect(engine, size, density) { engine.ask(WebMessage.size(size.width, size.height, density)) }
    LaunchedEffect(engine, file, text) { engine.show(addressOf(file), text) }
    LaunchedEffect(engine) {
        engine.news.collect { news ->
            when (news) {
                is WebNews.Pointer -> pointer = pointerOf(news.shape)
                is WebNews.Link -> link.value(news.address)
                is WebNews.Choice -> choice = news
                is WebNews.Failed -> onFailed(news)
            }
        }
    }
    DisposableEffect(typing) { onDispose { textFocus?.left(typing) } }

    val picture by engine.picture.collectAsState()
    val drawn = remember(engine) { Drawn(engine) }
    val input = remember(engine) { PageInput(engine) }
    Box(
        Modifier.fillMaxSize().clipToBounds()
            .onSizeChanged { size = it }
            .pointerHoverIcon(pointer)
            .pointerInput(engine) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type == PointerEventType.Press) focus.requestFocus()
                        input.pointer(event, size.toFloatHeight(density), density)
                        event.changes.forEach { it.consume() }
                    }
                }
            }
            .focusRequester(focus)
            .onFocusChanged {
                engine.ask(WebMessage.focus(it.isFocused))
                // The page's fields take the text keys, which are not the program's shortcuts while it has the keyboard.
                if (it.isFocused) textFocus?.entered(typing) else textFocus?.left(typing)
            }
            .onKeyEvent(input::key)
            .focusable()
            .drawBehind { picture?.let { drawn.draw(this, it) } },
    ) {
        choice?.let { open ->
            Box(Modifier.offset(open.x.dp, open.y.dp)) {
                ChoiceMenu(open) { chosen ->
                    choice = null
                    engine.ask(WebMessage.choose(chosen))
                }
            }
        }
    }
}

/** The lines a page of this view is, for a system that turns a wheel's notch into a page. */
private fun IntSize.toFloatHeight(density: Float): Float = height / (LINE * density)

/** The options of a page's choice, in the interface's own menu. [onChosen] hears the one chosen, by its place; -1 for none. */
@Composable
private fun ChoiceMenu(choice: WebNews.Choice, onChosen: (Int) -> Unit) {
    val items = ArrayList<MenuItem>()
    var group = ""
    choice.options.forEachIndexed { i, option ->
        if (option.group != group) {
            group = option.group
            if (group.isNotEmpty()) items += MenuItem.heading(group, null)
        }
        items += MenuItem(option.text, enabled = option.enabled, checked = i == choice.chosen) { onChosen(i) }
    }
    PopupMenu(items, onDismiss = { onChosen(-1) }, onChosen = {}, minWidth = choice.width.dp)
}

/** The page's pictures as the view draws them: each told taken as it first shows, and the one before let go of. */
private class Drawn(private val engine: WebEngine) {
    private var last: Image? = null

    fun draw(scope: DrawScope, picture: Image) {
        // Drawn as it is, unscaled: a picture of the size before a resize stands at its corner until the next comes.
        scope.drawIntoCanvas { it.skiaCanvas.drawImage(picture, 0f, 0f) }
        if (picture === last) return
        last?.close()
        last = picture
        engine.ask(WebMessage.taken())
    }
}

/** What the person does over the page, passed to it. */
@OptIn(ExperimentalComposeUiApi::class)
private class PageInput(private val engine: WebEngine) {
    fun pointer(event: PointerEvent, page: Float, density: Float) {
        val at = event.changes.firstOrNull()?.position ?: return
        val keys = event.keyboardModifiers
        val modifiers = modifiers(keys.isShiftPressed, keys.isCtrlPressed, keys.isAltPressed, keys.isMetaPressed)
        val held = (if (event.buttons.isPrimaryPressed) 1 else 0) or (if (event.buttons.isTertiaryPressed) 2 else 0) or (if (event.buttons.isSecondaryPressed) 4 else 0)
        val button = when (event.button) {
            PointerButton.Tertiary -> 2
            PointerButton.Secondary -> 3
            PointerButton.Primary, null -> 1
            else -> return
        }
        when (event.type) {
            PointerEventType.Move, PointerEventType.Enter -> engine.ask(WebMessage.mouse(WebMessage.MOVE, 0, 0, modifiers, held, at.x, at.y))
            PointerEventType.Exit -> engine.ask(WebMessage.mouse(WebMessage.LEAVE, 0, 0, modifiers, held, at.x, at.y))
            PointerEventType.Press -> engine.ask(WebMessage.mouse(WebMessage.DOWN, button, 1, modifiers, held, at.x, at.y))
            PointerEventType.Release -> engine.ask(WebMessage.mouse(WebMessage.UP, button, 1, modifiers, held, at.x, at.y))
            PointerEventType.Scroll -> {
                val notches = event.wheelNotches()
                var across = event.wheelLines(notches.x, page) * LINE * density
                var down = event.wheelLines(notches.y, page) * LINE * density
                if (keys.isShiftPressed && across == 0f) across = down.also { down = 0f }
                engine.ask(WebMessage.wheel(modifiers, at.x, at.y, across, down))
            }
        }
    }

    /** The keys held in the page, which a second going down of repeats. */
    private val down = HashSet<String>()

    /** Passes [event] to the page; false where it is the program's: a chord no page's field takes, or a function key. */
    fun key(event: KeyEvent): Boolean {
        val goesDown = when (event.type) {
            KeyEventType.KeyDown -> true
            KeyEventType.KeyUp -> false
            else -> return false
        }
        val key = PageKey.of(event) ?: return false
        val typesWithAlt = event.isAltGraph
        val chord = !typesWithAlt && (event.isCtrlPressed || event.isMetaPressed || event.isAltPressed)
        if (chord && goesDown && key.virtual !in EDITING) return false
        val repeated = goesDown && !down.add(key.name)
        if (!goesDown) down -= key.name
        val modifiers = modifiers(event.isShiftPressed, event.isCtrlPressed && !typesWithAlt, event.isAltPressed && !typesWithAlt, event.isMetaPressed)
        engine.ask(WebMessage.key(goesDown, modifiers, repeated, if (chord) PageKey(key.name, key.code, key.virtual, "") else key))
        // Escape is the page's and the program's: a page may close what it opened, the program leave the view.
        return key.name != "Escape"
    }

    private fun modifiers(shift: Boolean, ctrl: Boolean, alt: Boolean, meta: Boolean): Int =
        (if (shift) WebMessage.SHIFT else 0) or (if (ctrl) WebMessage.CTRL else 0) or (if (alt) WebMessage.ALT else 0) or (if (meta) WebMessage.META else 0)

    private companion object {
        /** What a page's fields do with Ctrl (Cmd) or Alt held: A, C, V, X, Y, Z; Backspace and Delete; Home, End and the arrows. */
        val EDITING = setOf(0x41, 0x43, 0x56, 0x58, 0x59, 0x5A, 0x08, 0x2E, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28, 0x10, 0x11, 0x12)
    }
}

/** The pixels of a page a line of the wheel scrolls: a browser's notch of three lines is 100. */
private const val LINE = 100f / 3

/** The pointer the system has for the CSS [shape]. */
private fun pointerOf(shape: String): PointerIcon = when (shape) {
    "pointer" -> PointerIcon.Hand
    "text", "vertical-text" -> PointerIcon.Text
    "crosshair", "cell" -> PointerIcon.Crosshair
    "ew-resize", "col-resize", "e-resize", "w-resize" -> widgetPlatform.acrossPointer
    "ns-resize", "row-resize", "n-resize", "s-resize" -> widgetPlatform.upDownPointer
    else -> PointerIcon.Default
}

/** [file]'s address as a browser names it: `file:///D:/w/a%20page.html`. */
internal fun addressOf(file: FilePath): String = buildString {
    append("file://")
    // A Windows path's drive follows a slash.
    val path = if (file.text.startsWith("/")) file.text else "/" + file.text
    for (byte in path.encodeToByteArray()) {
        val c = byte.toInt().toChar()
        if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "/-._~!$&'()*+,;=:@") append(c)
        else append('%').append("0123456789ABCDEF"[(byte.toInt() shr 4) and 15]).append("0123456789ABCDEF"[byte.toInt() and 15])
    }
}
