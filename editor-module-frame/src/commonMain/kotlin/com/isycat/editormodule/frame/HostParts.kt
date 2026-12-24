package com.isycat.editormodule.frame

import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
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
import toolkit.ui.leavesKeyboard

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
        androidx.compose.runtime.LaunchedEffect(state) { state.saveRestedEdits() }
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
fun RowScope.HostBarActions(
    state: HostDocuments,
    front: EditorDocument?,
    searching: Boolean,
    onSearch: () -> Unit,
) {
    val keymap = state.settings.keymap
    if (toolkit.ui.SearchBar.shown) {
        Tip("Search commands and files".loc) { toolkit.ui.SearchPill(keymap.label(Command.QUICK_SEARCH), Modifier.pressesLeaveKeys(state), hidden = searching, onClick = onSearch) }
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
    val panels = remember(state) {
        KeptPanels(state) { panel ->
            // One docked in the middle has the keyboard as a document does.
            if (panel.document) panel.panel.Content(state.panelPlace, Modifier.fillMaxSize())
            else PanelKeyboard(state, panel) { panel.panel.Content(state.panelPlace, Modifier.fillMaxSize()) }
        }
    }
    val middle: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize()) {
            // Each document in a composition of its own: what it remembers, a view's own window among it, is its own,
            // never the document shown before it in the same place.
            ShownOrKept(state, front, torn, panels) { program.start(state) }
            state.problem?.let { problem -> ProblemBar(problem, Modifier.align(Alignment.TopCenter)) { state.problem = null } }
            if (torn == null && state.leftTitles.isNotEmpty() && state.problem == null) LeftUnsavedBar(state, Modifier.align(Alignment.TopCenter))
        }
    }
    // The main window's documents with the modules' panels docked round them, in what the program wraps its work area
    // in, its status bar below; a window tabs were dragged out to, its documents alone.
    Box(Modifier.weight(1f).fillMaxWidth()) {
        if (torn == null) program.body {
            Box(Modifier.fillMaxSize()) {
                if (state.docks.panels.isNotEmpty()) {
                    val geometry = remember(state) { DockGeometry<HostPanel>() }
                    Column(Modifier.fillMaxSize()) {
                        // A dock of one panel shows it alone, no tab strip over it, unless the program asks for its tab.
                        DockedPanels(state.docks, geometry, centre = middle, loneTabs = program.loneTabs, keeps = panels::keeps) { panel -> panels.Content(panel) }
                    }
                    DockDropHighlight(state.docks, geometry)
                } else {
                    middle()
                }
                // What the modules draw over the main window, whichever of their panels show (EditorExtensionHost.layer).
                for (layer in state.extensions.layers) layer(state.panelPlace)
            }
        } else {
            middle()
        }
    }
    if (torn == null) program.statusBar?.invoke(state)
}

/**
 * A panel's [content], which takes the keyboard as its show command asks ([HostDocks.keyboardAsked]): the first thing in
 * it that can, as IntelliJ IDEA's tool windows do, else the panel itself, [raise] first bringing a window of its own to
 * the front. It tells the docks while the keyboard is in it ([HostDocks.keyboardIn]), for the command to hide it then.
 */
@Composable
internal fun PanelKeyboard(state: HostDocuments, panel: HostPanel, raise: () -> Unit = {}, content: @Composable () -> Unit) {
    val docks = state.docks
    val inside = remember { FocusRequester() }
    val itself = remember { FocusRequester() }
    // The panel itself takes the keyboard only where nothing in it does: Tab never stops at it.
    val alone = remember { booleanArrayOf(false) }
    val asked = docks.keyboardAsked
    androidx.compose.runtime.LaunchedEffect(asked) {
        // Once: the panel shown again later, by the person, keeps the keyboard where it is.
        if (asked?.panel != panel) return@LaunchedEffect
        docks.keyboardAsked = null
        raise()
        if (!inside.requestFocus(FocusDirection.Enter)) {
            alone[0] = true
            itself.requestFocus()
            alone[0] = false
        }
    }
    androidx.compose.runtime.DisposableEffect(panel) { onDispose { if (docks.keyboardIn == panel) docks.keyboardIn = null } }
    Box(
        Modifier.fillMaxSize()
            .focusRequester(inside)
            .onFocusChanged { focus -> if (focus.hasFocus) docks.keyboardIn = panel else if (docks.keyboardIn == panel) docks.keyboardIn = null }
            .focusGroup(),
    ) {
        content()
        Box(Modifier.focusRequester(itself).focusProperties { canFocus = alone[0] }.focusTarget())
    }
}

