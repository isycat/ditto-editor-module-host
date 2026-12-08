package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.rememberDialogState
import com.isycat.editormodule.Command
import toolkit.appshell.keys.Keymap
import toolkit.text.loc
import toolkit.ui.EditorTheme
import toolkit.ui.OffScreen
import toolkit.ui.Theme
import toolkit.ui.TitleBar
import toolkit.ui.host.AppDialog
import toolkit.ui.scaled

/** The keyboard shortcuts, [groups], as the person's [keymap] has them, in a window of their own; [focusable] as [toolkit.appshell.PreferencesWindow]'s. */
@Composable
fun ShortcutsWindow(keymap: Keymap<Command>, groups: List<ShortcutGroup>, focusable: Boolean = true, onClose: () -> Unit) {
    AppDialog(
        onCloseRequest = onClose, title = "Keyboard shortcuts".loc, state = rememberDialogState(position = OffScreen.dialogPosition, size = scaled(DpSize(560.dp, 640.dp))),
        focusable = focusable,
    ) {
        EditorTheme {
            TitleBar(Theme.colors.panel)
            ShortcutsContent(keymap, groups, Modifier.fillMaxSize())
        }
    }
}
