package com.isycat.editormodule.host

import com.isycat.editormodule.Command
import com.isycat.editormodule.app.SHOW_IN_FILE_MANAGER
import com.isycat.editormodule.extension.EditorDocument
import toolkit.appshell.keys.Keymap
import toolkit.appshell.keys.localSearchables
import toolkit.files.FilePath
import toolkit.files.shown
import toolkit.files.shownSeparator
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
fun hostTitle(program: EditorProgram, workspace: FilePath? = null): String = toolkit.appshell.windowTitle(program.name, workspace?.name)

/** The window's title for [state]: the program's name after what it works on ([EditorProgram.workingOn]). */
fun hostTitle(program: EditorProgram, state: HostDocuments): String = toolkit.appshell.windowTitle(program.name, program.workingOn(state))

/**
 * A program's menu: New, the program's own entries ([EditorProgram.menu]), Open and the files opened lately, Save, Save
 * as and Close for the document in front, quick search, Preferences, the keyboard shortcuts, and Quit; each with the key
 * the keymap gives its command. The modules' panels are in a View menu ([PANELS]): the program's own where it has one of
 * that name, before what that lists, else one of the host's. What the platform cannot do ([HostPlatform.hasFileManager], [HostPlatform.quits]) is not offered.
 */
fun hostMenu(state: HostDocuments, program: EditorProgram, onSearch: () -> Unit): List<MenuItem> {
    val keys = state.settings.keymap
    val front = state.front
    val saves = front != null && front !is PreferencesDocument
    val directories = recentDirectories(state.recent)
    val recent = state.recent.map { file -> MenuItem(file.name, tip = file.shown, detail = directories[file]) { state.open(file) } }
    return buildList {
        if (Command.NEW in state.ownCommands) add(MenuItem(ownTitle(state, Command.NEW), keys.label(Command.NEW), Icons.Plus) { state.runs(Command.NEW) })
        else add(MenuItem(if (state.newMakesDocument) "New file".loc else "New…".loc, keys.label(Command.NEW), Icons.Plus, searchAs = "New".loc) { state.newDocument() })
        val own = program.menu(state)
        val panels = panelEntries(state)
        // The program's own View menu, where it has one, lists the panels too, first: one menu of that name, not two.
        val view = if (panels.isEmpty()) null else own.firstOrNull { it.children != null && (it.label == PANELS.loc || it.label == PANELS) }
        addAll(own.map { if (it === view) it.after(panels) else it })
        add(MenuItem.SEPARATOR)
        if (Command.OPEN in state.ownCommands) add(MenuItem(ownTitle(state, Command.OPEN), keys.label(Command.OPEN), Icons.Directory) { state.runs(Command.OPEN) })
        else add(MenuItem("Open…".loc, keys.label(Command.OPEN), Icons.Directory) { state.chooseFile() })
        add(
            MenuItem(
                RECENT.loc, enabled = recent.isNotEmpty(), children = recent,
                tip = if (recent.isEmpty()) "Nothing opened yet".loc else null,
            ),
        )
        if (program.directories) {
            add(MenuItem("Open a directory…".loc, icon = Icons.Directory) { state.chooseDirectory() })
            val worked = state.recentDirectories.map { directory -> MenuItem(directory.name, tip = directory.shown) { state.openDirectory(directory) } }
            add(MenuItem(RECENT_DIRECTORIES.loc, enabled = worked.isNotEmpty(), children = worked, tip = if (worked.isEmpty()) "No directory opened yet".loc else null))
        }
        add(MenuItem("Save".loc, keys.label(Command.SAVE), Icons.Save, enabled = saves) { front?.let(state::save) })
        add(MenuItem("Save as…".loc, keys.label(Command.SAVE_AS), enabled = saves) { front?.let { state.saveAs(it) } })
        add(MenuItem("Close".loc, keys.label(Command.CLOSE_TAB), enabled = front != null && state.closes(front)) { front?.let(state::close) })
        if (state.platform.hasFileManager) add(showInFileManager(state, front))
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
        if (panels.isNotEmpty() && view == null) add(MenuItem(PANELS.loc, children = panels))
        // The panels over the documents, each ticked while it is open, folded to its title or opened by its row.
        state.settings.overPanels?.let { over ->
            over.panels.forEach { panel ->
                add(MenuItem(panel.title(), icon = panel.icon, checked = !over[panel].collapsed) { over.fold(panel) })
            }
        }
        add(MenuItem("Quick search…".loc, keys.label(Command.QUICK_SEARCH), Icons.Search) { onSearch() })
        add(MenuItem("Preferences…".loc, keys.label(Command.PREFERENCES), Icons.Settings) { state.openPreferences() })
        add(MenuItem("Keyboard shortcuts".loc, keys.label(Command.SHORTCUTS), Icons.Keyboard) { state.shortcutsOpen = true })
        program.about?.let { add(MenuItem("About {program}".loc("program" to program.name), icon = Icons.Info) { state.aboutOpen = true }) }
        if (state.platform.quits) {
            add(MenuItem.SEPARATOR)
            add(MenuItem("Quit".loc) { state.quit() })
        }
    }
}

