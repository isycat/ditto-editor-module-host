package com.isycat.editormodule.frame

import toolkit.files.filePath
import toolkit.files.shown
import toolkit.text.loc
import toolkit.ui.WindowTabBar
import toolkit.ui.StartTab
import toolkit.ui.follow
import androidx.compose.foundation.background
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.WindowState
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.EditorDocument
import toolkit.ui.Icons
import toolkit.ui.MenuItem
import toolkit.ui.Theme
import androidx.compose.ui.input.key.onPreviewKeyEvent
import com.isycat.editormodule.host.swallowsChordSpace
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.documentMenu
import com.isycat.editormodule.host.hostMenu
import com.isycat.editormodule.host.hostTitle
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
    HostEffects(state, program, front, torn)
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
                HostBarActions(state, front, searching, onSearch)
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
        HostBody(state, program, front, torn)
    }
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
    TabWithMenu(key ?: title, menuItems) { menuOpens ->
        toolkit.ui.WindowTab(
            title, icon, selected, tip, dirty, onClose,
            modifier = menuOpens,
            end = end,
            strip = strip,
            key = key ?: title,
            preview = preview,
            onSelect = onSelect,
        )
    }
}
