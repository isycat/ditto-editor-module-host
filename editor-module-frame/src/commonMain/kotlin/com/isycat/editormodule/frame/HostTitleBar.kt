package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.BottomBar
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DocumentTab
import com.isycat.compose.ditto.History
import com.isycat.compose.ditto.TabSet
import com.isycat.compose.ditto.TitleBar
import com.isycat.compose.ditto.TitleMenu
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.Dock
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostPanel
import com.isycat.editormodule.host.PreferencesDocument
import com.isycat.editormodule.host.WindowCarry
import com.isycat.editormodule.host.hostTitle
import com.isycat.editormodule.host.perform
import com.isycat.editormodule.host.saveFirst
import toolkit.files.FilePath
import toolkit.files.shown
import toolkit.text.loc
import toolkit.ui.FileIcons
import toolkit.ui.Icons
import toolkit.ui.InterfaceLook
import toolkit.ui.LocalAppIcon
import toolkit.ui.LocalCommandFailures
import toolkit.ui.SearchBar
import toolkit.ui.TabWindow
import toolkit.ui.Theme
import toolkit.ui.WindowControls
import toolkit.ui.follow
import toolkit.ui.inDitto
import toolkit.ui.keyCaps
import toolkit.ui.leavesKeyboard
import toolkit.ui.lettersOf
import toolkit.ui.rememberTabStrip
import toolkit.ui.rememberTitleWindow
import toolkit.ui.titleHistory

/** What marks the program's menu's rows, the first `host-menu:0`. */
const val HOST_MENU_TAG = "host-menu"

/**
 * A program's window's title bar: its mark and what it works on, its menu, its start where it has one, a tab for each
 * document and each panel docked in the middle, the program's and its modules' own signs, quick search, undo and redo,
 * and the window's buttons where its caption came off ([controls]). Tabs drag along it to a new order; pulled off it,
 * where the program [tearsOff], they go to another of its windows let go on that one's bar, or a window of their own.
 * In a program that opened under 600 wide it holds the mark, the menu, the front document's name, which lists them all, and
 * quick search; the rest is in [HostBottomBar].
 *
 * Never skipped: an undo stack tells no one of its changes, nor need what a program's tabs' icons and tips stand on.
 */
@Composable
@NonSkippableComposable
internal fun HostTitleBar(state: HostDocuments, program: EditorProgram, controls: WindowControls?, torn: TabWindow<EditorDocument>?, tearsOff: Boolean, carry: WindowCarry, onSearch: () -> Unit) {
    val keymap = state.settings.keymap
    val front = state.frontOf(torn)
    val failures = LocalCommandFailures.current
    val icon = program.icon
    TitleBar(
        program.titleBar?.invoke(state) ?: AnnotatedString(program.workingOn(state) ?: hostTitle(program)),
        mark = if (icon != null) rememberVectorPainter(icon) else LocalAppIcon.current,
        markTint = if (icon != null) program.accent else Color.Unspecified,
        window = if (controls == null) null else rememberTitleWindow(controls, state.settings.wideWindowButtons) {
            // One of tabs dragged out goes as its system's own way to close it has it go: its tabs back to the main one.
            if (torn == null) state.quit() else state.closeWindow(torn)
        },
        menu = { frameMenu(state, program, onSearch).inDitto(failures) },
        menuState = TitleMenu(
            state.menuOpen,
            { open ->
                state.menuOpen = open
                if (!open) state.submenusOpen = emptyList()
            },
            letters = if (program.menuLetters) ::lettersOf else null, tag = HOST_MENU_TAG, opened = state.submenusOpen,
        ),
        // The start, where a new document begins, as New shows it: always there, lit while in front.
        onHome = if (!program.startTab) null else ({
            state.active = torn
            state.showStart()
        }),
        atHome = front == null && (torn != null || state.middle == null),
        // New's keys only where New shows the start: no key does where it makes a document, or does what the program says.
        homeKeys = if (state.newMakesDocument || Command.NEW in state.ownCommands) emptyList() else keyCaps(keymap.label(Command.NEW)),
        tabs = hostTabs(state, program, front, torn, tearsOff, carry),
        onSearch = if (SearchBar.shown) onSearch else null, searchKeys = keyCaps(keymap.label(Command.QUICK_SEARCH)),
        history = hostHistory(state, front),
        // While the program still opens what the window shows, the bar is the window's alone: to move, put away or close.
        waiting = !state.takesInput,
        doors = Modifier.leavesKeyboard().pressesLeaveKeys(state),
    ) {
        HostSigns(state, program, torn)
    }
}

/** The undo and redo of the document in [front], for a bar's buttons, which follow its edits as its tab's mark does. */
@Composable
@NonSkippableComposable
private fun hostHistory(state: HostDocuments, front: EditorDocument?): History = front?.dirty.let {
    val keymap = state.settings.keymap
    titleHistory(
        front?.undo, keymap.label(Command.UNDO), keymap.label(Command.REDO),
        onUndo = { perform(state, Command.UNDO) }, onRedo = { perform(state, Command.REDO) },
    )
}

/** The program's own signs and buttons in the main window ([torn] null), then its modules', as the jobs a module's work runs. */
@Composable
@NonSkippableComposable
private fun RowScope.HostSigns(state: HostDocuments, program: EditorProgram, torn: TabWindow<EditorDocument>?) {
    if (torn == null) program.barStart(this, state)
    // None where no module adds one.
    for (item in state.extensions.barItems) {
        item()
        Spacer(Modifier.width(2.dp))
    }
}

