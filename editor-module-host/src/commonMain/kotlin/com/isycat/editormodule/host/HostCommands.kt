package com.isycat.editormodule.host

import androidx.compose.runtime.Stable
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
import toolkit.ui.feedbackKey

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
 * as and Close for the document in front, quick search, Preferences, the keyboard shortcuts, feedback, and Quit; each with the key
 * the keymap gives its command. The modules' panels are in a View menu ([PANELS]): the program's own where it has one of
 * that name, before what that lists, else one of the host's; one that has nothing to show beside now is not in it. A program may order all of it itself
 * ([EditorProgram.menuOrder]). What the platform cannot do ([HostPlatform.hasFileManager], [HostPlatform.quits]) is not offered.
 */
fun hostMenu(state: HostDocuments, program: EditorProgram, onSearch: () -> Unit): List<MenuItem> = arranged(state, program, HostMenu(state, program, onSearch))

/** [rows] as the program orders them ([EditorProgram.menuOrder]), else in the host's own order. */
private fun arranged(state: HostDocuments, program: EditorProgram, rows: HostMenu): List<MenuItem> =
    program.menuOrder?.let { order -> tidied(withFeedback(order(state, rows), rows)) } ?: rows.standard()

/** [items] with the feedback's row where it is not among them: before About, else after the keyboard shortcuts, wherever they are, else last but for Quit. */
private fun withFeedback(items: List<MenuItem>, rows: HostMenu): List<MenuItem> {
    val feedback = rows.feedback ?: return items
    fun List<MenuItem>.at(row: MenuItem?): Int = if (row == null) -1 else indexOfFirst { it.label != null && it.children == null && it.action === row.action }
    fun placed(items: List<MenuItem>, row: MenuItem?, after: Int): List<MenuItem>? {
        val at = items.at(row)
        if (at >= 0) return items.toMutableList().also { it.add(at + after, feedback) }
        items.forEachIndexed { i, item ->
            val within = item.children?.let { placed(it, row, after) } ?: return@forEachIndexed
            return items.toMutableList().also { it[i] = item.holding(within) }
        }
        return null
    }
    if (leaves(items).any { it.action === feedback.action }) return items
    return placed(items, rows.about, 0) ?: placed(items, rows.shortcuts, 1) ?: placed(items, rows.quit, 0) ?: (items + feedback)
}

/**
 * The host's rows of a program's menu, each as it stands now, for the program to order ([EditorProgram.menuOrder]): in
 * its menu, or in one inside it, as [shortcuts] and [about] in Help, under an icon or a name of its own where it asks
 * ([MenuItem.shownAs]). A row it leaves out keeps its key and is still
 * found by quick search. What the program or its platform has not is null or empty.
 */
@Stable
class HostMenu internal constructor(state: HostDocuments, program: EditorProgram, onSearch: () -> Unit) {
    private val keys = state.settings.keymap
    private val front = state.front
    private val saves = front != null && front !is PreferencesDocument

    /** Why nothing can be saved now, null where it can. */
    private val unsaved: String? = if (front == null) noDocument else if (saves) null else "Preferences are kept as they are changed".loc

    val new: MenuItem =
        if (Command.NEW in state.ownCommands) MenuItem(ownTitle(state, Command.NEW), keys.label(Command.NEW), Icons.Plus) { state.runs(Command.NEW) }
        else MenuItem(if (state.newMakesDocument) "New file".loc else "New…".loc, keys.label(Command.NEW), Icons.Plus, searchAs = "New".loc) { state.newDocument() }
    val open: MenuItem =
        if (Command.OPEN in state.ownCommands) MenuItem(ownTitle(state, Command.OPEN), keys.label(Command.OPEN), Icons.Directory) { state.runs(Command.OPEN) }
        else MenuItem("Open…".loc, keys.label(Command.OPEN), Icons.Directory) { state.chooseFile() }

    /** The files opened lately, in a menu of their own; a program that keeps its own list of them puts its own menu here. */
    val recent: MenuItem = recentDirectories(state.recent).let { directories ->
        val files = state.recent.map { file -> MenuItem(file.name, tip = file.shown, detail = directories[file]) { state.open(file) } }
        MenuItem(RECENT.loc, enabled = files.isNotEmpty(), children = files, tip = if (files.isEmpty()) "Nothing opened yet".loc else null)
    }

