package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.WindowState
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.swallowsChordSpace
import toolkit.ui.AwtWindowControls
import toolkit.ui.ownTitleBar

/**
 * [HostScreen] in an AWT [window] of Compose [windowState], [window] given once its caption came off: the space
 * Alt+Space types after a chord the keymap runs is the chord's ([swallowsChordSpace]), and the main window shows the
 * offer to open the program's files ([fileTypes]).
 */
@Composable
fun HostScreen(
    state: HostDocuments,
    program: EditorProgram,
    window: java.awt.Window?,
    windowState: WindowState,
    onSearch: () -> Unit,
    torn: toolkit.ui.TabWindow<EditorDocument>? = null,
    /** The offer to open the program's files when they are double-clicked, which the main window shows as its notice; none where it is never made. */
    fileTypes: toolkit.appshell.FileTypesOffer? = null,
) {
    val controls = if (window != null) remember(window, windowState) { AwtWindowControls(window, windowState) } else null
    val keymap = state.settings.keymap
    HostScreen(
        state, program, controls, onSearch, torn,
        onPreviewKey = { swallowsChordSpace(keymap, it) },
        fileTypes = fileTypes,
    )
}

/**
 * The controls of the window this is in for a title bar of the program's own, as [StartTitleBar], once its caption came
 * off; null where the system keeps it, and until then. The window is opened with `AppWindow(ownTitleBar = true)`, with
 * the same [windowState].
 */
@Composable
fun androidx.compose.ui.window.WindowScope.rememberWindowControls(windowState: WindowState): toolkit.ui.WindowControls? {
    val window = window
    return if (ownTitleBar()) remember(window, windowState) { AwtWindowControls(window, windowState) } else null
}