/** Work the program's last run left unsaved as it ended, crashed or killed: what it is, and whether to open it or let it go. */
@Composable
internal fun LeftUnsavedBar(state: HostDocuments, modifier: Modifier) {
    val left = state.leftTitles
    Row(
        modifier.padding(top = 10.dp).background(Theme.colors.panelRaised).padding(start = 14.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        toolkit.ui.Icon(Icons.Warning, tint = Theme.colors.warning)
        Spacer(Modifier.width(8.dp))
        val said = if (left.size == 1) {
            "{file} had changes not saved when {program} last ended.".loc("file" to left[0], "program" to state.programName)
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


/**
 * The program's menu behind the hamburger at the start of its tab bar. Its [items] are made as it opens: an undo stack
 * tells no one of its changes, nor need what a program's or a document's own entries stand on.
 */
@Composable
internal fun HostMenu(state: HostDocuments, items: () -> List<MenuItem>, letters: Boolean = false) {
    Box {
        IconButton(Icons.Menu, "The menu: new, open, save and close".loc, Modifier.leavesKeyboard().pressesLeaveKeys(state), selected = state.menuOpen, size = 30.dp) { state.menuOpen = !state.menuOpen }
        if (state.menuOpen) {
            PopupMenu(items(), onDismiss = { state.menuOpen = false; state.submenusOpen = emptyList() }, below = true, opened = state.submenusOpen, letters = letters, tags = HOST_MENU_TAG)
        }
    }
}



/**
 * Undo and redo for [undo], each named by the step it takes, with its keys in [keys]; [perform] runs them. Each has a
 * narrow arrow beside it listing its steps, to go back or forward several at once. An undo stack
 * tells no one of its changes, so they are drawn again whenever what holds them is, as by its document's edits: never
 * skipped.
 */
@Composable
@androidx.compose.runtime.NonSkippableComposable
fun UndoButtons(
    undo: toolkit.ui.model.DocumentHistory?,
    keys: Keymap<Command>,
    perform: (Command) -> Unit,
) {
    fun named(label: String, command: Command) = withKeys(label, command, keys)
    IconButton(Icons.Undo, named(undo?.undoLabel ?: "Undo".loc, Command.UNDO), enabled = undo?.canUndo == true) { perform(Command.UNDO) }
    StepsList(UNDO_STEPS_TAG, "Undo several".loc, undo?.canUndo == true, { undo?.history.orEmpty().asReversed() }) { taken -> undo?.let { it.jumpTo(it.history.size - taken) } }
    IconButton(Icons.Redo, named(undo?.redoLabel ?: "Redo".loc, Command.REDO), enabled = undo?.canRedo == true) { perform(Command.REDO) }
    StepsList(REDO_STEPS_TAG, "Redo several".loc, undo?.canRedo == true, { undo?.future.orEmpty() }) { taken -> undo?.let { it.jumpTo(it.history.size + taken) } }
}

/**
 * The steps undo or redo would take, the next first, as they stand now, behind a narrow button marked [tag]
 * ([enabled] where there are any): choosing the [n]th takes that many ([take] given how many), each row marked `[tag]:[n - 1]`.
 */
@Composable
private fun StepsList(tag: String, tooltip: String, enabled: Boolean, steps: () -> List<toolkit.ui.model.HistoryStep>, take: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(Icons.ChevronDown, tooltip, Modifier.testTag(tag), selected = open, enabled = enabled, size = 16.dp, iconSize = 12.dp) { open = !open }
        if (open) {
            val items = steps().mapIndexed { index, step -> MenuItem(step.name, action = { take(index + 1) }) }
            PopupMenu(items, onDismiss = { open = false }, below = true, tags = tag)
        }
    }
}

/** What marks the program's menu's rows, the first `host-menu:0`. */
const val HOST_MENU_TAG = "host-menu"

/** What marks undo's list of steps and its rows (`undo-steps:0` the next step back), and redo's. */
const val UNDO_STEPS_TAG = "undo-steps"
const val REDO_STEPS_TAG = "redo-steps"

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

/**
 * What opens quick search in [program]'s window, as its keys, search box and menu do and as a document asks
 * ([com.isycat.editormodule.extension.DocumentContext.quickSearch]): the program's own ([EditorProgram.search]), given
 * what the host's would find, else the host's, as [opens] shows it.
 */
@Composable
fun rememberHostSearch(state: HostDocuments, program: EditorProgram, opens: () -> Unit): () -> Unit {
    val shows = androidx.compose.runtime.rememberUpdatedState(opens)
    val search = androidx.compose.runtime.remember(state, program) { hostSearch(state, program) { shows.value() } }
    androidx.compose.runtime.LaunchedEffect(state.searchAsked) {
        if (state.searchAsked) {
            state.searchAsked = false
            search()
        }
    }
    return search
}

private fun hostSearch(state: HostDocuments, program: EditorProgram, opens: () -> Unit): () -> Unit {
    val own = program.search ?: return {
        state.lookForFiles()
        opens()
    }
    lateinit var search: () -> Unit
    search = {
        state.lookForFiles()
        own { com.isycat.editormodule.host.hostSearchables(state, program, search) }
    }
    return search
}

/** The document last shown that keeps itself composed ([EditorDocument.keptComposed]), while it is still open. */
private class KeptDocument {
    var document: EditorDocument? = null
}

/**
 * The document in front; with none, the panel docked in the middle the main window ([torn] null) shows, else the
 * program's [start]; and those kept out of sight: the document last shown that keeps itself composed, in the main
 * window, and the middle's panels that do ([panels]). Such a document stays composed while another shows, unplaced, so
 * it takes no pointer and draws nothing, and is laid out and drawn again as it shows, nothing composed anew; kept behind,
 * it tells the semantics nothing. Each document in a composition of its own: what it remembers, a view's own window among
 * it, is its own, never the document shown before it in the same place.
 */
@Composable
private fun ShownOrKept(state: HostDocuments, front: EditorDocument?, torn: toolkit.ui.TabWindow<EditorDocument>?, panels: KeptPanels, start: @Composable () -> Unit) {
    val kept = remember { KeptDocument() }
    if (torn == null) kept.document = (front?.takeIf { it.keptComposed } ?: kept.document)?.takeIf { it in state.documentsIn(null) }
    val keptShown = front != null && front === kept.document
    val middle = state.middle.takeIf { torn == null && front == null }
    // Come forward, it has the editing keys, until a press elsewhere takes them.
    androidx.compose.runtime.LaunchedEffect(front) { state.keysToFront = true }
    androidx.compose.ui.layout.Layout(
        content = {
            // Kept behind, nothing of it is told to the semantics: not to a screen reader, not to a test.
            Box(Modifier.fillMaxSize().then(if (keptShown) Modifier else Modifier.clearAndSetSemantics {})) {
                kept.document?.let { document ->
                    key(document) {
                        androidx.compose.runtime.CompositionLocalProvider(com.isycat.editormodule.extension.LocalDocumentShown provides keptShown) {
                            document.Content(Modifier.fillMaxSize())
                        }
                    }
                }
            }
            Box(Modifier.fillMaxSize()) {
                when {
                    front == null -> if (middle == null) start()
                    // A document in design shows its designing panel in its place (EditorPanel.designs).
                    !keptShown -> key(front) {
                        val designer = state.docks.designerOf(front)
                        if (designer != null) designer.panel.Content(state.designPlace, Modifier.fillMaxSize()) else front.Content(Modifier.fillMaxSize())
                    }
                }
            }
            val docked = if (torn == null) state.docks.tabs.getValue(com.isycat.editormodule.host.Dock.CENTER).filter { it === middle || panels.keeps(it) } else emptyList()
            OneShown(docked, middle, Modifier.fillMaxSize()) { panel -> panels.Content(panel) }
        },
        modifier = Modifier.fillMaxSize().pressesGiveKeys(state, toFront = true),
    ) { screens, constraints ->
        val shown = screens[if (keptShown) 0 else if (middle != null) 2 else 1].measure(constraints)
        layout(constraints.maxWidth, constraints.maxHeight) { shown.place(0, 0) }
    }
}

/**
 * A press here says where the editing keys go ([HostDocuments.keysToFront]): to the document in front for a press in
 * its area, from it for one elsewhere in the window. Heard before what is pressed hears it, the window's whole content
 * first and the document's area, inside it, after, so the nearer has the last word. The window's search box and menu
 * leave the keys where they were ([pressesLeaveKeys]).
 */
internal fun Modifier.pressesGiveKeys(state: HostDocuments, toFront: Boolean, before: KeysBeforePress? = null): Modifier = pointerInput(state, toFront) {
    awaitPointerEventScope {
        while (true) {
            if (awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).type == androidx.compose.ui.input.pointer.PointerEventType.Press) {
                before?.toFront = state.keysToFront
                state.keysToFront = toFront
                // A press anywhere lets the panel stepping Back and Forward go, before the panel pressed in takes them.
                if (!toFront) toolkit.ui.BackForwardFocus.letGo()
            }
        }
    }
}

/** Whether the document in front had the editing keys as the press now heard began, in the window it is in ([pressesLeaveKeys]). */
internal class KeysBeforePress {
    var toFront = true
}

/** The window's [KeysBeforePress], which its whole content's [pressesGiveKeys] keeps; null outside a window's screen. */
internal val LocalKeysBeforePress = androidx.compose.runtime.staticCompositionLocalOf<KeysBeforePress?> { null }

/**
 * A press here, in the window's bar, leaves the editing keys where they were: what it opens, quick search or the menu,
 * is put away again, and the person goes on where they were.
 */
@Composable
private fun Modifier.pressesLeaveKeys(state: HostDocuments): Modifier {
    val before = LocalKeysBeforePress.current ?: return this
    return pointerInput(state, before) {
        awaitPointerEventScope {
            while (true) {
                if (awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).type == androidx.compose.ui.input.pointer.PointerEventType.Press) state.keysToFront = before.toFront
            }
        }
    }
}
