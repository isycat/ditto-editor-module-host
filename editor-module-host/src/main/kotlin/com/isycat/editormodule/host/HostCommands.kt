package com.isycat.editormodule.host

import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import com.isycat.editormodule.Command
import com.isycat.editormodule.app.SHOW_IN_FILE_MANAGER
import com.isycat.editormodule.extension.EditorDocument
import java.awt.event.KeyEvent
import java.nio.file.Path
import kotlin.io.path.name
import toolkit.appshell.keys.Keymap
import toolkit.appshell.keys.action
import toolkit.appshell.keys.command
import toolkit.appshell.keys.localSearchables
import toolkit.appshell.keys.of
import toolkit.files.FilePath
import toolkit.files.filePath
import toolkit.files.path
import toolkit.text.SourceText
import toolkit.text.loc
import toolkit.ui.Icons
import toolkit.ui.MenuItem
import toolkit.ui.SearchKind
import toolkit.ui.SearchResult

/**
 * The window's title: the program's name, after the directory it works in where it works in one ([HostDocuments.workspace]),
 * the same whatever is in front, so the title bar never changes its size; the tabs name the documents, each with its
 * unsaved mark.
 */
fun hostTitle(program: EditorProgram, workspace: Path? = null): String = toolkit.appshell.windowTitle(program.name, workspace?.fileName?.toString())

/**
 * A program's menu: New, the program's own entries ([EditorProgram.menu]), Open and the files opened lately, Save, Save
 * as and Close for the document in front, quick search, Preferences, the keyboard shortcuts, and Quit; each with the key
 * the keymap gives its command.
 */
fun hostMenu(state: HostDocuments, program: EditorProgram, onSearch: () -> Unit): List<MenuItem> {
    val keys = state.settings.keymap
    val front = state.front
    val directories = recentDirectories(state.recent)
    val recent = state.recent.map { file -> MenuItem(file.name, tip = file.toString(), detail = directories[file]) { state.open(file) } }
    return buildList {
        add(MenuItem(if (state.newMakesDocument) "New file".loc else "New…".loc, keys.label(Command.NEW), Icons.Plus, searchAs = "New".loc) { state.newDocument() })
        addAll(program.menu(state))
        add(MenuItem.SEPARATOR)
        add(MenuItem("Open…".loc, keys.label(Command.OPEN), Icons.Directory) { state.chooseFile() })
        add(
            MenuItem(
                RECENT.loc, enabled = recent.isNotEmpty(), children = recent,
                tip = if (recent.isEmpty()) "Nothing opened yet".loc else null,
            ),
        )
        if (program.directories) {
            add(MenuItem("Open a directory…".loc, icon = Icons.Directory) { state.chooseDirectory() })
            val worked = state.recentDirectories.map { directory -> MenuItem(directory.name, tip = directory.toString()) { state.openDirectory(directory) } }
            add(MenuItem(RECENT_DIRECTORIES.loc, enabled = worked.isNotEmpty(), children = worked, tip = if (worked.isEmpty()) "No directory opened yet".loc else null))
        }
        add(MenuItem("Save".loc, keys.label(Command.SAVE), Icons.Save, enabled = front != null) { front?.let(state::save) })
        add(MenuItem("Save as…".loc, keys.label(Command.SAVE_AS), enabled = front != null) { front?.let { state.saveAs(it) } })
        add(MenuItem("Close".loc, keys.label(Command.CLOSE_TAB), enabled = front != null) { front?.let(state::close) })
        add(showInFileManager(state, front))
        // The document in front's own commands, as its exports (docs/ux-standards.md W7).
        front?.commands()?.takeIf { it.isNotEmpty() }?.let {
            add(MenuItem.SEPARATOR)
            addAll(it)
        }
        add(MenuItem.SEPARATOR)
        // The front document's last step to undo and redo, by name, with their keys.
        val undo = front?.undo
        add(MenuItem(undo?.undoLabel ?: "Undo".loc, keys.label(Command.UNDO), Icons.Undo, enabled = undo?.canUndo == true, searchAs = "Undo".loc) { undo?.undo() })
        add(MenuItem(undo?.redoLabel ?: "Redo".loc, keys.label(Command.REDO), Icons.Redo, enabled = undo?.canRedo == true, searchAs = "Redo".loc) { undo?.redo() })
        add(MenuItem.SEPARATOR)
        // The left pane's panels shown or hidden, where the program's modules dock any there (the IDE's files).
        if (state.docks.holdsPanels(Pane.LEFT)) {
            val shown = state.docks.paneShown(Pane.LEFT)
            add(MenuItem(if (shown) "Hide the left panels".loc else "Show the left panels".loc, keys.label(Command.LEFT_PANELS)) { state.docks.showPane(Pane.LEFT, !shown) })
        }
        add(MenuItem("Quick search…".loc, keys.label(Command.QUICK_SEARCH), Icons.Search) { onSearch() })
        add(MenuItem("Preferences…".loc, keys.label(Command.PREFERENCES), Icons.Settings) { state.preferencesOpen = true })
        add(MenuItem("Keyboard shortcuts".loc, keys.label(Command.SHORTCUTS), Icons.Keyboard) { state.shortcutsOpen = true })
        add(MenuItem.SEPARATOR)
        add(MenuItem("Quit".loc) { state.quit() })
    }
}