    /** What opens a directory, and those worked in lately, where the program works in one ([EditorProgram.directories]). */
    val directories: List<MenuItem> = if (!program.directories) emptyList() else {
        val worked = state.recentDirectories.map { directory -> MenuItem(directory.name, tip = directory.shown) { state.openDirectory(directory) } }
        listOf(
            MenuItem("Open a directory…".loc, icon = Icons.Directory) { state.chooseDirectory() },
            MenuItem(RECENT_DIRECTORIES.loc, enabled = worked.isNotEmpty(), children = worked, tip = if (worked.isEmpty()) "No directory opened yet".loc else null),
        )
    }
    val save: MenuItem = MenuItem("Save".loc, keys.label(Command.SAVE), Icons.Save, enabled = saves, tip = unsaved) { front?.let(state::save) }
    val saveAs: MenuItem = MenuItem("Save as…".loc, keys.label(Command.SAVE_AS), enabled = saves, tip = unsaved) { front?.let { state.saveAs(it) } }
    val close: MenuItem = MenuItem("Close".loc, keys.label(Command.CLOSE_TAB), enabled = front != null && state.closes(front), tip = if (front == null) noDocument else if (!state.closes(front)) "This tab always stays open".loc else null) { front?.let(state::close) }
    val showInFileManager: MenuItem? = if (state.platform.hasFileManager) showInFileManager(state, front) else null

    /** The document in front's own commands, as its exports (docs/ux-standards.md W7). */
    val document: List<MenuItem> = front?.commands().orEmpty()

    /** The front document's last step to undo and redo, by name, with their keys. */
    val undo: MenuItem = front?.undo.let { undo ->
        MenuItem(undo?.undoLabel ?: "Undo".loc, keys.label(Command.UNDO), Icons.Undo, enabled = undo?.canUndo == true, searchAs = "Undo".loc, tip = "Nothing to undo".loc.takeIf { undo?.canUndo != true }) { undo?.undo() }
    }
    val redo: MenuItem = front?.undo.let { undo ->
        MenuItem(undo?.redoLabel ?: "Redo".loc, keys.label(Command.REDO), Icons.Redo, enabled = undo?.canRedo == true, searchAs = "Redo".loc, tip = "Nothing to redo".loc.takeIf { undo?.canRedo != true }) { undo?.redo() }
    }

    /** What shows or hides the left pane, where the program's modules dock any panels there (the IDE's files). */
    val leftPanels: MenuItem? = if (!state.docks.holdsPanels(Pane.LEFT)) null else {
        val shown = state.docks.paneShown(Pane.LEFT)
        MenuItem(if (shown) "Hide the left panels".loc else "Show the left panels".loc, keys.label(Command.LEFT_PANELS)) { state.docks.showPane(Pane.LEFT, !shown) }
    }

    /** What shows or hides the bottom pane, where any panels dock there. */
    val bottomPanels: MenuItem? = if (!state.docks.holdsPanels(Pane.BOTTOM)) null else {
        val shown = state.docks.paneShown(Pane.BOTTOM)
        MenuItem(if (shown) "Hide the bottom panels".loc else "Show the bottom panels".loc, keys.label(Command.BOTTOM_PANELS)) { showOrHide(state, Pane.BOTTOM) }
    }

    /** What brings each panel that can show now to the front, for a View menu. */
    val panels: List<MenuItem> = panelEntries(state)

    /** The panels over the documents, each ticked while it is open, folded to its title or opened by its row. */
    val overPanels: List<MenuItem> = state.settings.overPanels?.let { over ->
        over.panels.map { panel -> MenuItem(panel.title(), icon = panel.icon, checked = !over[panel].collapsed) { over.fold(panel) } }
    }.orEmpty()
    val quickSearch: MenuItem = MenuItem("Quick search…".loc, keys.label(Command.QUICK_SEARCH), Icons.Search) { onSearch() }
    val preferences: MenuItem = MenuItem("Preferences".loc, keys.label(Command.PREFERENCES), Icons.Settings) { state.openPreferences() }
    val shortcuts: MenuItem = MenuItem("Keyboard shortcuts".loc, keys.label(Command.SHORTCUTS), Icons.Keyboard) { state.shortcutsOpen = true }
    val about: MenuItem? = program.about?.let { MenuItem("About {program}".loc("program" to program.name), icon = Icons.Info) { state.aboutOpen = true } }

    /**
     * What opens the feedback card, with the key the window hears ([feedbackKey]) where the program has no other use for
     * it. Null where the program takes no feedback, and where its own menu has an entry of this name. It is in every
     * program's menu: an order that leaves it out gets it beside [about] or [shortcuts].
     */
    val feedback: MenuItem? = state.feedback?.let { open -> MenuItem(FEEDBACK.loc, feedbackKey.takeIf { keys.command(it) == null }?.let(keys::text), Icons.Feedback, action = open) }
        ?.takeIf { leaves(program.menu(state)).none { it.label?.removeSuffix("…") == FEEDBACK.loc.removeSuffix("…") } }
    val quit: MenuItem? = if (state.platform.quits) MenuItem("Quit".loc, keys.label(Command.QUIT)) { state.quit() } else null

