package com.isycat.editormodule.frame

import androidx.compose.runtime.getValue
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import toolkit.files.FilePath
import toolkit.files.shown
import toolkit.text.loc
import toolkit.ui.WindowControls
import toolkit.ui.WindowTabBar
import toolkit.ui.StartTab
import toolkit.ui.follow
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.EditorDocument
import toolkit.ui.Icons
import toolkit.ui.MenuItem
import toolkit.ui.Theme
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import com.isycat.editormodule.host.routesKeys
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.documentMenu
import com.isycat.editormodule.host.hostMenu
import com.isycat.editormodule.host.hostTitle
import com.isycat.editormodule.host.withKeys

/**
 * A program's window below its title bar, as every program on the host has it: the tab bar, which on Windows is the
 * title bar too ([controls] given once the window's caption came off), with the program's menu behind the hamburger, a tab for each
 * document open and its unsaved mark, quick search and the front document's undo and redo; below it the document in
 * front, or the program's start; and across its top, what went wrong last, until it is put away.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun HostScreen(
    state: HostDocuments,
    program: EditorProgram,
    controls: WindowControls?,
    onSearch: () -> Unit,
    searching: Boolean = false,
    /** The window beside the main one this is, holding tabs dragged out to it; null for the main one. */
    torn: toolkit.ui.TabWindow<EditorDocument>? = null,
    /** Each key before what has the keyboard takes it: true where it was taken. */
    onPreviewKey: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { false },
    /** The window's keys, where they come through Compose alone (a page, a native window); null where the system's own hook routes them. */
    keys: com.isycat.editormodule.host.InputRouter? = null,
    /** What stands across the top of the window under its tab bar, as the desktop's offer to open the program's files. */
    banner: @Composable () -> Unit = {},
    /** Whether a tab pulled off the bar goes to another of the program's windows or one of its own; a program of one window keeps its tabs on its bar. */
    tearsOff: Boolean = true,
) {
    val settings = state.settings
    val keymap = settings.keymap
    val front = state.frontOf(torn)
    val documents = state.documentsIn(torn)
    // Files dropped on the window from the system's file manager open as Open opens them: the program's own files and those it
    // brings in, the rest passed over.
    // The tabs drag along the bar to a new order; pulled off it, into another of the program's windows let go on its bar,
    // or a window of their own where they are let go.
    val strip = toolkit.ui.rememberTabStrip(
        documents,
        family = state.takeIf { tearsOff },
        onReceive = { key, index -> state.moveInto(key as EditorDocument, torn, index).let { true } },
        onLetGo = if (tearsOff) { letGo -> state.tearOff(letGo.key as EditorDocument, letGo.screen) } else null,
    ) { key, order -> state.documents.follow(order.filterIsInstance<EditorDocument>(), key as EditorDocument) }
    HostEffects(state, program, front, torn)
    val keysBefore = remember { KeysBeforePress() }
    Column(
        Modifier.fillMaxSize().background(Theme.colors.window).filesDropped { files -> state.takesInput && state.openDropped(files) > 0 }
            .onPreviewKeyEvent(onPreviewKey)
            // Nor does what has the keyboard hear a key while the program still opens what the window shows: Enter would
            // press a button of its start. The system's own key that closes the window (Alt+F4) goes on to it.
            .onPreviewKeyEvent { event -> !state.takesInput && !(event.isAltPressed && event.key == Key.F4) }
            .sideButtons { back -> state.takesInput && (program.sideButton(state, back) || state.step(back)) }
            // A press anywhere but in the document in front takes the editing keys from it.
            .pressesGiveKeys(state, toFront = false, keysBefore)
            .let { if (keys != null) it.routesKeys(keys) else it },
    ) {
        val barTitle = program.titleBar?.invoke(state) ?: androidx.compose.ui.text.AnnotatedString(program.workingOn(state) ?: hostTitle(program))
        // While the program still opens what the window shows, the bar is the window's alone: to move, put away or close.
        androidx.compose.runtime.CompositionLocalProvider(toolkit.ui.LocalWindowBarOwnOnly provides !state.takesInput, LocalKeysBeforePress provides keysBefore) { WindowTabBar(
            controls, barTitle, settings.wideWindowButtons,
            menu = { HostMenu(state, { hostMenu(state, program, onSearch) }, letters = program.menuLetters) },
            tabs = {
                // The panels docked in the middle, the program's own views beside its documents, first.
                if (torn == null) for (panel in state.docks.tabs.getValue(com.isycat.editormodule.host.Dock.CENTER).toList()) key(panel) {
                    DocumentTab(panel.title.loc, panel.icon, front == null && state.middle === panel, null, key = panel) { state.showPanel(panel) }
                }
                for (document in documents) key(document) {
                    DocumentTab(
                        document.title, tabIcon(program, document), front === document, tabTip(program, document),
                        dirty = state.unsaved(document), onClose = if (state.closes(document)) ({ state.close(document) }) else null, strip = strip, key = document,
                        menuItems = { documentMenu(state, document) }, preview = state.previews(document),
                        iconAlone = tabIconAlone(program, document),
                    ) { state.show(document) }
                }
                // A file still opening, as a tab saying so, where its document will show.
                if (torn == null) for (file in state.opening.toList()) key(file) {
                    DocumentTab("Opening {file}…".loc("file" to file.name), program.icon ?: Icons.File, false, file.shown) {}
                }
            },
            actions = {
                if (torn == null) program.barStart(this, state)
                HostBarActions(state, front, searching, onSearch)
            },
            icon = program.icon,
            iconTint = program.accent,
            // The start, where a new document begins, as New shows it: the first tab, always there, lit while in front.
            startTab = if (!program.startTab) null else StartTab(withKeys("Start: a new document, or one to open".loc, Command.NEW, keymap), shown = front == null && (torn != null || state.middle == null)) {
                state.active = torn
                state.showStart()
            },
            strip = strip,
            // One of tabs dragged out goes as its system's own way to close it has it go: its tabs back to the main one.
            onClose = { if (torn == null) state.quit() else state.closeWindow(torn) },
        ) }
        // The first start's question which keys the person wants, where the program ships other programs' keys.
        if (torn == null) toolkit.appshell.keys.KeySchemeBar(keymap, program.name)
        banner()
        HostBody(state, program, front, torn)
    }
}


