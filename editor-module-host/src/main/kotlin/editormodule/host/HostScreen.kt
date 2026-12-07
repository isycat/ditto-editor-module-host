package editormodule.host

import toolkit.text.SourceText
import toolkit.text.tr
import toolkit.ui.ChromeBar
import toolkit.ui.ProblemBar
import toolkit.ui.StartTab
import toolkit.ui.follow
import androidx.compose.foundation.background
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowState
import editormodule.Command
import editormodule.extension.EditorDocument
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.MenuItem
import toolkit.ui.PopupMenu
import toolkit.ui.SearchKind
import toolkit.appshell.keys.localSearchables
import toolkit.ui.SearchResult
import toolkit.ui.Theme
import toolkit.ui.Tip
import java.awt.event.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.type
import toolkit.appshell.keys.Keymap
import editormodule.app.SHOW_IN_FILE_MANAGER
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import kotlin.math.roundToInt
import toolkit.ui.awaitPress
import java.nio.file.Path
import kotlin.io.path.name

/**
 * A program's window below its title bar, as every program on the host has it: the tab bar, which on Windows is the
 * title bar too ([window] given once its caption came off), with the program's menu behind the hamburger, a tab for each
 * document open and its unsaved mark, quick search and the front document's undo and redo; below it the document in
 * front, or the program's start; and across its top, what went wrong last, until it is put away.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun HostScreen(
    state: HostDocuments,
    program: EditorProgram,
    window: java.awt.Window?,
    windowState: WindowState,
    onSearch: () -> Unit,
    searching: Boolean = false,
    /** The window beside the main one this is, holding tabs dragged out to it; null for the main one. */
    torn: toolkit.ui.TabWindow<EditorDocument>? = null,
) {
    val settings = state.settings
    val keymap = settings.keymap
    val front = state.frontOf(torn)
    val documents = state.documentsIn(torn)
    // Files dropped on the window from the system's file manager open as Open opens them: the program's own files and those it
    // brings in, the rest passed over.
    val dropped = remember(state) {
        object : androidx.compose.ui.draganddrop.DragAndDropTarget {
            override fun onDrop(event: androidx.compose.ui.draganddrop.DragAndDropEvent): Boolean {
                val drop = event.nativeEvent as? java.awt.dnd.DropTargetDropEvent ?: return false
                if (!drop.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) return false
                drop.acceptDrop(java.awt.dnd.DnDConstants.ACTION_COPY)
                @Suppress("UNCHECKED_CAST")
                val files = (drop.transferable.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as List<java.io.File>).map { it.toPath() }
                return state.openDropped(files) > 0
            }
        }
    }
    // The tabs drag along the bar to a new order; pulled off it, into another of the program's windows let go on its bar,
    // or a window of their own where they are let go.
    val strip = toolkit.ui.rememberTabStrip(
        documents,
        family = state,
        onReceive = { key, index -> state.moveInto(key as EditorDocument, torn, index).let { true } },
        onLetGo = { letGo -> state.tearOff(letGo.key as EditorDocument, letGo.screen) },
    ) { key, order -> state.documents.follow(order.filterIsInstance<EditorDocument>(), key as EditorDocument) }
    // Documents save by themselves where Preferences say so: as the window loses the keyboard, as another document comes
    // forward, and once edits have rested.
    if (torn == null) {
        val focused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
        androidx.compose.runtime.LaunchedEffect(focused) { if (!focused) state.autoSave() }
        androidx.compose.runtime.LaunchedEffect(front) { state.autoSave() }
        androidx.compose.runtime.LaunchedEffect(state) {
            var seen = state.editsMade()
            var quiet = 0L
            while (true) {
                kotlinx.coroutines.delay(500)
                val now = state.editsMade()
                if (now != seen) {
                    seen = now
                    quiet = 0
                } else if (state.documents.any { it.dirty }) {
                    quiet += 500
                    if (quiet >= toolkit.ui.AutoSave.idleSeconds * 1000L) {
                        state.autoSave()
                        quiet = 0
                    }
                }
            }
        }
    }
    // What the program's modules say went wrong (a file that could not be made, a build that could not be read) shows as
    // the host's own problems do, the latest across the top, from the moment the window shows, where the program asks.
    if (torn == null && program.showsWarnings) androidx.compose.runtime.LaunchedEffect(state) {
        // The log folds a repeat into its last entry, a new entry each time, and drops its oldest when full: what is
        // new is what comes after the last entry seen, or, where that is gone, the last entry.
        var seen = state.log.entries.lastOrNull()
        androidx.compose.runtime.snapshotFlow { state.log.entries }.collect { entries ->
            val after = entries.indexOfLast { it === seen }.let { if (it >= 0) it + 1 else entries.size - 1 }.coerceAtLeast(0)
            val said = entries.drop(after).lastOrNull { it.level != editormodule.Log.Level.INFO }
            seen = entries.lastOrNull()
            if (said != null) state.problem = said.message
        }
    }
    Column(
        Modifier.fillMaxSize().background(Theme.colors.window).dragAndDropTarget(shouldStartDragAndDrop = { true }, target = dropped)
            .onPreviewKeyEvent { swallowsChordSpace(keymap, it) },
    ) {
        ChromeBar(
            window, windowState, state.workspace?.fileName?.toString() ?: hostTitle(program), settings.wideWindowButtons,
            menu = { HostMenu(state, hostMenu(state, program, onSearch)) },
            tabs = {
                for (document in documents) key(document) {
                    DocumentTab(
                        document.title, document.icon ?: program.icon ?: Icons.File, front === document, document.tip,
                        dirty = state.unsaved(document), onClose = { state.close(document) }, strip = strip, key = document,
                        menuItems = { documentMenu(state, document) }, preview = state.previews(document),
                    ) { state.show(document) }
                }
                // A file still opening, as a tab saying so, where its document will show.
                if (torn == null) for (file in state.opening.toList()) key(file) {
                    DocumentTab(tr("Opening {file}…", "file" to file.fileName), program.icon ?: Icons.File, false, file.toString()) {}
                }
            },
            actions = {
                Tip(tr("Search commands and files")) { toolkit.ui.SearchPill(keymap.label(Command.QUICK_SEARCH), hidden = searching, onClick = onSearch) }
                Spacer(Modifier.width(6.dp))
                toolkit.appshell.jobs.JobsSign()
                Spacer(Modifier.width(2.dp))
                // The buttons follow the front document's edits, as its tab's mark does.
                front?.dirty
                UndoButtons(front?.undo, keymap) { command -> perform(state, command) }
            },
            icon = program.icon,
            iconTint = program.accent,
            // The start, where a new document begins, as New shows it: the first tab, always there, lit while in front.
            startTab = StartTab(withKeys(tr("Start: a new document, or one to open"), Command.NEW, keymap), shown = front == null) {
                state.active = torn
                state.showStart()
            },
            strip = strip,
            onClose = state::quit,
        )
        // The offer to open the program's files, across the top of the main window.
        if (torn == null) state.fileTypes?.let { offer -> toolkit.appshell.FileTypesBar(offer) { lines -> lines.forEach(state.log::info) } }
        val middle: @Composable () -> Unit = {
            Box(Modifier.fillMaxSize()) {
                // Each document in a composition of its own: what it remembers, a view's own window among it, is its own,
                // never the document shown before it in the same place.
                if (front != null) key(front) { front.Content(Modifier.fillMaxSize()) } else program.start(state)
                state.problem?.let { problem -> ProblemBar(problem, Modifier.align(Alignment.TopCenter)) { state.problem = null } }
                if (torn == null && state.leftUnsaved.isNotEmpty() && state.problem == null) LeftUnsavedBar(state, Modifier.align(Alignment.TopCenter))
            }
        }
        // The main window's documents with the modules' panels docked round them; a window tabs were dragged out to, its
        // documents alone.
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (torn == null && state.docks.panels.isNotEmpty()) {
                val geometry = remember(state) { DockGeometry<HostPanel>() }
                Column(Modifier.fillMaxSize()) {
                    DockedPanels(state.docks, geometry, centre = middle) { panel -> panel.panel.Content(state.panelPlace, Modifier.fillMaxSize()) }
                }
                DockDropHighlight(state.docks, geometry)
            } else {
                middle()
            }
            // What the modules draw over the main window, whichever of their panels show (EditorExtensionHost.layer).
            if (torn == null) for (layer in state.extensions.layers) layer(state.panelPlace)
        }
    }
}