    // The program's own View menu, where it has one, lists the panels too, first: one menu of that name, not two.
    private val given = program.menu(state)
    private val view = if (panels.isEmpty()) null else given.firstOrNull { it.children != null && (it.label == PANELS.loc || it.label == PANELS) }

    /** The program's own entries ([EditorProgram.menu]), its View menu with the [panels] first. */
    val program: List<MenuItem> = given.map { if (it === view) it.after(panels) else it }

    /** Every row, the program's own too, in the order the host has them in by itself. */
    internal fun standard(): List<MenuItem> = buildList {
        add(new)
        addAll(program)
        add(MenuItem.SEPARATOR)
        add(open)
        add(recent)
        addAll(directories)
        add(save)
        add(saveAs)
        add(close)
        showInFileManager?.let(::add)
        if (document.isNotEmpty()) {
            add(MenuItem.SEPARATOR)
            addAll(document)
        }
        add(MenuItem.SEPARATOR)
        add(undo)
        add(redo)
        add(MenuItem.SEPARATOR)
        leftPanels?.let(::add)
        bottomPanels?.let(::add)
        if (panels.isNotEmpty() && view == null) add(MenuItem(PANELS.loc, children = panels))
        addAll(overPanels)
        add(quickSearch)
        add(preferences)
        add(shortcuts)
        feedback?.let(::add)
        about?.let(::add)
        quit?.let {
            add(MenuItem.SEPARATOR)
            add(it)
        }
    }
}

/** [items] with no line first, last or after another, as where what stood between two is not there now. */
private fun tidied(items: List<MenuItem>): List<MenuItem> = items.filterIndexed { at, item ->
    item !== MenuItem.SEPARATOR || (at > 0 && items[at - 1] !== MenuItem.SEPARATOR && items.drop(at).any { it !== MenuItem.SEPARATOR })
}.dropWhile { it === MenuItem.SEPARATOR }

/** Each panel that can show now, brought to the front with the keyboard, with its show command's key where the keymap has it. */
private fun panelEntries(state: HostDocuments): List<MenuItem> {
    val keys = state.settings.keymap
    return state.docks.panels.filter { showable(state, it) }.map { panel ->
        val key = keys.label(panel.command).takeIf { panel.command in keys.commands }
        MenuItem(panel.title.loc, key, panel.icon) { bring(state, panel) }
    }
}

/** This submenu with [first] before its own entries, a line between them. */
private fun MenuItem.after(first: List<MenuItem>): MenuItem = children.orEmpty().let { own -> holding(if (own.isEmpty()) first else first + MenuItem.SEPARATOR + own) }

/** This submenu with [entries] in place of its own. */
private fun MenuItem.holding(entries: List<MenuItem>): MenuItem =
    MenuItem(label, shortcut, icon, enabled = true, checked, entries, searchAs, detail = detail, header = header, deletes = deletes, action = action)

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
        tip = if (file != null) null else if (document == null) noDocument else if (document is PreferencesDocument) "Preferences are in no file of their own".loc else saveFirst,
    ) { file?.let { state.reveal(it) } }
}

/** Why nothing can be done to a document while none is open. */
internal val noDocument: String get() = "No document is open".loc

/** Why a document not yet saved is shown in no file manager. */
val saveFirst: String get() = "Save it first: it is in no file yet".loc

/** What acts among [items] and in the menus inside them; each is known by what it does, however a program shows it ([MenuItem.shownAs]). */
private fun leaves(items: List<MenuItem>): List<MenuItem> = items.filter { it.label != null }.flatMap { item -> item.children?.let(::leaves) ?: listOf(item) }