/** A document's icon on its tab: its own, else what the program knows of it ([EditorProgram.documentIcon]), else the program's. */
internal fun tabIcon(program: EditorProgram, document: EditorDocument): androidx.compose.ui.graphics.vector.ImageVector =
    document.icon ?: program.documentIcon(document) ?: program.icon ?: Icons.File

/** Whether a document's tab shows its icon and no title: where it asks so ([EditorDocument.iconAlone]) and has an icon that tells it from others. */
internal fun tabIconAlone(program: EditorProgram, document: EditorDocument): Boolean =
    document.iconAlone && (document.icon ?: program.documentIcon(document)) != null

/** A document's tip on its tab: its own, else what the program knows of it ([EditorProgram.documentTip]). */
internal fun tabTip(program: EditorProgram, document: EditorDocument): String? = document.tip ?: program.documentTip(document)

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
    /** Whether it shows its icon without its title, which its tip and a screen reader still say. */
    iconAlone: Boolean = false,
    onSelect: () -> Unit,
) {
    TabWithMenu(key ?: title, menuItems) { menuOpens ->
        toolkit.ui.WindowTab(
            title, icon, selected, tip, dirty, onClose,
            modifier = menuOpens,
            end = end,
            strip = strip,
            key = key ?: title,
            preview = preview,
            iconAlone = iconAlone,
            onSelect = onSelect,
        )
    }
}

/**
 * Files dropped on the window from the system's file manager, given to [onDrop], which says whether it took them. Each
 * system's window hands them over its own way.
 */
internal expect fun Modifier.filesDropped(onDrop: (List<FilePath>) -> Boolean): Modifier

/**
 * The mouse's back and forward buttons pressed anywhere in what this modifies that nothing under the pointer took, as
 * over the tab bar: told to [pressed], which takes the press where it did something.
 */
internal fun Modifier.sideButtons(pressed: (back: Boolean) -> Boolean): Modifier = composed {
    // The latest of what the buttons do, whatever the window recomposes with.
    val now by androidx.compose.runtime.rememberUpdatedState(pressed)
    sideButtonsOf { back -> now(back) }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun Modifier.sideButtonsOf(pressed: (back: Boolean) -> Boolean): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final)
            if (event.type != androidx.compose.ui.input.pointer.PointerEventType.Press) continue
            val back = when (event.button) {
                androidx.compose.ui.input.pointer.PointerButton.Back -> true
                androidx.compose.ui.input.pointer.PointerButton.Forward -> false
                else -> continue
            }
            val change = event.changes.firstOrNull() ?: continue
            if (!change.isConsumed && pressed(back)) change.consume()
        }
    }
}
