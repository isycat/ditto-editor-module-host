package toolkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.focusable
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.isMetaPressed
import toolkit.shell.SystemPlace
import toolkit.shell.SystemPlaces
import java.awt.datatransfer.DataFlavor
import androidx.compose.ui.draganddrop.awtTransferable
import kotlin.io.path.isRegularFile
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.file.Path
import toolkit.files.FilePath
import toolkit.files.filePath
import toolkit.files.path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.io.path.isDirectory
import toolkit.text.loc

/**
 * The editor's own file picker: a layer of the window it is asked from, drawn in the window's surface over a dimmed
 * window, as the editor's menus and quick search are, never a window of its own. It opens files, saves one and chooses
 * a directory alike. Down its side, the places [places] gives (the open project), then the system's own ([SystemPlaces]:
 * home and its usual directories wherever the system keeps them, the drives, removable and network volumes); across the
 * top, back, forward and up, the path, each directory of it a step to click and the whole of it a field to type or paste a
 * path into, a search that filters the directory as it is typed, and a new directory; then the directory's rows, directories first,
 * sortable by name, date or size, read off the interface's thread; saving, a name field under them. A path pasted, or
 * a directory or file dropped from the file manager, opens there. It takes the keys each system's own dialog takes
 * ([keyDown]). Asked to keep to a part of the project ([FileScope]), its side is that directory's tree alone, its path
 * starts there, and nothing above it opens.
 */