/** What quick search finds in a program: its menu's commands, the commands its modules add, and the files it opened lately. */
fun hostSearchables(state: HostDocuments, program: EditorProgram, onSearch: () -> Unit): List<SearchResult> = buildList {
    val keys = state.settings.keymap
    // The document in front's own actions, ranked a little above the rest.
    state.front?.let { front -> addAll(localSearchables(front.keyActions, keys)) }
    // Each entry by its own name, said to be from the submenus it is in, however deep: "Create cube", from
    // Entity › Shape. The files opened lately are found as files, below.
    fun walk(items: List<toolkit.ui.MenuItem>, group: String, icon: androidx.compose.ui.graphics.vector.ImageVector?) {
        for (item in items) {
            val label = item.label ?: continue
            if (item.header) continue
            val children = item.children
            if (children == null) {
                add(SearchResult((item.searchAs ?: label).removeSuffix("…"), group, SearchKind.COMMAND, item.icon ?: icon, item.shortcut, item.enabled, run = item.action))
            } else if (label != RECENT.loc) {
                walk(children, "$group › $label", item.icon ?: icon)
            }
        }
    }
    val rows = HostMenu(state, program, onSearch)
    val menu = arranged(state, program, rows)
    walk(menu, program.name, null)
    // The host's rows the program's order leaves out.
    if (program.menuOrder != null) {
        val placed = leaves(menu).mapTo(HashSet()) { it.action }
        walk(rows.standard().filter { row -> leaves(listOf(row)).none { it.action in placed } }, program.name, null)
    }
    // The commands the program's modules add.
    for (command in state.extensions.commands) add(SearchResult(command.title.loc, program.name, SearchKind.COMMAND, null, run = command.run))
    // The directory's files, as an IDE's quick search finds them, and those opened lately that are not among them.
    val listed = HashSet<FilePath>()
    state.workspace?.let { directory ->
        listed += state.directoryFiles
        for (file in state.directoryFiles) {
            val within = (file.parent ?: directory).relativeTo(directory).ifEmpty { directory.name }
            add(SearchResult(file.name, "in {directory}".loc("directory" to within), SearchKind.ASSET, Icons.File, verb = "open".loc(context = "what Enter does to a file"), what = "File".loc, file = file) { state.open(file) })
        }
    }
    for (file in state.recent) {
        if (file in listed) continue
        add(SearchResult(file.name, "in {directory}".loc("directory" to file.parent?.shown.orEmpty()), SearchKind.ASSET, program.icon, verb = "open".loc(context = "what Enter does to a file"), what = state.filesName, file = file) { state.open(file) })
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
        Command.QUIT -> if (state.platform.quits) state.quit() else return false
        Command.SHORTCUTS -> state.shortcutsOpen = true
        Command.BACK -> return state.step(back = true)
        Command.FORWARD -> return state.step(back = false)
        Command.LAST_USED_TAB -> return state.cycleUsed(1)
        Command.LONGEST_UNUSED_TAB -> return state.cycleUsed(-1)
        Command.REOPEN_TAB -> return state.reopen()
        Command.NEXT_AREA -> return state.windowAreas[state.active]?.turn(1) == true
        Command.PREVIOUS_AREA -> return state.windowAreas[state.active]?.turn(-1) == true
        Command.NEXT_TAB -> return state.cycle(1)
        Command.PREVIOUS_TAB -> return state.cycle(-1)
        Command.LARGER_INTERFACE -> settings.stepInterfaceSize(1)
        Command.SMALLER_INTERFACE -> settings.stepInterfaceSize(-1)
        Command.INTERFACE_AS_SET -> settings.interfaceSize = 1.0
        Command.LEFT_PANELS -> return showOrHide(state, Pane.LEFT)
        Command.BOTTOM_PANELS -> return showOrHide(state, Pane.BOTTOM)
        // The editing ones reach the document in front while it has the keys (HostDocuments.frontTakesKeys).
        else -> return state.runs(command) || state.docks.panelOf(command)?.let { showOrHide(state, it) } ?: (state.frontTakesKeys && front?.perform(command) == true)
    }
    return true
}

/** Shows [pane] or hides it. Whether it acted: not while nothing docks there, or a document covers the window. */
private fun showOrHide(state: HostDocuments, pane: Pane): Boolean {
    if (!state.docks.holdsPanels(pane) || state.front?.coversWindow == true) return false
    val hiding = state.docks.paneShown(pane)
    state.docks.showPane(pane, !hiding)
    // What had the keyboard there goes with the panels: the document in front takes it, as IntelliJ's editor
    // does as a tool window hides, so the next Alt+1 is heard.
    if (hiding) state.front?.takeKeyboard()
    return true
}

/**
 * The program's commands that act on it whatever has the keyboard, a text field included, as Save does; the panels' show
 * commands do too ([showCommand]). Those that go round the window's parts ([Command.NEXT_AREA]) are not among them: a
 * text whose own key is F6 or Shift+F6, as Rename in a code editor, keeps it, and any other lets it through.
 */
val HOST_COMMANDS = setOf(
    Command.NEW, Command.OPEN, Command.SAVE, Command.SAVE_AS, Command.CLOSE_TAB, Command.QUICK_SEARCH, Command.PREFERENCES, Command.SHORTCUTS, Command.QUIT,
    Command.LARGER_INTERFACE, Command.SMALLER_INTERFACE, Command.INTERFACE_AS_SET, Command.NEXT_TAB, Command.PREVIOUS_TAB, Command.LAST_USED_TAB,
    Command.LONGEST_UNUSED_TAB, Command.REOPEN_TAB, Command.LEFT_PANELS,
    Command.BOTTOM_PANELS,
)

/** The menu entry that opens the feedback card. */
const val FEEDBACK: SourceText = "Report bug / feedback…"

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


/** [text] with the keys [command] has in [keys] after it, for a tooltip, which draws those as keycaps (two spaces before them say so). */
fun withKeys(text: String, command: Command, keys: Keymap<Command>): String = keys.label(command)?.let { "{text}  ({keys})".loc("text" to text, "keys" to it) } ?: text
