package toolkit.appshell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import toolkit.text.loc
import toolkit.ui.Label
import toolkit.ui.LabelledIconButton
import toolkit.ui.Separator
import toolkit.ui.Theme

/** The page of [pages] that [name] names, by id or title; the first where it names none. */
fun preferencesPageNamed(pages: List<PreferencesPage>, name: String?): PreferencesPage =
    name?.let { pages.firstOrNull { page -> page.id.equals(it, ignoreCase = true) || page.title.equals(it, ignoreCase = true) } } ?: pages.first()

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