/** Each panel, brought to the front with the keyboard, with its show command's key where the keymap has it. */
private fun panelEntries(state: HostDocuments): List<MenuItem> {
    val keys = state.settings.keymap
    return state.docks.panels.map { panel ->
        val key = keys.label(panel.command).takeIf { panel.command in keys.commands }
        MenuItem(panel.title.loc, key, panel.icon, enabled = showable(state, panel)) { bring(state, panel) }
    }
}

/** This submenu with [first] before its own entries, a line between them. */
private fun MenuItem.after(first: List<MenuItem>): MenuItem {
    val own = children.orEmpty()
    return MenuItem(
        label, shortcut, icon, enabled = true, checked, if (own.isEmpty()) first else first + MenuItem.SEPARATOR + own,
        searchAs, detail = detail, header = header, deletes = deletes, action = action,
    )
}

/**
 * [command] (the host's own) as the program words it: as its own commands do where they word it ([HostDocuments.ownCommands],
 * "New project" before a project is open), else as its keymap does ("New environment").
 */
private fun ownTitle(state: HostDocuments, command: Command): String =
    (state.ownCommands.firstOrNull { it == command && it.title != command.title }
        ?: state.settings.keymap.commands.firstOrNull { it == command } ?: command).title.loc

/** Shows [document]'s file in the file manager; greyed while there is none, before it is first saved. */
private fun showInFileManager(state: HostDocuments, document: EditorDocument?): MenuItem {
    val file = document?.takeUnless { it.untitled }?.file
    return MenuItem(
        SHOW_IN_FILE_MANAGER.loc, icon = Icons.Directory, enabled = file != null,
        tip = if (document != null && document !is PreferencesDocument && file == null) saveFirst else null,
    ) { file?.let { state.reveal(it) } }
}

/** Why a document not yet saved is shown in no file manager. */
val saveFirst: String get() = "Save it first: it is in no file yet".loc

/** What quick search finds in a program: its menu's commands, the commands its modules add, and the files it opened lately. */
fun hostSearchables(state: HostDocuments, program: EditorProgram, onSearch: () -> Unit): List<SearchResult> = buildList {
    val keys = state.settings.keymap
    // The document in front's own actions, ranked a little above the rest.
    state.front?.let { front -> addAll(localSearchables(front.keyActions, keys)) }
    // Each entry by its own name, said to be from the submenus it is in, however deep: "Create cube", from
    // Entity › Shape. The files opened lately are found as files, below.
    fun walk(items: List<toolkit.ui.MenuItem>, group: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, top: Boolean) {
        for (item in items) {
            val label = item.label ?: continue
            if (item.header) continue
            val children = item.children
            if (children == null) {
                add(SearchResult((item.searchAs ?: label).removeSuffix("…"), group, SearchKind.COMMAND, item.icon ?: icon, item.shortcut.takeIf { top }, item.enabled, run = item.action))
            } else if (label != RECENT.loc) {
                walk(children, "$group › $label", item.icon ?: icon, top = false)
            }
        }
    }
    walk(hostMenu(state, program, onSearch), program.name, null, top = true)
    // The commands the program's modules add.
    for (command in state.extensions.commands) add(SearchResult(command.title.loc, program.name, SearchKind.COMMAND, null, run = command.run))
    // The directory's files, as an IDE's quick search finds them, and those opened lately that are not among them.
    val listed = HashSet<FilePath>()
    state.workspace?.let { directory ->
        listed += state.directoryFiles
        for (file in state.directoryFiles) {
            val within = (file.parent ?: directory).relativeTo(directory).ifEmpty { directory.name }
            add(SearchResult(file.name, "in {directory}".loc("directory" to within), SearchKind.ASSET, Icons.File, verb = "opens".loc(context = "what Enter does to a file"), what = "File".loc, file = file) { state.open(file) })
        }
    }
    for (file in state.recent) {
        if (file in listed) continue
        add(SearchResult(file.name, "in {directory}".loc("directory" to file.parent?.shown.orEmpty()), SearchKind.ASSET, program.icon, verb = "opens".loc(context = "what Enter does to a file"), what = state.filesName, file = file) { state.open(file) })
    }
}

/**
 * Runs [command] in the program, as its key or its button asks: the program's own (new, open, save, close, search,
 * Preferences, the keyboard shortcuts, the interface's size), the front document's undo and redo, and the editing ones (delete, duplicate, cut, copy, paste and
 * the rest) on what is chosen in the front document; whether something took it.
 */