/**
 * The window's title: the program's name, after the folder it works in where it works in one ([HostDocuments.workspace]),
 * the same whatever is in front, so the title bar never changes its size; the tabs name the documents, each with its
 * unsaved mark.
 */
fun hostTitle(program: EditorProgram, workspace: Path? = null): String = toolkit.appshell.windowTitle(program.name, workspace?.fileName?.toString())

/** Work the program's last run left unsaved as it ended, crashed or killed: what it is, and whether to open it or let it go. */
@Composable
private fun LeftUnsavedBar(state: HostDocuments, modifier: Modifier) {
    val left = state.leftUnsaved
    Row(
        modifier.padding(top = 10.dp).background(Theme.colors.panelRaised).padding(start = 14.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        toolkit.ui.Icon(Icons.Warning, tint = Theme.colors.warning)
        Spacer(Modifier.width(8.dp))
        val said = if (left.size == 1) {
            tr("{file} had changes not saved when {program} last ended.", "file" to left[0].title, "program" to state.programName)
        } else {
            tr("{count} {files} had changes not saved when {program} last ended.", "{count} {files} had changes not saved when {program} last ended.", left.size, "files" to state.filesName, "program" to state.programName)
        }
        Label(said, Modifier.weight(1f, fill = false), maxLines = 2)
        Spacer(Modifier.width(12.dp))
        toolkit.ui.Button(if (left.size == 1) tr("Open it") else tr("Open them"), primary = true) { state.openLeftUnsaved() }
        Spacer(Modifier.width(6.dp))
        toolkit.ui.Button(if (left.size == 1) tr("Let it go") else tr("Let them go")) { state.letLeftUnsavedGo() }
    }
}

/**
 * A program's menu: New, the program's own entries ([EditorProgram.menu]), Open and the files opened lately, Save, Save
 * as and Close for the document in front, quick search, Preferences, the keyboard shortcuts, and Quit; each with the key
 * the keymap gives its command.
 */
fun hostMenu(state: HostDocuments, program: EditorProgram, onSearch: () -> Unit): List<MenuItem> {
    val keys = state.settings.keymap
    val front = state.front
    val folders = recentFolders(state.recent)
    val recent = state.recent.map { file -> MenuItem(file.name, tip = file.toString(), detail = folders[file]) { state.open(file) } }
    return buildList {
        add(MenuItem(tr("New…"), keys.label(Command.NEW), Icons.Plus, searchAs = tr("New")) { state.showStart() })
        addAll(program.menu(state))
        add(MenuItem.SEPARATOR)
        add(MenuItem(tr("Open…"), keys.label(Command.OPEN), Icons.Folder) { state.chooseFile() })
        add(
            MenuItem(
                tr(RECENT), enabled = recent.isNotEmpty(), children = recent,
                tip = if (recent.isEmpty()) tr("Nothing opened yet") else null,
            ),
        )
        if (program.folders) {
            add(MenuItem(tr("Open a folder…"), icon = Icons.Folder) { state.chooseFolder() })
            val worked = state.recentFolders.map { folder -> MenuItem(folder.name, tip = folder.toString()) { state.openFolder(folder) } }
            add(MenuItem(tr(RECENT_FOLDERS), enabled = worked.isNotEmpty(), children = worked, tip = if (worked.isEmpty()) tr("No folder opened yet") else null))
        }
        add(MenuItem(tr("Save"), keys.label(Command.SAVE), Icons.Save, enabled = front != null) { front?.let(state::save) })
        add(MenuItem(tr("Save as…"), keys.label(Command.SAVE_AS), enabled = front != null) { front?.let { state.saveAs(it) } })
        add(MenuItem(tr("Close"), keys.label(Command.CLOSE_TAB), enabled = front != null) { front?.let(state::close) })
        add(showInFileManager(state, front))
        // The document in front's own commands, as its exports (docs/ux-standards.md W7).
        front?.commands()?.takeIf { it.isNotEmpty() }?.let {
            add(MenuItem.SEPARATOR)
            addAll(it)
        }
        add(MenuItem.SEPARATOR)
        // The front document's last step to undo and redo, by name, with their keys.
        val undo = front?.undo
        add(MenuItem(undo?.undoLabel ?: tr("Undo"), keys.label(Command.UNDO), Icons.Undo, enabled = undo?.canUndo == true, searchAs = tr("Undo")) { undo?.undo() })
        add(MenuItem(undo?.redoLabel ?: tr("Redo"), keys.label(Command.REDO), Icons.Redo, enabled = undo?.canRedo == true, searchAs = tr("Redo")) { undo?.redo() })
        add(MenuItem.SEPARATOR)
        // The left pane's panels shown or hidden, where the program's modules dock any there (the IDE's files).
        if (state.docks.holdsPanels(Pane.LEFT)) {
            val shown = state.docks.paneShown(Pane.LEFT)
            add(MenuItem(if (shown) tr("Hide the left panels") else tr("Show the left panels"), keys.label(Command.LEFT_PANELS)) { state.docks.showPane(Pane.LEFT, !shown) })
        }
        add(MenuItem(tr("Quick search…"), keys.label(Command.QUICK_SEARCH), Icons.Search) { onSearch() })
        add(MenuItem(tr("Preferences…"), keys.label(Command.PREFERENCES), Icons.Settings) { state.preferencesOpen = true })
        add(MenuItem(tr("Keyboard shortcuts"), keys.label(Command.SHORTCUTS), Icons.Keyboard) { state.shortcutsOpen = true })
        add(MenuItem.SEPARATOR)
        add(MenuItem(tr("Quit")) { state.quit() })
    }
}

/** A document's tab's right-click menu: showing its file in the file manager, and closing it. */
fun documentMenu(state: HostDocuments, document: EditorDocument): List<MenuItem> = listOf(
    showInFileManager(state, document),
    MenuItem(tr("Close"), state.settings.keymap.label(Command.CLOSE_TAB)) { state.close(document) },
)

/** Shows [document]'s file in the file manager; greyed while there is none, before it is first saved. */
private fun showInFileManager(state: HostDocuments, document: EditorDocument?): MenuItem {
    val file = document?.takeUnless { it.untitled }?.file
    return MenuItem(
        tr(SHOW_IN_FILE_MANAGER), icon = Icons.Folder, enabled = file != null,
        tip = if (document != null && file == null) tr("Save it first: it is in no file yet") else null,
    ) { file?.let(state::reveal) }
}

/** What quick search finds in a program: its menu's commands, the commands its modules add, and the files it opened lately. */
fun hostSearchables(state: HostDocuments, program: EditorProgram, onSearch: () -> Unit): List<SearchResult> = buildList {
    val keys = state.settings.keymap
    // The document in front's own actions, ranked a little above the rest.
    state.front?.let { front -> addAll(localSearchables(front.keyActions, keys)) }
    for (item in hostMenu(state, program, onSearch)) {
        val label = item.label ?: continue
        val children = item.children
        if (children == null) {
            add(SearchResult((item.searchAs ?: label).removeSuffix("…"), program.name, SearchKind.COMMAND, item.icon, item.shortcut, item.enabled, run = item.action))
            continue
        }
        // A submenu's entries are found by their own names, said to be from it; the files opened
        // lately are found as files, below.
        if (label == tr(RECENT)) continue
        for (child in children) {
            val name = child.searchAs ?: child.label ?: continue
            add(SearchResult(name.removeSuffix("…"), "${program.name} › $label", SearchKind.COMMAND, child.icon ?: item.icon, enabled = child.enabled, run = child.action))
        }
    }
    // The commands the program's modules add.
    for (command in state.extensions.commands) add(SearchResult(tr(command.title), program.name, SearchKind.COMMAND, command.icon, run = command.run))
    // The folder's files, as an IDE's quick search finds them.
    state.workspace?.let { folder ->
        for (file in state.folderFiles) {
            val within = folder.relativize(file.parent ?: folder).joinToString("/").ifEmpty { folder.fileName.toString() }
            add(SearchResult(file.name, tr("in {folder}", "folder" to within), SearchKind.ASSET, Icons.File, verb = tr("opens", context = "what Enter does to a file"), what = tr("File")) { state.open(file) })
        }
    }
    for (file in state.recent) {
        add(SearchResult(file.name, tr("in {folder}", "folder" to file.parent), SearchKind.ASSET, program.icon, verb = tr("opens", context = "what Enter does to a file"), what = state.filesName) { state.open(file) })
    }
}

/**
 * Runs [command] in the program, as its key or its button asks: the program's own (new, open, save, close, search,
 * Preferences, the keyboard shortcuts, the interface's size), the front document's undo and redo, and the editing ones (delete, duplicate, cut, copy, paste and
 * the rest) on what is chosen in the front document; whether something took it.
 */
fun perform(state: HostDocuments, command: Command, onSearch: () -> Unit = {}): Boolean {
    val settings = state.settings
    val front = state.front
    when (command) {
        Command.UNDO -> front?.undo?.undo()
        Command.REDO -> front?.undo?.redo()
        Command.NEW -> state.showStart()
        Command.OPEN -> state.chooseFile()
        Command.SAVE -> front?.let(state::save)
        Command.SAVE_AS -> front?.let { state.saveAs(it) }
        Command.CLOSE_TAB -> front?.let(state::close)
        Command.QUICK_SEARCH -> onSearch()
        Command.PREFERENCES -> state.preferencesOpen = true
        Command.SHORTCUTS -> state.shortcutsOpen = true
        Command.NEXT_TAB -> return state.cycle(1)
        Command.PREVIOUS_TAB -> return state.cycle(-1)
        Command.LARGER_INTERFACE -> settings.stepInterfaceSize(1)
        Command.SMALLER_INTERFACE -> settings.stepInterfaceSize(-1)
        Command.INTERFACE_AS_SET -> settings.interfaceSize = 1.0
        Command.LEFT_PANELS -> {
            if (!state.docks.holdsPanels(Pane.LEFT)) return false
            state.docks.showPane(Pane.LEFT, !state.docks.paneShown(Pane.LEFT))
        }
        else -> return front?.perform(command) == true
    }
    return true
}

/** The program's commands that act on it whatever has the keyboard, a text field included, as Save does. */
val HOST_COMMANDS = setOf(
    Command.NEW, Command.OPEN, Command.SAVE, Command.SAVE_AS, Command.CLOSE_TAB, Command.QUICK_SEARCH, Command.PREFERENCES, Command.SHORTCUTS,
    Command.LARGER_INTERFACE, Command.SMALLER_INTERFACE, Command.INTERFACE_AS_SET, Command.NEXT_TAB, Command.PREVIOUS_TAB, Command.LEFT_PANELS,
)

/**
 * The program's key for [key] pressed in its window, from wherever the system sends it: Close, and each command its keymap
 * gives it. While the interface has the keyboard ([interfaceHasKeys]), only the program's own commands are taken here and the
 * editing keys (undo, copy, delete and the rest) go on to what has the keyboard, a text field taking its own first, then
 * to the window's hook ([hostKeys]); while it does not, as when nothing in the window has it, every key is taken here, so
 * none is lost. Whether it was taken.
 */
fun hostKey(state: HostDocuments, key: KeyEvent, interfaceHasKeys: Boolean, onSearch: () -> Unit): Boolean {
    if (key.id != KeyEvent.KEY_PRESSED) return false
    // A field being typed in, or about to be, owns the text keys.
    if (toolkit.ui.TextFocus.typing && toolkit.appshell.keys.KeyChord.of(key) in toolkit.appshell.keys.TEXT_EDITING_CHORDS) return false
    val keymap = state.settings.keymap
    // The document in front's own actions first, once nothing in the interface took the key.
    if (!interfaceHasKeys) {
        // One that cannot act now leaves its key to the program's commands.
        keymap.action(key, state.front?.keyActions.orEmpty().filter { it.enabled() })?.let { action ->
            action.run()
            return true
        }
    }
    val command = keymap.command(key) ?: return false
    if (interfaceHasKeys && command !in HOST_COMMANDS) return false
    return perform(state, command, onSearch)
}

/** The window's key hook: each key pressed that what has the keyboard in the interface did not take ([hostKey]). */
fun hostKeys(state: HostDocuments, onSearch: () -> Unit): (androidx.compose.ui.input.key.KeyEvent) -> Boolean = handler@{ event ->
    // The system's key event the window's own wraps: what the window hands its hook is
    // Compose's wrapping of it, never the system's event itself.
    val key = event.awtEventOrNull ?: return@handler false
    hostKey(state, key, interfaceHasKeys = false, onSearch)
}

/**
 * The space Alt+Space types after the chord (Windows' WM_SYSCHAR), where the keymap gives the chord a command: it is the
 * chord's, not that of the document in front's text.
 */
private fun swallowsChordSpace(keymap: Keymap<Command>, event: androidx.compose.ui.input.key.KeyEvent): Boolean {
    if (event.type != androidx.compose.ui.input.key.KeyEventType.Unknown || event.utf16CodePoint != ' '.code || !event.isAltPressed || event.isCtrlPressed) return false
    if (event.awtEventOrNull?.isAltGraphDown == true) return false
    return keymap.runs(ALT_SPACE)
}

private val ALT_SPACE = toolkit.appshell.keys.KeyChord(KeyEvent.VK_SPACE, alt = true)

/** The menu of the files opened lately. */
const val RECENT: SourceText = "Open recent"

/** The menu entry listing the folders worked in lately, which quick search finds as folders. */
const val RECENT_FOLDERS: SourceText = "Open a recent folder"

/**
 * The folder each of [files] is in, as its entry among the files opened lately shows it beside the file's name: whole
 * where it is short, else its drive and as many of its last folders as tell it from the folders of other files of the
 * same name, at least [LAST_FOLDERS], with an ellipsis for those left out.
 */
fun recentFolders(files: List<Path>): Map<Path, String> = files.associateWith { file ->
    val parent = file.toAbsolutePath().parent ?: return@associateWith ""
    val whole = parent.toString()
    if (whole.length <= SHORT_FOLDER) return@associateWith whole
    val names = parent.map { it.toString() }
    val others = files.filter { it != file && it.fileName == file.fileName }.mapNotNull { other -> other.toAbsolutePath().parent?.map { it.toString() } }
    // The fewest last folders that no other file of its name shares.
    var kept = LAST_FOLDERS.coerceAtMost(names.size)
    while (kept < names.size && others.any { it.takeLast(kept) == names.takeLast(kept) }) kept++
    if (kept >= names.size) return@associateWith whole
    val root = parent.root?.toString().orEmpty()
    root + "…" + parent.fileSystem.separator + names.takeLast(kept).joinToString(parent.fileSystem.separator)
}

/** How long a folder may be to show whole beside a file opened lately, and how many of its last folders show at least. */
private const val SHORT_FOLDER = 40
private const val LAST_FOLDERS = 2


/** The program's menu behind the hamburger at the start of its tab bar. */
@Composable
private fun HostMenu(state: HostDocuments, items: List<MenuItem>) {
    Box {
        IconButton(Icons.Menu, tr("The menu: new, open, save and close"), selected = state.menuOpen, size = 30.dp) { state.menuOpen = !state.menuOpen }
        if (state.menuOpen) PopupMenu(items, onDismiss = { state.menuOpen = false; state.submenuOpen = null }, below = true, opened = state.submenuOpen)
    }
}


/** [text] with the keys [command] has in [keys], as a tip names them. */
fun withKeys(text: String, command: Command, keys: Keymap<Command>): String = keys.label(command)?.let { tr("{text}  ({keys})", "text" to text, "keys" to it) } ?: text

/**
 * Undo and redo for [undo], each named by the step it takes, with its keys in [keys]; [perform] runs them. An undo stack
 * tells no one of its changes, so they are drawn again whenever what holds them is, as by its document's edits: never
 * skipped.
 */
@Composable
@androidx.compose.runtime.NonSkippableComposable
fun UndoButtons(undo: toolkit.ui.model.UndoStack?, keys: Keymap<Command>, perform: (Command) -> Unit) {
    fun named(label: String, command: Command) = withKeys(label, command, keys)
    IconButton(Icons.Undo, named(undo?.undoLabel ?: tr("Undo"), Command.UNDO), enabled = undo?.canUndo == true) { perform(Command.UNDO) }
    IconButton(Icons.Redo, named(undo?.redoLabel ?: tr("Redo"), Command.REDO), enabled = undo?.canRedo == true) { perform(Command.REDO) }
}

/**
 * A document's tab in the tab bar, taller than a pane's: the one in front lit, darker as its toolbar below is and
 * joined to it. Given a [strip] it drags along the bar and off it ([toolkit.ui.TabStrip]). It closes from its tab, or
 * a middle click on it, an unsaved one wearing a dot there until the pointer is on it; a right-click opens its
 * [menuItems] where it is, and [end] shows what it holds at its end while the pointer is on it.
 */
@Composable
fun DocumentTab(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    tip: String?,
    dirty: Boolean = false,
    onClose: (() -> Unit)? = null,
    strip: toolkit.ui.TabStrip? = null,
    /** What the tab is among [strip]'s: its title by default. */
    key: Any? = null,
    /** Its right-click menu, as a document's shows its file in the file manager; none by default. */
    menuItems: (() -> List<MenuItem>)? = null,
    /** Whether it is the preview tab, which the next file previewed takes over ([HostDocuments.preview]). */
    preview: Boolean = false,
    end: (@Composable (hovered: Boolean) -> Unit)? = null,
    onSelect: () -> Unit,
) {
    var menu by remember { mutableStateOf<androidx.compose.ui.unit.IntOffset?>(null) }
    var origin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    Box(Modifier.onGloballyPositioned { origin = it.positionInRoot() }) {
        toolkit.ui.ChromeTab(
            title, icon, selected, tip, dirty, onClose,
            // A right-click opens its menu where it is.
            modifier = if (menuItems != null) {
                Modifier.pointerInput(key ?: title) {
                    awaitEachGesture {
                        val (event, down) = awaitPress()
                        if (!event.buttons.isSecondaryPressed) return@awaitEachGesture
                        down.consume()
                        menu = androidx.compose.ui.unit.IntOffset((origin.x + down.position.x).roundToInt(), (origin.y + down.position.y).roundToInt())
                    }
                }
            } else {
                Modifier
            },
            end = end,
            strip = strip,
            key = key ?: title,
            preview = preview,
            onSelect = onSelect,
        )
        menu?.let { at ->
            val items = menuItems?.invoke().orEmpty()
            if (items.isNotEmpty()) PopupMenu(items, onDismiss = { menu = null }, at = at) else menu = null
        }
    }
}