class FilePicker(
    private val places: () -> List<FilePlace> = { emptyList() },
    /** The open project's directory for each [FileScope], which a scoped question is kept within. */
    private val roots: (FileScope) -> FilePlace? = { null },
    /** The system's places down its side, below [places]. */
    private val system: SystemPlaces = SystemPlaces.current,
    /** The clipboard a path is pasted from: the system's. */
    private val clipboard: () -> java.awt.datatransfer.Clipboard = { java.awt.Toolkit.getDefaultToolkit().systemClipboard },
    /** The icons of the program's own kinds of file, by extension, ahead of the picker's own. */
    private val kinds: Map<String, ImageVector> = emptyMap(),
) : FileDialogs {
    /** What is asked: files to open, where to save one, or a directory. */
    private enum class Mode { OPEN, SAVE, DIRECTORY }

    /** Where the keyboard is in the picker, as the keys it takes depend on it. */
    private enum class Pane { SEARCH, PLACES, PATH, NAME, RENAME, BUTTON }

    /** What is being asked now, shown while it waits for an answer; kept within [scope], where there is one. */
    private class Asking(
        val title: String,
        val description: String,
        val mode: Mode,
        val browser: FileBrowser,
        val scope: FilePlace?,
        val answer: CompletableDeferred<List<Path>>,
        name: String = "",
    ) {
        /** The file name being given, saving, as typed. */
        var name by mutableStateOf(name)

        /** The name the picker last put in the field (as it opened, or from a file clicked), its stem selected to type over. */
        var given by mutableStateOf(name)

        /** Puts [name] in the name field, as a file clicked or dropped gives its own. */
        fun give(name: String) {
            this.name = name
            given = name
            replacing = null
        }

        /** The file saving would replace, while the picker asks whether to; null otherwise. */
        var replacing by mutableStateOf<Path?>(null)

        /** The row being renamed (F2); null otherwise. */
        var renaming by mutableStateOf<Path?>(null)

        /** Where the keyboard is. */
        var pane by mutableStateOf(if (mode == Mode.SAVE) Pane.NAME else Pane.SEARCH)

        /** Asks the pane given to take the keyboard, as F6 and Alt+N do; done once it has. */
        var focusing by mutableStateOf<Pane?>(null)

        /** The directories down the side, in order, as the keys move through them. */
        var side by mutableStateOf<List<Path>>(emptyList())

        /** The place the keys move to down the side, while it has the keyboard. */
        var place by mutableStateOf(-1)
    }

    private var asking by mutableStateOf<Asking?>(null)

    /** One question at a time: a second waits for the first to be answered. */
    private val one = Mutex()

    /** Whether it is showing, asking for a file. */
    val showing: Boolean get() = asking != null

    /** Where it stands, for a report: the directory it shows, whether that is still being read, and its rows. */
    val state: String
        get() = asking?.browser?.let { "${it.dir}${if (it.loading) " (being read)" else ""}: ${it.entries.map { e -> e.name }}${it.problem?.let { p -> ", $p" } ?: ""}" } ?: "not showing"

    /** Answers what it is asking as cancelled, as its window closes. */
    fun cancel() {
        asking?.answer?.complete(emptyList())
    }

    override suspend fun openFile(title: String, start: FilePath?, patterns: List<String>, description: String, within: FileScope?): FilePath? =
        ask(title, start?.path, patterns, description, Mode.OPEN, multiple = false, scope = within?.let(roots)).firstOrNull()?.filePath

    override suspend fun openFiles(title: String, start: FilePath?): List<FilePath> =
        ask(title, start?.path, emptyList(), "All files".loc, Mode.OPEN, multiple = true).map { it.filePath }

    override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String, within: FileScope?): FilePath? =
        ask(title, suggested.parent?.path, patterns, description, Mode.SAVE, multiple = false, name = suggested.name, scope = within?.let(roots)).firstOrNull()?.filePath

    override suspend fun chooseDirectory(title: String, start: FilePath?): FilePath? =
        ask(title, start?.path, emptyList(), "Directories".loc, Mode.DIRECTORY, multiple = false).firstOrNull()?.filePath

    private suspend fun ask(
        title: String, start: Path?, patterns: List<String>, description: String, mode: Mode, multiple: Boolean,
        scope: FilePlace? = null, name: String = "",
    ): List<Path> = one.withLock {
        val at = withContext(Dispatchers.IO) { FileBrowser.startDirectory(start, scope?.directory) }
        withContext(Dispatchers.Swing) {
            val answer = CompletableDeferred<List<Path>>()
            val browser = FileBrowser(at, patterns, multiple, scope?.directory, directoriesOnly = mode == Mode.DIRECTORY)
            asking = Asking(title, description, mode, browser, scope, answer, name)
            try {
                answer.await().also { chosen -> chosen.firstOrNull()?.let { FileBrowser.lastDirectory = if (mode == Mode.DIRECTORY) it else it.parent } }
            } finally {
                asking = null
            }
        }
    }

    /** The picker over the window, while it is asking; nothing otherwise. */
    @Composable
    fun Shown() {
        val now = asking ?: return
        val scope = rememberCoroutineScope()
        val keys = rememberUpdatedState { event: KeyEvent -> keyDown(event, now) { work -> scope.launch { work() } } }
        Popup(
            popupPositionProvider = WholeWindow,
            onDismissRequest = null,
            properties = PopupProperties(focusable = true),
            onPreviewKeyEvent = { event -> event.type == KeyEventType.KeyDown && keys.value(event) },
            // It is modal: what its fields leave reaches nothing behind it, not the window's own keys (undo, save, open).
            onKeyEvent = { true },
        ) {
            EditorTheme {
                Picker(now, places(), choose = { now.answer.complete(it) }, cancel = { now.answer.complete(emptyList()) })
            }
        }
    }

    /**
     * The picker's keys, ahead of the field that has the keyboard, as the system's own dialogs take them: Windows'
     * (Alt+D, F4 or Ctrl+L for the path, Alt+Up or Backspace up, Alt+Left and Alt+Right, F2 rename, F5, F6 between the
     * panes, Ctrl+Shift+N a new directory, Alt+ the buttons' letters: N the name, O Open, S Save, C Choose directory), GTK's on
     * Linux (Ctrl+L, Alt+Up, Alt+Down into the directory chosen, Alt+Home home, Ctrl+H hidden files) and macOS's
     * (Cmd+Shift+G the path, Cmd+Up, Cmd+Down, Cmd+[ and Cmd+], Cmd+Shift+H home, Cmd+Shift+D desktop, Cmd+Shift+O
     * documents, Cmd+Shift+L downloads, Cmd+Shift+N, Cmd+Shift+. hidden files). None of one system's keys means anything
     * else in another's dialog, so each system's work everywhere, and the tooltips name the system's own. The path field
     * and a name being renamed keep every key; the name field the text keys; a button with the keyboard Enter and Space;
     * Tab moves through them all. [later] runs what reads the disk, off the key's event.
     */
    private fun keyDown(event: KeyEvent, now: Asking, later: (suspend () -> Unit) -> Unit): Boolean {
        val browser = now.browser
        val pane = now.pane
        // F6 moves the keyboard on from wherever it is, a field being typed in too.
        if (event.key == Key.F6 && now.replacing == null) return true.also { now.focusing = cycle(now, if (event.isShiftPressed) -1 else 1) }
        if (pane == Pane.PATH || pane == Pane.RENAME) return false
        // Replacing a file is asked first: Alt+Y (or R) replaces; Enter, Escape or Alt+N keep it, as Windows' question does.
        // Alt with Ctrl is AltGr, which types letters: never a shortcut. On macOS, Option types letters too, and Cmd leads.
        val alt = event.isAltPressed && !event.isCtrlPressed && !MAC
        now.replacing?.let { file ->
            when {
                alt && (event.key == Key.Y || event.key == Key.R) -> now.answer.complete(listOf(file))
                event.key == Key.Escape || event.key == Key.Enter || event.key == Key.NumPadEnter || alt && event.key == Key.N -> keep(now)
                else -> return event.key != Key.Tab && pane != Pane.BUTTON
            }
            return true
        }
        val command = event.isMetaPressed
        val ctrl = event.isCtrlPressed
        val shift = event.isShiftPressed
        val rows = browser.shown
        val typing = pane == Pane.NAME || pane == Pane.SEARCH && browser.query.isNotEmpty()
        // On macOS, Cmd with an arrow moves the caret in a field being typed in, as every Mac field does.
        val directoryArrows = alt || command && !typing
        fun goTo(kind: SystemPlace.Kind) = later { withContext(Dispatchers.IO) { system.usual() }.firstOrNull { it.kind == kind }?.let { browser.go(it.directory) } }
        return when {
            event.key == Key.Escape -> true.also { if (pane == Pane.SEARCH && browser.query.isNotEmpty()) browser.search("") else now.answer.complete(emptyList()) }
            // The path, as text to type or paste a path into.
            (alt && event.key == Key.D) || event.key == Key.F4 || (ctrl && event.key == Key.L) || (command && shift && event.key == Key.G) -> true.also { now.focusing = Pane.PATH }
            alt && event.key == Key.N && now.mode == Mode.SAVE -> true.also { now.focusing = Pane.NAME }
            alt && event.key == Key.O && now.mode == Mode.OPEN -> true.also { confirm(now) }
            alt && event.key == Key.S && now.mode == Mode.SAVE -> true.also { later { save(now) } }
            alt && event.key == Key.C && now.mode == Mode.DIRECTORY -> true.also { confirm(now) }
            directoryArrows && event.key == Key.DirectionLeft || command && event.key == Key.LeftBracket -> true.also { browser.goBack() }
            directoryArrows && event.key == Key.DirectionRight || command && event.key == Key.RightBracket -> true.also { browser.goForward() }
            directoryArrows && event.key == Key.DirectionUp -> true.also { browser.goUp() }
            directoryArrows && event.key == Key.DirectionDown -> true.also { rows.getOrNull(browser.cursor)?.takeIf { it.dir }?.let { browser.go(it.path) } }
            now.scope == null && ((alt && event.key == Key.MoveHome) || (command && shift && event.key == Key.H)) -> true.also { goTo(SystemPlace.Kind.HOME) }
            now.scope == null && command && shift && event.key == Key.D -> true.also { goTo(SystemPlace.Kind.DESKTOP) }
            now.scope == null && command && shift && event.key == Key.O -> true.also { goTo(SystemPlace.Kind.DOCUMENTS) }
            now.scope == null && command && shift && event.key == Key.L -> true.also { goTo(SystemPlace.Kind.DOWNLOADS) }
            (ctrl || command) && shift && event.key == Key.N -> true.also { later { browser.newDirectory()?.let { now.renaming = it } } }
            (ctrl && event.key == Key.H) || (command && shift && event.key == Key.Period) -> true.also { browser.showHidden = !browser.showHidden }
            event.key == Key.F5 -> true.also { later { browser.refresh() } }
            // Kept to the project, files are renamed as assets are, in the editor's own browser, which mends what refers to them.
            event.key == Key.F2 && now.scope == null -> true.also { rows.getOrNull(browser.cursor)?.let { now.renaming = it.path } }
            // A path pasted where a name is searched for opens there, as a file copied in the file manager does.
            (ctrl || command) && event.key == Key.V && pane == Pane.SEARCH -> pasted(clipboard())?.let { path -> true.also { later { reveal(now, path) } } } ?: false
            pane == Pane.BUTTON -> false
            pane == Pane.PLACES -> placeKey(event, now)
            pane == Pane.NAME -> if (event.key == Key.Enter || event.key == Key.NumPadEnter) true.also { later { save(now) } } else false
            ctrl && event.key == Key.A && browser.multiple && browser.query.isEmpty() -> true.also { browser.selectAll() }
            event.key == Key.DirectionDown -> true.also { browser.move(1, shift) }
            event.key == Key.DirectionUp -> true.also { browser.move(-1, shift) }
            event.key == Key.PageDown -> true.also { browser.move(PAGE, shift) }
            event.key == Key.PageUp -> true.also { browser.move(-PAGE, shift) }
            event.key == Key.MoveHome && !typing -> true.also { browser.move(-rows.size, shift) }
            event.key == Key.MoveEnd && !typing -> true.also { browser.move(rows.size, shift) }
            event.key == Key.Backspace && !ctrl && !typing -> true.also { browser.goUp() }
            event.key == Key.Enter || event.key == Key.NumPadEnter -> true.also { enter(now) }
            else -> false
        }
    }

    /** Up, Down, Home, End and Enter down the side, while it has the keyboard. */
    private fun placeKey(event: KeyEvent, now: Asking): Boolean {
        val listed = now.side
        if (listed.isEmpty()) return false
        when (event.key) {
            Key.DirectionDown -> now.place = (now.place + 1).coerceAtMost(listed.lastIndex)
            Key.DirectionUp -> now.place = (now.place - 1).coerceAtLeast(0)
            Key.MoveHome -> now.place = 0
            Key.MoveEnd -> now.place = listed.lastIndex
            Key.Enter, Key.NumPadEnter, Key.Spacebar -> listed.getOrNull(now.place)?.let { now.browser.go(it) }
            else -> return false
        }
        return true
    }

    /** The pane F6 moves to from where the keyboard is, [by] one on or back: path, side, directory, then the name. */
    private fun cycle(now: Asking, by: Int): Pane {
        // Kept to the project, the side is its directories' tree, which the directory's own keys move through.
        val order = listOfNotNull(Pane.PATH, Pane.PLACES.takeIf { now.scope == null }, Pane.SEARCH, Pane.NAME.takeIf { now.mode == Mode.SAVE })
        val at = order.indexOf(if (now.pane == Pane.BUTTON || now.pane == Pane.RENAME) Pane.SEARCH else now.pane).coerceAtLeast(0)
        return order[(at + by + order.size) % order.size]
    }

    /** Enter in the directory's rows: a directory opens; a file is chosen, or, saving, named. */
    private fun enter(now: Asking) {
        val browser = now.browser
        val row = browser.shown.getOrNull(browser.cursor)
        when (now.mode) {
            Mode.OPEN -> {
                val chosen = if (row != null) browser.activate(browser.cursor) else browser.chosenFiles.takeIf { it.isNotEmpty() }
                if (chosen != null) now.answer.complete(chosen)
            }
            Mode.DIRECTORY -> if (row != null) browser.go(row.path) else confirm(now)
            Mode.SAVE -> when {
                row == null -> Unit
                row.dir -> browser.go(row.path)
                else -> {
                    now.give(row.name)
                    now.focusing = Pane.NAME
                }
            }
        }
    }

    /** The button that answers, pressed: Open the files chosen, or Choose directory the directory chosen or open. */
    private fun confirm(now: Asking) {
        val browser = now.browser
        when (now.mode) {
            Mode.OPEN -> {
                val chosen = browser.chosenFiles
                val under = browser.shown.getOrNull(browser.cursor)
                if (chosen.isNotEmpty()) now.answer.complete(chosen) else under?.takeIf { it.dir }?.let { browser.go(it.path) }
            }
            Mode.DIRECTORY -> chosenDirectory(browser)?.let { now.answer.complete(listOf(it)) }
            Mode.SAVE -> Unit
        }
    }

    /** The directory Choose directory takes: the one selected in the rows, else the one open; none for the drives' list. */
    private fun chosenDirectory(browser: FileBrowser): Path? = browser.shown.firstOrNull { it.dir && it.path in browser.selected }?.path ?: browser.dir

    /** Saves to the name given in the open directory, asking first where that would replace a file. */
    private suspend fun save(now: Asking) {
        val target = now.browser.saveTarget(now.name) ?: return
        val exists = withContext(Dispatchers.IO) { runCatching { target.isRegularFile() }.getOrDefault(false) }
        if (exists) now.replacing = target else now.answer.complete(listOf(target))
    }

    /** Answers the question of replacing a file with no: the name field has the keyboard again, to give another. */
    private fun keep(now: Asking) {
        now.replacing = null
        now.focusing = Pane.NAME
    }

    /** Shows [path], dropped or pasted: its directory, or the file in its directory, whose name saving then takes. */
    private suspend fun reveal(now: Asking, path: Path) {
        val file = now.browser.reveal(path)
        if (file != null && now.mode == Mode.SAVE) now.give(file.fileName.toString())
    }

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
    @Composable
    private fun Picker(now: Asking, given: List<FilePlace>, choose: (List<Path>) -> Unit, cancel: () -> Unit) {
        val browser = now.browser
        val colors = Theme.colors
        val scope = rememberCoroutineScope()
        LaunchedEffect(browser, browser.dir) {
            // A file asked about in another directory is not the one saving there would replace.
            now.replacing = null
            browser.load()
        }
        // It opens with the keyboard on its search, or saving on the name, its stem selected to type over.
        LaunchedEffect(now) { now.focusing = if (now.mode == Mode.SAVE) Pane.NAME else Pane.SEARCH }
        // Files and directories dropped from the file manager open where they are, as a path pasted does.
        val drops = remember(now) {
            object : DragAndDropTarget {
                override fun onDrop(event: DragAndDropEvent): Boolean {
                    val path = droppedPath(event.awtTransferable) ?: return false
                    scope.launch { reveal(now, path) }
                    return true
                }
            }
        }
        BoxWithConstraints(
            Modifier.fillMaxSize().background(colors.scrim).testTag("file picker").dragAndDropTarget(shouldStartDragAndDrop = { it.awtTransferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor) }, target = drops),
            contentAlignment = Alignment.Center,
        ) {
            val width = minOf(maxWidth - 48.dp, 1000.dp)
            val height = minOf(maxHeight - 48.dp, 640.dp)
            Column(
                Modifier.size(width, height).clip(Shape).background(colors.panel).border(1.dp, colors.borderStrong, Shape),
            ) {
                Row(Modifier.fillMaxWidth().height(40.dp).background(colors.header).padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (now.mode == Mode.SAVE) Icons.Save else Icons.Directory, tint = colors.accent, size = 16.dp)
                    Spacer(Modifier.width(8.dp))
                    Label(now.title, Modifier.weight(1f), style = Theme.type.heading)
                    IconButton(Icons.Close, "Cancel (Esc)".loc, onClick = cancel)
                }
                Separator()
                Toolbar(now) { typed ->
                    scope.launch {
                        val path = browser.typed(typed) ?: return@launch
                        if (now.mode == Mode.OPEN) choose(path) else reveal(now, path.single())
                    }
                }
                Separator()
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    val side = Modifier.width(196.dp).fillMaxHeight().background(colors.header)
                    // Kept within the project, its side is that directory's tree and nothing else.
                    if (now.scope != null) DirectoryTree(browser, now.scope, side) else Places(now, given, side)
                    Separator(vertical = true)
                    Rows(now, Modifier.weight(1f).fillMaxHeight(), choose)
                }
                Separator()
                Footer(now, choose, cancel)
            }
        }
    }

    /**
     * Keeps [now]'s pane as [pane] while what this modifies, or what is in it, has the keyboard, and gives [requester]
     * (that field's or pane's) the keyboard when F6 or a key asks for [pane].
     */
    @Composable
    private fun Modifier.pane(now: Asking, pane: Pane, requester: FocusRequester): Modifier {
        LaunchedEffect(now.focusing) {
            if (now.focusing == pane) {
                runCatching { requester.requestFocus() }
                now.focusing = null
            }
        }
        return onFocusChanged { if (it.hasFocus) now.pane = pane else if (now.pane == pane) now.pane = Pane.SEARCH }
    }

    @Composable
    private fun Toolbar(now: Asking, typed: (String) -> Unit) {
        val browser = now.browser
        val editingPath = now.pane == Pane.PATH || now.focusing == Pane.PATH
        val scope = rememberCoroutineScope()
        val pathField = remember { FocusRequester() }
        val search = remember { FocusRequester() }
        Row(Modifier.fillMaxWidth().height(Metrics.toolbarHeight).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            IconButton(Icons.Back, "Back ({keys})".loc("keys" to KEYS.back), enabled = browser.canGoBack) { browser.goBack() }
            IconButton(Icons.Forward, "Forward ({keys})".loc("keys" to KEYS.forward), enabled = browser.canGoForward) { browser.goForward() }
            IconButton(Icons.Up, "Up a directory ({keys})".loc("keys" to KEYS.up), enabled = browser.canGoUp) { browser.goUp() }
            Spacer(Modifier.width(4.dp))
            if (editingPath) {
                TextInput(
                    browser.dir?.toString().orEmpty(),
                    onCommit = { text ->
                        now.focusing = Pane.SEARCH
                        if (text != browser.dir?.toString().orEmpty()) typed(text)
                    },
                    Modifier.weight(1f).pane(now, Pane.PATH, pathField),
                    placeholder = "A directory or file".loc,
                    focusRequester = pathField,
                    leading = { Icon(Icons.Directory, size = 13.dp, tint = Theme.colors.textMuted) },
                    onEscape = { now.focusing = Pane.SEARCH },
                    selection = androidx.compose.ui.text.TextRange(0, browser.dir?.toString().orEmpty().length),
                )
            } else {
                PathSteps(browser, now.scope, Modifier.weight(1f)) { now.focusing = Pane.PATH }
            }
            Spacer(Modifier.width(4.dp))
            SearchField(browser.query, browser::search, Modifier.width(200.dp).pane(now, Pane.SEARCH, search), placeholder = "Search this directory".loc, focusRequester = search)
            Spacer(Modifier.width(2.dp))
            if (now.mode != Mode.OPEN) {
                IconButton(Icons.AddChild, "New directory ({keys})".loc("keys" to KEYS.newDirectory), enabled = browser.dir != null) {
                    scope.launch { browser.newDirectory()?.let { now.renaming = it } }
                }
            }
            IconButton(if (browser.showHidden) Icons.Eye else Icons.EyeOff, if (browser.showHidden) "Hide hidden files ({keys})".loc("keys" to KEYS.hidden) else "Show hidden files ({keys})".loc("keys" to KEYS.hidden), selected = browser.showHidden) {
                browser.showHidden = !browser.showHidden
            }
            IconButton(Icons.Refresh, "Read the directory again (F5)".loc) { scope.launch { browser.refresh() } }
        }
    }

    /** The open directory's path, each directory in it a step to open; a click past the last edits the path as text. */
    @Composable
    private fun PathSteps(browser: FileBrowser, scope: FilePlace?, modifier: Modifier, edit: () -> Unit) {
        val colors = Theme.colors
        val scroll = rememberScrollState()
        val directory = browser.dir
        val steps = remember(directory, scope) { steps(directory, browser.root, scope?.name) }
        // A long path shows its end, the directory open, as the field scrolls to it.
        LaunchedEffect(steps) { scroll.scrollTo(scroll.maxValue) }
        Row(
            modifier.height(Metrics.fieldHeight + 2.dp).clip(Shape).background(colors.field).border(1.dp, colors.border, Shape)
                .clickable(onClick = edit).pointerHoverIcon(PointerIcon.Text).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f, fill = false).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
                if (scope == null) Step(Icons.Drive, "This computer".loc, directory == null) { browser.go(null) }
                for ((index, step) in steps.withIndex()) {
                    if (scope == null || index > 0) Icon(Icons.ChevronRight, tint = colors.textMuted, size = 12.dp)
                    Step(null, step.second, index == steps.lastIndex) { browser.go(step.first) }
                }
            }
            Spacer(Modifier.weight(1f, fill = true).fillMaxHeight())
        }
    }

    @Composable
    private fun Step(icon: ImageVector?, name: String, last: Boolean, open: () -> Unit) {
        val hover = rememberHover()
        val colors = Theme.colors
        Row(
            Modifier.height(Metrics.fieldHeight - 2.dp).clip(Shape).background(if (hover.hovered) colors.hover else Color.Transparent)
                .hoverable(hover.source).clickable(hover.source, indication = null, onClick = open).pointerHoverIcon(PointerIcon.Hand)
                .padding(horizontal = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, tint = colors.textSecondary, size = 13.dp)
            else Label(name, style = Theme.type.label, color = if (last) colors.text else colors.textSecondary)
        }
    }

    @Composable
    private fun Places(now: Asking, given: List<FilePlace>, modifier: Modifier) {
        val browser = now.browser
        // The system's places, looked at once, off the interface's thread: home's directories, then the volumes mounted.
        val usual by produceState(emptyList<SystemPlace>()) { value = withContext(Dispatchers.IO) { runCatching { system.usual() }.getOrDefault(emptyList()) } }
        val volumes by produceState(emptyList<SystemPlace>()) { value = withContext(Dispatchers.IO) { runCatching { system.volumes() }.getOrDefault(emptyList()) } }
        val groups = listOf(
            "Project".loc to given.map { Triple(it.icon, it.name, it.directory) },
            "Places".loc to usual.map { Triple(iconOf(it.kind), it.name, it.directory) },
            "Drives".loc to volumes.filter { it.kind == SystemPlace.Kind.DRIVE }.map { Triple(Icons.Drive, it.name, it.directory) },
            "Removable".loc to volumes.filter { it.kind == SystemPlace.Kind.REMOVABLE }.map { Triple(Icons.Drive, it.name, it.directory) },
            "Network".loc to volumes.filter { it.kind == SystemPlace.Kind.NETWORK }.map { Triple(Icons.Link, it.name, it.directory) },
        ).filter { it.second.isNotEmpty() }
        val listed = groups.flatMap { group -> group.second.map { it.third } }
        LaunchedEffect(listed) { now.side = listed }
        val keyed = now.pane == Pane.PLACES
        val requester = remember { FocusRequester() }
        // The side takes the keyboard by F6 or Tab, its keys then moving through the places ([placeKey]).
        LaunchedEffect(keyed) { if (keyed && now.place < 0) now.place = listed.indexOf(browser.dir).coerceAtLeast(0) }
        ScrollColumn(
            modifier.pane(now, Pane.PLACES, requester).focusRequester(requester).focusable().testTag("places"),
            contentModifier = Modifier.padding(6.dp),
        ) {
            var index = 0
            for ((heading, rows) in groups) {
                if (index > 0) Spacer(Modifier.height(8.dp))
                Heading(heading)
                for ((icon, name, directory) in rows) {
                    val at = index++
                    PlaceRow(icon, name, browser.dir == directory, keyed && now.place == at) {
                        now.place = at
                        browser.go(directory)
                    }
                }
            }
        }
    }

    /**
     * [scope]'s directories as a tree, the directory open chosen in it and the directories down to it open: a click opens a directory
     * in the list and opens it in the tree, the arrow beside it opens or closes it alone. Each directory's directories are read
     * off the interface's thread as it first opens.
     */
    @Composable
    private fun DirectoryTree(browser: FileBrowser, scope: FilePlace, modifier: Modifier) {
        val colors = Theme.colors
        val root = browser.root ?: return
        val children = remember(root) { androidx.compose.runtime.mutableStateMapOf<Path, List<Path>>() }
        val open = remember(root) { androidx.compose.runtime.mutableStateMapOf(root to true) }
        // The directories down to the one open, opened as it changes, so it always shows in the tree.
        LaunchedEffect(browser.dir) {
            var at = browser.dir
            while (at != null && at.startsWith(root)) {
                open[at] = true
                at = at.parent
            }
        }
        val rows = remember(root) { androidx.compose.runtime.derivedStateOf { treeRows(root, children, open) } }.value
        val list = rememberLazyListState()
        // Room for arrows only where a directory has others in it, or is not read yet.
        val arrows = rows.any { (directory, _) -> children[directory]?.isEmpty() != true }
        Box(modifier) {
            LazyColumn(Modifier.fillMaxSize().middleButtonAutoScroll(list).padding(vertical = 6.dp), state = list) {
                itemsIndexed(rows, key = { _, row -> row.first.toString() }) { _, (directory, depth) ->
                    val expanded = open[directory] == true
                    if (expanded && directory !in children) {
                        LaunchedEffect(directory) { children[directory] = withContext(Dispatchers.IO) { FileBrowser.directories(directory) } }
                    }
                    val known = children[directory]
                    TreeRow(
                        directory, if (depth == 0) scope.name else directory.fileName.toString(), if (depth == 0) scope.icon else Icons.Directory, depth,
                        here = browser.dir == directory, expanded = expanded, leaf = known != null && known.isEmpty(), arrows = arrows,
                        toggle = { open[directory] = !expanded },
                        choose = {
                            browser.go(directory)
                            open[directory] = true
                        },
                    )
                }
            }
            ListScrollbar(list)
        }
    }

    @Composable
    private fun TreeRow(directory: Path, name: String, icon: ImageVector, depth: Int, here: Boolean, expanded: Boolean, leaf: Boolean, arrows: Boolean, toggle: () -> Unit, choose: () -> Unit) {
        val hover = rememberHover()
        val colors = Theme.colors
        Row(
            Modifier.fillMaxWidth().height(Metrics.rowHeight).padding(horizontal = 6.dp).clip(Shape)
                .background(if (here) colors.selection else if (hover.hovered) colors.hover else Color.Transparent)
                .hoverable(hover.source).clickable(hover.source, indication = null, onClick = choose).pointerHoverIcon(PointerIcon.Hand)
                .testTag("directory ${directory.fileName ?: directory}")
                .padding(start = (depth * 12).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (arrows) Box(Modifier.size(18.dp).clickable(enabled = !leaf, onClick = toggle), contentAlignment = Alignment.Center) {
                if (!leaf) Icon(if (expanded) Icons.ChevronDown else Icons.ChevronRight, tint = colors.textMuted, size = 11.dp)
            }
            Icon(icon, tint = if (here) colors.accent else colors.textSecondary, size = 15.dp)
            Spacer(Modifier.width(7.dp))
            Label(name, color = if (here) colors.text else colors.textSecondary)
        }
    }

    @Composable
    private fun Heading(text: String) {
        Label(text, Modifier.padding(start = 6.dp, top = 2.dp, bottom = 4.dp), style = Theme.type.small, color = Theme.colors.textMuted)
    }

    @Composable
    private fun PlaceRow(icon: ImageVector, name: String, here: Boolean, keyed: Boolean, open: () -> Unit) {
        val hover = rememberHover()
        val colors = Theme.colors
        Row(
            Modifier.fillMaxWidth().height(Metrics.rowHeight).clip(Shape)
                .background(if (here) colors.selection else if (hover.hovered) colors.hover else Color.Transparent)
                .let { if (keyed) it.border(1.dp, colors.accent, Shape) else it }
                .hoverable(hover.source).clickable(hover.source, indication = null, onClick = open).pointerHoverIcon(PointerIcon.Hand)
                .testTag("place $name")
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, tint = if (here) colors.accent else colors.textSecondary, size = 15.dp)
            Spacer(Modifier.width(8.dp))
            Label(name, color = if (here) colors.text else colors.textSecondary)
        }
    }

    @Composable
    private fun Rows(now: Asking, modifier: Modifier, choose: (List<Path>) -> Unit) {
        val browser = now.browser
        val colors = Theme.colors
        val scope = rememberCoroutineScope()
        val rows = browser.shown
        val list = rememberLazyListState()
        LaunchedEffect(browser.dir) { list.scrollToItem(0) }
        LaunchedEffect(browser.cursor, rows) {
            // The row the keys moved to stays in view.
            val cursor = browser.cursor
            val visible = list.layoutInfo.visibleItemsInfo
            if (cursor < 0 || visible.isEmpty()) return@LaunchedEffect
            if (cursor <= visible.first().index) list.scrollToItem(cursor)
            else if (cursor >= visible.last().index) list.scrollToItem(maxOf(0, cursor - visible.size + 2))
        }
        Column(modifier) {
            Row(Modifier.fillMaxWidth().height(26.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                SortHeader(browser, FileSort.NAME, "Name".loc, Modifier.weight(1f).padding(start = 22.dp))
                SortHeader(browser, FileSort.MODIFIED, "Modified".loc, Modifier.width(DATE_WIDTH))
                SortHeader(browser, FileSort.SIZE, "Size".loc, Modifier.width(SIZE_WIDTH), end = true)
            }
            Separator()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(Modifier.fillMaxSize().middleButtonAutoScroll(list), state = list) {
                    itemsIndexed(rows, key = { _, row -> row.path.toString() }) { index, row ->
                        FileRow(
                            now, row, row.path in browser.selected, index == browser.cursor,
                            click = { ctrl, shift ->
                                browser.click(index, ctrl, shift)
                                // Saving, a file clicked gives its name, to save over it or name the new one like it.
                                if (now.mode == Mode.SAVE && !row.dir) now.give(row.name)
                            },
                            activate = {
                                when {
                                    now.mode == Mode.OPEN -> browser.activate(index)?.let(choose)
                                    row.dir -> browser.go(row.path)
                                    now.mode == Mode.SAVE -> {
                                        now.give(row.name)
                                        scope.launch { save(now) }
                                    }
                                }
                            },
                        )
                    }
                }
                ListScrollbar(list)
                // Said only once reading has taken a moment, so a quick directory never flickers.
                var slow by remember(browser.dir) { mutableStateOf(false) }
                LaunchedEffect(browser.dir) {
                    delay(SLOW_MILLIS)
                    slow = true
                }
                val empty = when {
                    browser.problem != null -> browser.problem
                    browser.loading -> if (slow) "Reading the directory…".loc else null
                    rows.isNotEmpty() -> null
                    browser.query.isNotBlank() -> "Nothing here is named like “{query}”".loc("query" to browser.query.trim())
                    browser.entries.isEmpty() -> "This directory is empty".loc
                    !browser.allFiles -> "No {types} files here".loc("types" to browser.patterns.joinToString(", "))
                    else -> "Only hidden files are here".loc
                }
                if (empty != null) {
                    Label(
                        empty, Modifier.align(Alignment.Center).padding(24.dp),
                        color = if (browser.problem != null) colors.warning else colors.textMuted, maxLines = 3,
                    )
                }
            }
        }
    }

    @Composable
    private fun SortHeader(browser: FileBrowser, by: FileSort, title: String, modifier: Modifier, end: Boolean = false) {
        val hover = rememberHover()
        val colors = Theme.colors
        val sorted = browser.sort == by
        Row(
            modifier.fillMaxHeight().hoverable(hover.source).clickable(hover.source, indication = null) { browser.sortBy(by) }.pointerHoverIcon(PointerIcon.Hand),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (end) Arrangement.End else Arrangement.Start,
        ) {
            Label(title, style = Theme.type.small, color = if (sorted || hover.hovered) colors.text else colors.textMuted)
            if (sorted) {
                Spacer(Modifier.width(3.dp))
                Icon(Icons.ChevronDown, tint = colors.textSecondary, size = 11.dp, modifier = if (browser.descending) Modifier else Modifier.rotate(180f))
            }
        }
    }

    @Composable
    private fun FileRow(now: Asking, row: FileEntry, selected: Boolean, cursor: Boolean, click: (ctrl: Boolean, shift: Boolean) -> Unit, activate: () -> Unit) {
        val hover = rememberHover()
        val colors = Theme.colors
        val currentClick by rememberUpdatedState(click)
        val currentActivate by rememberUpdatedState(activate)
        Row(
            Modifier.fillMaxWidth().height(Metrics.rowHeight).padding(horizontal = 4.dp).clip(Shape)
                .background(if (selected) colors.selection else if (hover.hovered) colors.hover else Color.Transparent)
                .let { if (cursor && !selected) it.border(1.dp, colors.borderStrong, Shape) else it }
                .hoverable(hover.source)
                .pointerInput(row.path) {
                    // When this row was last pressed, if it was: pressed again soon after, it opens. Never pressed is no
                    // time at all, not 0: a clock that starts near 0, as a test's does, would take a first press for a second.
                    var last: Long? = null
                    awaitEachGesture {
                        val (event, down) = awaitPress()
                        if (!event.buttons.isPrimaryPressed) return@awaitEachGesture
                        down.consume()
                        val ctrl = event.keyboardModifiers.isCtrlPressed
                        val shift = event.keyboardModifiers.isShiftPressed
                        val previous = last
                        if (!ctrl && !shift && previous != null && down.uptimeMillis - previous < viewConfiguration.doubleTapTimeoutMillis) {
                            last = null
                            currentActivate()
                        } else {
                            last = down.uptimeMillis
                            currentClick(ctrl, shift)
                        }
                    }
                }
                .testTag("file ${row.name}")
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(iconOf(row, kinds), tint = if (row.dir) colors.accent else colors.textSecondary, size = 15.dp)
            Spacer(Modifier.width(7.dp))
            if (now.renaming == row.path) {
                // F2: the name typed over, its extension kept out of the selection, as the file manager renames.
                val scope = rememberCoroutineScope()
                val requester = remember { FocusRequester() }
                val stem = if (row.dir) row.name.length else row.name.lastIndexOf('.').takeIf { it > 0 } ?: row.name.length
                TextInput(
                    row.name,
                    onCommit = { name ->
                        scope.launch {
                            now.browser.problem = now.browser.rename(row.path, name)
                            now.renaming = null
                            now.focusing = Pane.SEARCH
                        }
                    },
                    Modifier.weight(1f).pane(now, Pane.RENAME, requester),
                    focusRequester = requester,
                    selection = androidx.compose.ui.text.TextRange(0, stem),
                    autoFocus = true,
                    onEscape = {
                        now.renaming = null
                        now.focusing = Pane.SEARCH
                    },
                )
            } else {
                Label(row.name, Modifier.weight(1f), color = if (row.hidden) colors.textMuted else colors.text)
            }
            Label(if (row.modified > 0) DATES.format(Instant.ofEpochMilli(row.modified)) else "", Modifier.width(DATE_WIDTH), style = Theme.type.small, color = colors.textMuted)
            Label(if (row.dir) "" else sizeOf(row.size), Modifier.width(SIZE_WIDTH), style = Theme.type.small.copy(textAlign = TextAlign.End), color = colors.textMuted)
        }
    }

    @Composable
    private fun Footer(now: Asking, choose: (List<Path>) -> Unit, cancel: () -> Unit) {
        val browser = now.browser
        val colors = Theme.colors
        val scope = rememberCoroutineScope()
        val replacing = now.replacing
        // A button with the keyboard takes Enter and Space, as any button does.
        val button = Modifier.onFocusChanged { if (it.hasFocus) now.pane = Pane.BUTTON else if (now.pane == Pane.BUTTON) now.pane = Pane.SEARCH }
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (replacing != null) {
                Icon(Icons.Warning, tint = colors.warning, size = 15.dp)
                Label("{file} is already there. Replace it?".loc("file" to replacing.fileName), Modifier.weight(1f).testTag("replace question"))
                Button("Keep it".loc, button) { keep(now) }
                Button("Replace".loc, button, primary = true) { choose(listOf(replacing)) }
                return@Row
            }
            when (now.mode) {
                Mode.OPEN -> {
                    val chosen = browser.chosenFiles
                    val under = browser.shown.getOrNull(browser.cursor)
                    val said = when {
                        chosen.size == 1 -> chosen.single().fileName.toString()
                        chosen.size > 1 -> "{count} file".loc(chosen.size, "{count} files")
                        else -> if (browser.multiple) "Choose files, Ctrl or Shift for more than one".loc else "Choose a file".loc
                    }
                    Label(said, Modifier.weight(1f), color = if (chosen.isEmpty()) colors.textMuted else colors.text)
                    Types(now)
                    Button("Cancel".loc, button, onClick = cancel)
                    Button("Open".loc, button, primary = true, enabled = chosen.isNotEmpty() || under?.dir == true) { confirm(now) }
                }
                Mode.SAVE -> {
                    Label("File name".loc, style = Theme.type.label, color = colors.textSecondary)
                    val requester = remember { FocusRequester() }
                    val given = now.given
                    val stem = given.lastIndexOf('.').takeIf { it > 0 } ?: given.length
                    // The field keeps what is typed as its own draft: given back on every key, its selection would be
                    // put back too, and the next key would type over the last.
                    TextInput(
                        given, onCommit = { now.name = it }, Modifier.weight(1f).pane(now, Pane.NAME, requester).testTag("file name"),
                        focusRequester = requester, placeholder = "Name the file".loc,
                        selection = androidx.compose.ui.text.TextRange(0, stem),
                        onDraft = {
                            // A name typed anew is not the one asked about.
                            if (it != now.name) {
                                now.name = it
                                now.replacing = null
                            }
                        },
                    )
                    Types(now)
                    Button("Cancel".loc, button, onClick = cancel)
                    Button("Save".loc, button, primary = true, enabled = now.name.isNotBlank()) { scope.launch { save(now) } }
                }
                Mode.DIRECTORY -> {
                    val directory = chosenDirectory(browser)
                    Label(directory?.let { "Choose {directory}".loc("directory" to (it.fileName ?: it)) } ?: "Open a drive to choose a directory in it".loc, Modifier.weight(1f), color = if (directory == null) colors.textMuted else colors.text)
                    Button("Cancel".loc, button, onClick = cancel)
                    Button("Choose directory".loc, button, primary = true, enabled = directory != null) { confirm(now) }
                }
            }
        }
    }

    /** Which files show: those the question asks for, or all. */
    @Composable
    private fun Types(now: Asking) {
        val browser = now.browser
        if (browser.patterns.isEmpty()) return
        val only = "${now.description} (${browser.patterns.joinToString(", ")})"
        Dropdown(browser.allFiles, listOf(false, true), { if (it) "All files".loc else only }, { browser.allFiles = it }, Modifier.width(240.dp))
    }

    private companion object {
        /** Rows Page Up and Page Down move. */
        const val PAGE = 12

        /** How long a directory reads before the picker says it is reading, in ms. */
        const val SLOW_MILLIS = 150L

        val DATE_WIDTH: Dp = 132.dp
        val SIZE_WIDTH: Dp = 72.dp

        val DATES: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())

        /** Lies over the whole window it is asked from. */
        val WholeWindow = object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) = IntOffset.Zero
        }

        /**
         * [directory]'s steps from its drive down, or from [root] down, named [rootName], where it is kept within one; each
         * the directory it opens and its name; none for the drives.
         */
        fun steps(directory: Path?, root: Path? = null, rootName: String? = null): List<Pair<Path, String>> {
            directory ?: return emptyList()
            if (root != null && directory.startsWith(root)) {
                var at: Path = root
                return listOf(root to (rootName ?: root.fileName?.toString() ?: root.toString())) + root.relativize(directory).filter { it.toString().isNotEmpty() }.map { name ->
                    at = at.resolve(name)
                    at to name.toString()
                }
            }
            val root = directory.root ?: return listOf(directory to directory.toString())
            val steps = mutableListOf(root to root.toString().removeSuffix("\\").removeSuffix("/").ifEmpty { "/" })
            var at = root
            for (name in directory) {
                at = at.resolve(name)
                steps += at to name.toString()
            }
            return steps
        }

        /** The tree's rows from [root] down: each directory shown and how deep it is, the directories of each open one under it. */
        fun treeRows(root: Path, children: Map<Path, List<Path>>, open: Map<Path, Boolean>): List<Pair<Path, Int>> = buildList {
            fun walk(directory: Path, depth: Int) {
                add(directory to depth)
                if (open[directory] == true) children[directory]?.forEach { walk(it, depth + 1) }
            }
            walk(root, 0)
        }

        fun iconOf(kind: SystemPlace.Kind): ImageVector = when (kind) {
            SystemPlace.Kind.HOME -> Icons.Home
            SystemPlace.Kind.DOCUMENTS -> Icons.File
            SystemPlace.Kind.DOWNLOADS -> Icons.Import
            SystemPlace.Kind.PICTURES -> Icons.Texture
            SystemPlace.Kind.MUSIC -> Icons.Music
            SystemPlace.Kind.VIDEOS -> Icons.Camera
            SystemPlace.Kind.DRIVE, SystemPlace.Kind.REMOVABLE -> Icons.Drive
            SystemPlace.Kind.NETWORK -> Icons.Link
            SystemPlace.Kind.DESKTOP -> Icons.Directory
        }

        /**
         * [text] as a path given whole, as one pasted or dropped is: absolute (`C:\Games`, `/home/me`, `\\\\server\\share`)
         * or from home (`~/Games`); null for text that names no path, which is searched for as typed.
         */
        fun pathOf(text: String): Path? {
            val trimmed = text.trim().removeSurrounding("\"")
            if (trimmed.isEmpty() || '\n' in trimmed) return null
            val home = System.getProperty("user.home")
            val expanded = if (trimmed == "~" || trimmed.startsWith("~/") || trimmed.startsWith("~\\")) home + trimmed.substring(1) else trimmed
            val path = runCatching { Path.of(expanded) }.getOrNull() ?: return null
            return path.takeIf { it.isAbsolute }?.normalize()
        }

        /** The first file or directory a drop or a copy from the file manager holds. */
        fun droppedPath(transferable: java.awt.datatransfer.Transferable): Path? = runCatching {
            (transferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<*>)?.filterIsInstance<java.io.File>()?.firstOrNull()?.toPath()
        }.getOrNull()

        /** A path on the clipboard: a file copied in the file manager, or text naming one whole; null for anything else. */
        fun pasted(clipboard: java.awt.datatransfer.Clipboard): Path? = runCatching {
            if (clipboard.isDataFlavorAvailable(DataFlavor.javaFileListFlavor)) return@runCatching droppedPath(clipboard.getContents(null))
            (clipboard.getData(DataFlavor.stringFlavor) as? String)?.let(::pathOf)
        }.getOrNull()

        /** The keys the tooltips name, as this system's own dialog has them ([keyDown] takes every system's). */
        val KEYS: PickerKeys = PickerKeys.of(System.getProperty("os.name").orEmpty())

        /** Whether this is macOS, whose dialogs take Cmd where the others take Alt, and leave Option to type letters. */
        private val MAC = System.getProperty("os.name").orEmpty().startsWith("Mac")

        fun sizeOf(bytes: Long): String = when {
            bytes < 0 -> ""
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "${(bytes + 1023) / 1024} KB"
            bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
            else -> "%.1f GB".format(bytes / (1024.0 * 1024 * 1024))
        }

        fun iconOf(row: FileEntry, kinds: Map<String, ImageVector>): ImageVector {
            if (row.dir) return if (row.path.parent == null) Icons.Drive else Icons.Directory
            val extension = row.name.substringAfterLast('.', "").lowercase()
            kinds[extension]?.let { return it }
            return when (extension) {
                "png", "jpg", "jpeg", "tga", "exr", "hdr", "bmp", "ktx2", "dds", "webp" -> Icons.Texture
                "gltf", "glb", "fbx", "obj" -> Icons.Model
                "wav", "ogg", "mp3", "flac" -> Icons.Sound
                "kt", "kts", "java", "json", "jsonc", "toml", "yaml", "yml", "xml", "icls" -> Icons.Code
                "slang", "msl", "ksl", "hlsl", "glsl" -> Icons.Shader
                "env" -> Icons.Scene
                "ttf", "otf" -> Icons.Font
                else -> Icons.File
            }
        }
    }
}

/** The keys a file picker's tooltips name, as each system's own file dialog has them. */
class PickerKeys(val back: String, val forward: String, val up: String, val newDirectory: String, val hidden: String, val path: String) {
    companion object {
        fun of(os: String): PickerKeys = when {
            os.startsWith("Windows") -> PickerKeys("Alt+Left", "Alt+Right", "Alt+Up", "Ctrl+Shift+N", "Ctrl+H", "Alt+D")
            os.startsWith("Mac") -> PickerKeys("Cmd+[", "Cmd+]", "Cmd+Up", "Cmd+Shift+N", "Cmd+Shift+.", "Cmd+Shift+G")
            else -> PickerKeys("Alt+Left", "Alt+Right", "Alt+Up", "Ctrl+Shift+N", "Ctrl+H", "Ctrl+L")
        }
    }
}