fun perform(state: HostDocuments, command: Command, onSearch: () -> Unit = {}): Boolean {
    // None runs while the program still opens what it shows: there is nothing yet for it to act on.
    if (!state.takesInput) return false
    val settings = state.settings
    val front = state.front
    if (command in state.ownCommands) return state.runs(command)
    when (command) {
        // A document with a history of its own (no UndoStack) is asked to undo, as for any command of its own.
        Command.UNDO -> front?.undo?.let { it.undo(); Unit } ?: return front?.perform(command) == true
        Command.REDO -> front?.undo?.let { it.redo(); Unit } ?: return front?.perform(command) == true
        Command.NEW -> state.newDocument()
        Command.OPEN -> state.chooseFile()
        Command.SAVE -> front?.let(state::save)
        Command.SAVE_AS -> front?.let { state.saveAs(it) }
        Command.CLOSE_TAB -> front?.let(state::close)
        // Pressed again while quick search shows, its key puts it away.
        Command.QUICK_SEARCH -> state.searchDismiss?.invoke() ?: onSearch()
        Command.PREFERENCES -> state.openPreferences()
        Command.SHORTCUTS -> state.shortcutsOpen = true
        Command.BACK -> return state.step(back = true)
        Command.FORWARD -> return state.step(back = false)
        Command.NEXT_TAB -> return state.cycle(1)
        Command.PREVIOUS_TAB -> return state.cycle(-1)
        Command.LARGER_INTERFACE -> settings.stepInterfaceSize(1)
        Command.SMALLER_INTERFACE -> settings.stepInterfaceSize(-1)
        Command.INTERFACE_AS_SET -> settings.interfaceSize = 1.0
        Command.LEFT_PANELS -> {
            if (!state.docks.holdsPanels(Pane.LEFT) || front is PreferencesDocument) return false
            val hiding = state.docks.paneShown(Pane.LEFT)
            state.docks.showPane(Pane.LEFT, !hiding)
            // What had the keyboard there goes with the panels: the document in front takes it, as IntelliJ's editor
            // does as a tool window hides, so the next Alt+1 is heard.
            if (hiding) front?.takeKeyboard()
        }
        // The editing ones reach the document in front while it has the keys (HostDocuments.frontTakesKeys).
        else -> return state.runs(command) || state.docks.panelOf(command)?.let { showOrHide(state, it) } ?: (state.frontTakesKeys && front?.perform(command) == true)
    }
    return true
}

/**
 * The program's commands that act on it whatever has the keyboard, a text field included, as Save does; the panels' show
 * commands do too ([showCommand]).
 */
val HOST_COMMANDS = setOf(
    Command.NEW, Command.OPEN, Command.SAVE, Command.SAVE_AS, Command.CLOSE_TAB, Command.QUICK_SEARCH, Command.PREFERENCES, Command.SHORTCUTS,
    Command.LARGER_INTERFACE, Command.SMALLER_INTERFACE, Command.INTERFACE_AS_SET, Command.NEXT_TAB, Command.PREVIOUS_TAB, Command.LEFT_PANELS,
)

/** The menu of the files opened lately. */
const val RECENT: SourceText = "Open recent"

/** The menu entry listing the directories worked in lately, which quick search finds as directories. */
const val RECENT_DIRECTORIES: SourceText = "Open a recent directory"

/**
 * The directory each of [files] is in, as its entry among the files opened lately shows it beside the file's name: whole
 * where it is short, else its drive and as many of its last directories as tell it from the directories of other files of the
 * same name, at least [LAST_DIRECTORIES], with an ellipsis for those left out.
 */
fun recentDirectories(files: List<FilePath>): Map<FilePath, String> = files.associateWith { file ->
    val parent = file.parent ?: return@associateWith ""
    val whole = parent.shown
    if (whole.length <= SHORT_DIRECTORY) return@associateWith whole
    val names = parent.names
    val others = files.filter { it != file && it.name == file.name }.mapNotNull { other -> other.parent?.names }
    // The fewest last directories that no other file of its name shares.
    var kept = LAST_DIRECTORIES.coerceAtMost(names.size)
    while (kept < names.size && others.any { it.takeLast(kept) == names.takeLast(kept) }) kept++
    if (kept >= names.size) return@associateWith whole
    FilePath.of(parent.root).shown + "…" + shownSeparator + names.takeLast(kept).joinToString(shownSeparator)
}

/** How long a directory may be to show whole beside a file opened lately, and how many of its last directories show at least. */
private const val SHORT_DIRECTORY = 40
private const val LAST_DIRECTORIES = 2


/** [text] with the keys [command] has in [keys], as a tip names them. */
fun withKeys(text: String, command: Command, keys: Keymap<Command>): String = keys.label(command)?.let { "{text}  ({keys})".loc("text" to text, "keys" to it) } ?: text
