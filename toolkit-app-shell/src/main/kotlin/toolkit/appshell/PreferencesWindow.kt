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
 * A page of Preferences: its tab's [title], [icon] and tooltip [description] (English, translated as shown), and its [content]. [id] names it where
 * an agent or a command asks for it ([PreferencesWindow]'s first page), as its title does too.
 */
class PreferencesPage(
    val title: SourceText,
    val icon: ImageVector,
    val description: SourceText,
    val id: String = title.lowercase(),
    val content: @Composable (Modifier) -> Unit,
)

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

/** What the Preferences window shows under its title bar: a tab for each of [pages], [shown] below, where they are kept at the foot. */
@Composable
fun PreferencesContent(pages: List<PreferencesPage>, shown: PreferencesPage, modifier: Modifier, onShow: (PreferencesPage) -> Unit) {
    // The window's own title names it; the page starts with what it holds.
    Column(modifier.background(Theme.colors.panel)) {
        Row(Modifier.fillMaxWidth().background(Theme.colors.header).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            for (page in pages) {
                LabelledIconButton(page.icon, page.title.loc, page.description.loc, selected = shown === page) { onShow(page) }
                Spacer(Modifier.width(2.dp))
            }
        }
        shown.content(Modifier.weight(1f))
        Separator()
        Label(
            "Saved for you on this computer, not in any project.".loc,
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = Theme.type.small, color = Theme.colors.textMuted, maxLines = 2,
        )
    }
}