/**
 * The bar at the foot of a program that opened in a window under 600 wide ([InterfaceLook.touch]), with what its title bar
 * has no room for: undo and redo, whose steps a long press lists, and the program's and its modules' own signs.
 *
 * Never skipped, as [HostTitleBar].
 */
@Composable
@NonSkippableComposable
internal fun HostBottomBar(state: HostDocuments, program: EditorProgram, torn: TabWindow<EditorDocument>?) =
    BottomBar(hostHistory(state, state.frontOf(torn)), Modifier.leavesKeyboard().pressesLeaveKeys(state)) { HostSigns(state, program, torn) }

/** The tabs of the window [torn] is, the main one where null: the panels docked in the middle first, then its documents, then the files still opening. */
@Composable
private fun hostTabs(state: HostDocuments, program: EditorProgram, front: EditorDocument?, torn: TabWindow<EditorDocument>?, tearsOff: Boolean, carry: WindowCarry): TabSet {
    // The program's own views beside its documents keep their place.
    val panels = if (torn == null) state.docks.tabs.getValue(Dock.CENTER).toList() else emptyList()
    val documents = state.documentsIn(torn)
    val opening = if (torn == null) state.opening.toList() else emptyList()
    val strip = rememberTabStrip(
        family = state.takeIf { tearsOff },
        onReceive = { key, index ->
            state.moveInto(key as EditorDocument, torn, (index - panels.size).coerceIn(0, documents.size))
            true
        },
        onLetGo = { letGo -> state.tearOff(letGo.key as EditorDocument, letGo.screen) },
    )
    // What is carried in from another program brings the tab it rests on to the front.
    SideEffect { carry.tabAt = { at -> strip.places.tabAt(at) ?: WindowCarry.Start.takeIf { strip.places.homeAt(at) } } }
    return TabSet(
        panels.map { panel -> DocumentTab(panel, panel.title.loc, panel.icon, fixed = true) } +
            documents.map { document -> documentTab(state, program, document) } +
            // A file still opening, as a tab saying so, where its document will show.
            opening.map { file -> DocumentTab(file, "Opening {file}…".loc("file" to file.name), program.icon ?: Icons.File, about = file.shown, fixed = true) },
        front ?: if (torn == null) state.middle else null,
        onFront = { key ->
            when (key) {
                is EditorDocument -> state.show(key)
                is HostPanel -> state.showPanel(key)
            }
        },
        onMove = { key, to ->
            val order = (documents - key as EditorDocument).toMutableList()
            order.add((to - panels.size).coerceIn(0, order.size), key)
            state.documents.follow(order, key)
        },
        onTear = if (tearsOff) strip::letGo else null,
        onKeep = { key -> (key as? EditorDocument)?.file?.let(state::keep) },
        // A phone's list of the documents ends in it.
        onAdd = if (!Ditto.touch && !program.newTab) null else ({
            state.active = torn
            program.onNewTab?.invoke(state) ?: perform(state, Command.NEW)
        }),
        look = InterfaceLook.tabs, ground = Theme.colors.window,
        closeKeys = state.settings.keymap.label(Command.CLOSE_TAB).orEmpty(),
        places = strip.places,
    )
}

/** [document]'s tab: named with its directory where another has its name, closing where the program lets it. */
private fun documentTab(state: HostDocuments, program: EditorProgram, document: EditorDocument): DocumentTab {
    val file: FilePath? = document.takeUnless { it.untitled }?.file
    val manager = state.platform.hasFileManager
    return DocumentTab(
        document, document.title, tabIcon(program, document), iconColor = tabIconColor(program, document),
        directory = file?.parent?.name.orEmpty(), path = file?.shown.orEmpty(),
        unsaved = state.unsaved(document), passing = state.previews(document), iconOnly = tabIconAlone(program, document),
        onReveal = if (manager && file != null) ({ state.reveal(file) }) else null, whyNoReveal = if (manager && document !is PreferencesDocument) saveFirst else "",
        about = tabTip(program, document) ?: file?.shown.orEmpty(),
        onClose = if (state.closes(document)) ({ state.close(document) }) else null,
    )
}

/** A document's icon on its tab: its own, else what the program knows of it ([EditorProgram.documentIcon]), else the program's. */
internal fun tabIcon(program: EditorProgram, document: EditorDocument): ImageVector =
    document.icon ?: program.documentIcon(document) ?: program.icon ?: Icons.File

/** What a document's icon on its tab is drawn in: its kind of file's colour, as lists of files draw it ([FileIcons]); the tab's own for one with none, or that shows its icon alone. */
internal fun tabIconColor(program: EditorProgram, document: EditorDocument): Color =
    if (tabIconAlone(program, document)) Color.Unspecified else document.file?.let(FileIcons.of)?.color ?: Color.Unspecified

/** Whether a document's tab shows its icon and no title: where it asks so ([EditorDocument.iconAlone]) and has an icon that tells it from others. */
internal fun tabIconAlone(program: EditorProgram, document: EditorDocument): Boolean =
    document.iconAlone && (document.icon ?: program.documentIcon(document)) != null

/** A document's tip on its tab: its own, else what the program knows of it ([EditorProgram.documentTip]). */
internal fun tabTip(program: EditorProgram, document: EditorDocument): String? = document.tip ?: program.documentTip(document)
