package toolkit.appshell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import toolkit.text.loc
import toolkit.ui.Button
import toolkit.ui.EditorTheme
import toolkit.ui.Label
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
            Column(Modifier.fillMaxSize().background(Theme.colors.panel).padding(18.dp)) {
                Label(if (one) "Save changes to {document}?".loc("document" to names[0]) else "Save changes to {count} document?".loc(names.size, "Save changes to {count} documents?"), style = Theme.type.heading, maxLines = 2)
                Spacer(Modifier.height(8.dp))
                if (!one) {
                    Label(names.joinToString(", "), color = Theme.colors.textSecondary, maxLines = 3)
                    Spacer(Modifier.height(6.dp))
                }
                Label("Your changes are lost if you don't save them.".loc, color = Theme.colors.textSecondary)
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Button("Don't save".loc, onClick = onDiscard)
                    Spacer(Modifier.width(8.dp))
                    Button("Cancel".loc, onClick = onCancel)
                    Spacer(Modifier.width(8.dp))
                    Button(if (one) "Save".loc else "Save all".loc, primary = true, onClick = onSave)
                }
            }
        }
    }
}

/** [open]'s save prompt, over [window] (the main one for null) where what it asks shows there; nothing while it asks nothing. */
@Composable
fun <D : Any> SavePrompt(open: OpenDocuments<D>, window: TabWindow<D>? = null) {
    val asked = open.asking?.takeIf { it.over === window } ?: return
    SavePrompt(asked.documents.map(open::title), onSave = open::saveAsked, onDiscard = open::discardAsked, onCancel = open::cancelAsked)
}