/** A document's tab's right-click menu: showing its file in the file manager, and closing it. */
fun documentMenu(state: HostDocuments, document: EditorDocument): List<MenuItem> = listOf(
    showInFileManager(state, document),
    MenuItem("Close".loc, state.settings.keymap.label(Command.CLOSE_TAB)) { state.close(document) },
)

/** Shows [document]'s file in the file manager; greyed while there is none, before it is first saved. */
private fun showInFileManager(state: HostDocuments, document: EditorDocument?): MenuItem {
    val file = document?.takeUnless { it.untitled }?.file
    return MenuItem(
        SHOW_IN_FILE_MANAGER.loc, icon = Icons.Directory, enabled = file != null,
        tip = if (document != null && file == null) "Save it first: it is in no file yet".loc else null,
    ) { file?.let { state.reveal(it.path) } }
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
        if (label == RECENT.loc) continue
        for (child in children) {
            val name = child.searchAs ?: child.label ?: continue
            add(SearchResult(name.removeSuffix("…"), "${program.name} › $label", SearchKind.COMMAND, child.icon ?: item.icon, enabled = child.enabled, run = child.action))
        }
    }
    // The commands the program's modules add.
    for (command in state.extensions.commands) add(SearchResult(command.title.loc, program.name, SearchKind.COMMAND, command.icon, run = command.run))
    // The directory's files, as an IDE's quick search finds them.
    state.workspace?.let { directory ->
        for (file in state.directoryFiles) {
            val within = directory.relativize(file.parent ?: directory).joinToString("/").ifEmpty { directory.fileName.toString() }
            add(SearchResult(file.name, "in {directory}".loc("directory" to within), SearchKind.ASSET, Icons.File, verb = "opens".loc(context = "what Enter does to a file"), what = "File".loc) { state.open(file) })
        }
    }
    for (file in state.recent) {
        add(SearchResult(file.name, "in {directory}".loc("directory" to file.parent), SearchKind.ASSET, program.icon, verb = "opens".loc(context = "what Enter does to a file"), what = state.filesName) { state.open(file) })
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
        Command.NEW -> state.newDocument()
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
            val hiding = state.docks.paneShown(Pane.LEFT)
            state.docks.showPane(Pane.LEFT, !hiding)
            // What had the keyboard there goes with the panels: the document in front takes it, as IntelliJ's editor
            // does as a tool window hides, so the next Alt+1 is heard.
            if (hiding) front?.takeKeyboard()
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
    // The document in front's own actions first, once nothing in the interface took the key and no field is being
    // typed in: a field (quick search's, a name being given) has the keyboard, not the document behind it.
    if (!interfaceHasKeys && !toolkit.ui.TextFocus.typing) {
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
fun swallowsChordSpace(keymap: Keymap<Command>, event: androidx.compose.ui.input.key.KeyEvent): Boolean {
    if (event.type != androidx.compose.ui.input.key.KeyEventType.Unknown || event.utf16CodePoint != ' '.code || !event.isAltPressed || event.isCtrlPressed) return false
    if (event.awtEventOrNull?.isAltGraphDown == true) return false
    return keymap.runs(ALT_SPACE)
}

private val ALT_SPACE = toolkit.appshell.keys.KeyChord(KeyEvent.VK_SPACE, alt = true)

/** The menu of the files opened lately. */
const val RECENT: SourceText = "Open recent"

/** The menu entry listing the directories worked in lately, which quick search finds as directories. */
const val RECENT_DIRECTORIES: SourceText = "Open a recent directory"

/**
 * The directory each of [files] is in, as its entry among the files opened lately shows it beside the file's name: whole
 * where it is short, else its drive and as many of its last directories as tell it from the directories of other files of the
 * same name, at least [LAST_DIRECTORIES], with an ellipsis for those left out.
 */
fun recentDirectories(files: List<Path>): Map<Path, String> = files.associateWith { file ->
    val parent = file.toAbsolutePath().parent ?: return@associateWith ""
    val whole = parent.toString()
    if (whole.length <= SHORT_DIRECTORY) return@associateWith whole
    val names = parent.map { it.toString() }
    val others = files.filter { it != file && it.fileName == file.fileName }.mapNotNull { other -> other.toAbsolutePath().parent?.map { it.toString() } }
    // The fewest last directories that no other file of its name shares.
    var kept = LAST_DIRECTORIES.coerceAtMost(names.size)
    while (kept < names.size && others.any { it.takeLast(kept) == names.takeLast(kept) }) kept++
    if (kept >= names.size) return@associateWith whole
    val root = parent.root?.toString().orEmpty()
    root + "…" + parent.fileSystem.separator + names.takeLast(kept).joinToString(parent.fileSystem.separator)
}

/** How long a directory may be to show whole beside a file opened lately, and how many of its last directories show at least. */
private const val SHORT_DIRECTORY = 40
private const val LAST_DIRECTORIES = 2


/** [text] with the keys [command] has in [keys], as a tip names them. */
fun withKeys(text: String, command: Command, keys: Keymap<Command>): String = keys.label(command)?.let { "{text}  ({keys})".loc("text" to text, "keys" to it) } ?: text
