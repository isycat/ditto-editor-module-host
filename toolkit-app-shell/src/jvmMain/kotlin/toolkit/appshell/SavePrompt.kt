package toolkit.appshell

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import toolkit.text.loc
import toolkit.ui.EditorTheme
import toolkit.ui.OffScreen
import toolkit.ui.TabWindow
import toolkit.ui.Theme
import toolkit.ui.TitleBar
import toolkit.ui.scaled

/**
 * The question every program asks before work unsaved would be lost: "Save changes to …?", naming the one
 * document, or each of several, with Save (Enter; Save all for several), Don't save and Cancel (Escape).
 */
@Composable
fun SavePrompt(names: List<String>, onSave: () -> Unit, onDiscard: () -> Unit, onCancel: () -> Unit) {
    val one = names.size == 1
    toolkit.ui.host.AppDialog(
        onCloseRequest = onCancel,
        title = "Unsaved changes".loc,
        resizable = false,
        state = androidx.compose.ui.window.rememberDialogState(position = OffScreen.dialogPosition, size = scaled(DpSize(460.dp, if (one) 180.dp else 230.dp))),
        onPreviewKeyEvent = { event ->
            when {
                event.type != KeyEventType.KeyDown -> false
                event.key == Key.Enter || event.key == Key.NumPadEnter -> true.also { onSave() }
                event.key == Key.Escape -> true.also { onCancel() }
                else -> false
            }
        },
    ) {
        TitleBar(Theme.colors.panel)
        EditorTheme {
            SavePromptBody(names, onSave, onDiscard, onCancel, Modifier.fillMaxSize())
        }
    }
}

/** [open]'s save prompt, over [window] (the main one for null) where what it asks shows there; nothing while it asks nothing. */
@Composable
fun <D : Any> SavePrompt(open: OpenDocuments<D>, window: TabWindow<D>? = null) {
    val asked = open.asking?.takeIf { it.over === window } ?: return
    SavePrompt(asked.documents.map(open::title), onSave = open::saveAsked, onDiscard = open::discardAsked, onCancel = open::cancelAsked)
}
