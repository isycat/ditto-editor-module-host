package com.isycat.editormodule.frame

import toolkit.files.filePath
import toolkit.files.shown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import toolkit.text.loc
import toolkit.ui.WindowTabBar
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowState
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.EditorDocument
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.MenuItem
import toolkit.ui.PopupMenu
import toolkit.ui.Theme
import toolkit.ui.Tip
import androidx.compose.ui.input.key.onPreviewKeyEvent
import toolkit.appshell.keys.Keymap
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import kotlin.math.roundToInt
import toolkit.ui.awaitPress
import com.isycat.editormodule.host.swallowsChordSpace
import com.isycat.editormodule.host.DockGeometry
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostPanel
import com.isycat.editormodule.host.documentMenu
import com.isycat.editormodule.host.hostMenu
import com.isycat.editormodule.host.hostTitle
import com.isycat.editormodule.host.perform
import com.isycat.editormodule.host.withKeys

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
    /** The offer to open the program's files when they are double-clicked, which the main window shows in a bar; none where it is never made. */
    fileTypes: toolkit.appshell.FileTypesOffer? = null,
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
                val files = (drop.transferable.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as List<java.io.File>).map { it.toPath().filePath }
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
        onLetGo = { letGo -> state.tearOff(letGo.key as EditorDocument, letGo.screen?.let { androidx.compose.ui.unit.IntOffset(it.x, it.y) }) },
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
            val said = entries.drop(after).lastOrNull { it.level != com.isycat.editormodule.Log.Level.INFO }
            seen = entries.lastOrNull()
            if (said != null) state.problem = said.message
        }
    }
    Column(
        Modifier.fillMaxSize().background(Theme.colors.window).dragAndDropTarget(shouldStartDragAndDrop = { true }, target = dropped)
            .onPreviewKeyEvent { swallowsChordSpace(keymap, it) },
    ) {
        WindowTabBar(
            window, windowState, state.workspace?.name ?: hostTitle(program), settings.wideWindowButtons,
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
                    DocumentTab("Opening {file}…".loc("file" to file.name), program.icon ?: Icons.File, false, file.shown) {}
                }
            },
            actions = {
                if (toolkit.ui.SearchBar.shown) {
                    Tip("Search commands and files".loc) { toolkit.ui.SearchPill(keymap.label(Command.QUICK_SEARCH), hidden = searching, onClick = onSearch) }
                    Spacer(Modifier.width(6.dp))
                }
                // The modules' signs, as the jobs a module's work runs: none where no module adds one.
                for (item in state.extensions.barItems) {
                    item()
                    Spacer(Modifier.width(2.dp))
                }
                // The buttons follow the front document's edits, as its tab's mark does.
                front?.dirty
                UndoButtons(front?.undo, keymap) { command -> perform(state, command) }
            },
            icon = program.icon,
            iconTint = program.accent,
            // The start, where a new document begins, as New shows it: the first tab, always there, lit while in front.
            startTab = StartTab(withKeys("Start: a new document, or one to open".loc, Command.NEW, keymap), shown = front == null) {
                state.active = torn
                state.showStart()
            },
            strip = strip,
            onClose = state::quit,
        )
        // The offer to open the program's files, across the top of the main window.
        if (torn == null) fileTypes?.let { offer -> toolkit.appshell.FileTypesBar(offer) { lines -> lines.forEach(state.log::info) } }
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
                    // A dock of one panel shows it alone, no tab strip over it (the IDE's files).
                    DockedPanels(state.docks, geometry, centre = middle, loneTabs = false) { panel -> panel.panel.Content(state.panelPlace, Modifier.fillMaxSize()) }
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
            "{file} had changes not saved when {program} last ended.".loc("file" to left[0].title, "program" to state.programName)
        } else {
            "{count} {files} had changes not saved when {program} last ended.".loc(left.size, "{count} {files} had changes not saved when {program} last ended.", "files" to state.filesName, "program" to state.programName)
        }
        Label(said, Modifier.weight(1f, fill = false), maxLines = 2)
        Spacer(Modifier.width(12.dp))
        toolkit.ui.Button(if (left.size == 1) "Open it".loc else "Open them".loc, primary = true) { state.openLeftUnsaved() }
        Spacer(Modifier.width(6.dp))
        toolkit.ui.Button(if (left.size == 1) "Let it go".loc else "Let them go".loc) { state.letLeftUnsavedGo() }
    }
}


/** The program's menu behind the hamburger at the start of its tab bar. */
@Composable
private fun HostMenu(state: HostDocuments, items: List<MenuItem>) {
    Box {
        IconButton(Icons.Menu, "The menu: new, open, save and close".loc, selected = state.menuOpen, size = 30.dp) { state.menuOpen = !state.menuOpen }
        if (state.menuOpen) PopupMenu(items, onDismiss = { state.menuOpen = false; state.submenuOpen = null }, below = true, opened = state.submenuOpen)
    }
}



/**
 * Undo and redo for [undo], each named by the step it takes, with its keys in [keys]; [perform] runs them. An undo stack
 * tells no one of its changes, so they are drawn again whenever what holds them is, as by its document's edits: never
 * skipped.
 */
@Composable
@androidx.compose.runtime.NonSkippableComposable
fun UndoButtons(undo: toolkit.ui.model.UndoStack?, keys: Keymap<Command>, perform: (Command) -> Unit) {
    fun named(label: String, command: Command) = withKeys(label, command, keys)
    IconButton(Icons.Undo, named(undo?.undoLabel ?: "Undo".loc, Command.UNDO), enabled = undo?.canUndo == true) { perform(Command.UNDO) }
    IconButton(Icons.Redo, named(undo?.redoLabel ?: "Redo".loc, Command.REDO), enabled = undo?.canRedo == true) { perform(Command.REDO) }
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
        toolkit.ui.WindowTab(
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
