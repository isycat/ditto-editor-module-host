package com.isycat.editormodule.frame

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.DockGeometry
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostPanel
import com.isycat.editormodule.host.perform
import com.isycat.editormodule.host.withKeys
import kotlin.math.roundToInt
import toolkit.appshell.keys.Keymap
import toolkit.text.loc
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.MenuItem
import toolkit.ui.PopupMenu
import toolkit.ui.ProblemBar
import toolkit.ui.Theme
import toolkit.ui.Tip
import toolkit.ui.awaitPress

// The parts of a program's window every frame draws alike, the desktop's and a browser page's: what runs behind it,
// its tab bar's end, and the document in front with the modules' panels docked round it.

/**
 * What runs behind a program's main window ([torn] null): documents saving by themselves where Preferences say so, as
 * the window loses the keyboard, as another document comes forward and once edits have rested; and what the program's
 * modules say went wrong shown as the host's own problems are, where the program asks.
 */
@Composable
fun HostEffects(state: HostDocuments, program: EditorProgram, front: EditorDocument?, torn: toolkit.ui.TabWindow<EditorDocument>?) {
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
}

/**
 * The tab bar's end: quick search's pill where the person shows it, the modules' signs, and undo and redo for the
 * document in front.
 */
@Composable
fun RowScope.HostBarActions(state: HostDocuments, front: EditorDocument?, searching: Boolean, onSearch: () -> Unit) {
    val keymap = state.settings.keymap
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
}

/**
 * Below the tab bar: the document in front, or the program's start, across its top what went wrong last until it is put
 * away; in the main window ([torn] null) with the modules' panels docked round it and what they draw over it.
 */
@Composable
fun ColumnScope.HostBody(state: HostDocuments, program: EditorProgram, front: EditorDocument?, torn: toolkit.ui.TabWindow<EditorDocument>?) {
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
                DockedPanels(state.docks, geometry, centre = middle, loneTabs = false) { panel -> PanelKeyboard(state, panel) { panel.panel.Content(state.panelPlace, Modifier.fillMaxSize()) } }
            }
            DockDropHighlight(state.docks, geometry)
        } else {
            middle()
        }
        // What the modules draw over the main window, whichever of their panels show (EditorExtensionHost.layer).
        if (torn == null) for (layer in state.extensions.layers) layer(state.panelPlace)
    }
}

/**
 * A docked panel's [content], which takes the keyboard as its show command asks ([HostDocks.keyboardAsked]): the first
 * thing in it that can, as IntelliJ IDEA's tool windows do. It tells the docks while the keyboard is in it
 * ([HostDocks.keyboardIn]), for the command to hide it then.
 */
@Composable
private fun PanelKeyboard(state: HostDocuments, panel: HostPanel, content: @Composable () -> Unit) {
    val docks = state.docks
    val requester = remember { androidx.compose.ui.focus.FocusRequester() }
    val asked = docks.keyboardAsked
    androidx.compose.runtime.LaunchedEffect(asked) {
        // Once: the panel shown again later, by the person, keeps the keyboard where it is.
        if (asked?.panel == panel) {
            requester.requestFocus()
            docks.keyboardAsked = null
        }
    }
    Box(
        Modifier.fillMaxSize()
            .focusRequester(requester)
            .onFocusChanged { focus -> if (focus.hasFocus) docks.keyboardIn = panel else if (docks.keyboardIn == panel) docks.keyboardIn = null }
            .focusGroup(),
    ) { content() }
}

/** Work the program's last run left unsaved as it ended, crashed or killed: what it is, and whether to open it or let it go. */
@Composable
internal fun LeftUnsavedBar(state: HostDocuments, modifier: Modifier) {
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
internal fun HostMenu(state: HostDocuments, items: List<MenuItem>) {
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
 * A tab whose right-click opens its [menuItems] where it is pressed: [tab] draws it, given the modifier that does so.
 */
@Composable
fun TabWithMenu(key: Any, menuItems: (() -> List<MenuItem>)?, tab: @Composable (menuOpens: Modifier) -> Unit) {
    var menu by remember { mutableStateOf<androidx.compose.ui.unit.IntOffset?>(null) }
    var origin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    Box(Modifier.onGloballyPositioned { origin = it.positionInRoot() }) {
        tab(
            if (menuItems != null) {
                Modifier.pointerInput(key) {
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
        )
        menu?.let { at ->
            val items = menuItems?.invoke().orEmpty()
            if (items.isNotEmpty()) PopupMenu(items, onDismiss = { menu = null }, at = at) else menu = null
        }
    }
}
