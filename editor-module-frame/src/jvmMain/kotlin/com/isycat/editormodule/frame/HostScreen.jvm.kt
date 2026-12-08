package com.isycat.editormodule.frame

import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.WindowState
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.swallowsChordSpace
import toolkit.files.FilePath
import toolkit.files.filePath
import toolkit.ui.AwtWindowControls

/**
 * [HostScreen] in an AWT [window] of Compose [windowState], [window] given once its caption came off: the space
 * Alt+Space types after a chord the keymap runs is the chord's ([swallowsChordSpace]), and the main window shows the
 * offer to open the program's files ([fileTypes]) across its top.
 */
@Composable
fun HostScreen(
    state: HostDocuments,
    program: EditorProgram,
    window: java.awt.Window?,
    windowState: WindowState,
    onSearch: () -> Unit,
    searching: Boolean = false,
    torn: toolkit.ui.TabWindow<EditorDocument>? = null,
    /** The offer to open the program's files when they are double-clicked, which the main window shows in a bar; none where it is never made. */
    fileTypes: toolkit.appshell.FileTypesOffer? = null,
) {
    val controls = if (window != null) remember(window, windowState) { AwtWindowControls(window, windowState) } else null
    val keymap = state.settings.keymap
    HostScreen(
        state, program, controls, onSearch, searching, torn,
        onPreviewKey = { swallowsChordSpace(keymap, it) },
        banner = {
            if (torn == null) fileTypes?.let { offer -> toolkit.appshell.FileTypesBar(offer) { lines -> lines.forEach(state.log::info) } }
        },
    )
}

// AWT's drop: the system's file list, opened as Open opens it.
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal actual fun Modifier.filesDropped(onDrop: (List<FilePath>) -> Boolean): Modifier = dragAndDropTarget(
    shouldStartDragAndDrop = { true },
    target = object : androidx.compose.ui.draganddrop.DragAndDropTarget {
        override fun onDrop(event: androidx.compose.ui.draganddrop.DragAndDropEvent): Boolean {
            val drop = event.nativeEvent as? java.awt.dnd.DropTargetDropEvent ?: return false
            if (!drop.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) return false
            drop.acceptDrop(java.awt.dnd.DnDConstants.ACTION_COPY)
            @Suppress("UNCHECKED_CAST")
            val files = (drop.transferable.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as List<java.io.File>).map { it.toPath().filePath }
            return onDrop(files)
        }
    },
)
