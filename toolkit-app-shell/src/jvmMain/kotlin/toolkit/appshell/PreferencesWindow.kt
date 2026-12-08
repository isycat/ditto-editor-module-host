package toolkit.appshell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.rememberDialogState
import toolkit.text.SourceText
import toolkit.text.loc
import toolkit.ui.EditorTheme
import toolkit.ui.Label
import toolkit.ui.LabelledIconButton
import toolkit.ui.Separator
import toolkit.ui.Theme
import toolkit.ui.TitleBar
import toolkit.ui.host.AppDialog
import toolkit.ui.LocalAppIcon
import toolkit.ui.scaled

/**
 * The person's own preferences, across projects, as every program shows them: a tab for each of [pages] across
 * the top, the one chosen below, and where they are kept at the foot. It opens at the page [first] names, by id or
 * title, else the first. A dialog of the program's window, so it stays over it rather than slipping behind; [focusable]
 * is false where the window must keep the keyboard (off the screen). It wears the program's [icon].
 */
@Composable
fun PreferencesWindow(
    pages: List<PreferencesPage>,
    first: String? = null,
    icon: Painter? = LocalAppIcon.current,
    focusable: Boolean = true,
    onClose: () -> Unit,
) {
    var shown by remember {
        mutableStateOf(first?.let { name -> pages.firstOrNull { it.id.equals(name, ignoreCase = true) || it.title.equals(name, ignoreCase = true) } } ?: pages.first())
    }
    AppDialog(
        onCloseRequest = onClose, title = "Preferences".loc, state = rememberDialogState(position = toolkit.ui.OffScreen.dialogPosition, size = scaled(DpSize(600.dp, 560.dp))),
        icon = icon, resizable = true, focusable = focusable,
    ) {
        EditorTheme {
            TitleBar(Theme.colors.header)
            PreferencesContent(pages, shown, Modifier.fillMaxSize()) { shown = it }
        }
    }
}
