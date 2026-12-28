package toolkit.appshell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Preferences
import com.isycat.compose.ditto.SettingsPage
import toolkit.text.loc
import toolkit.ui.Theme

/** The page of [pages], or of the pages under them, that [name] names, by id or title; the first where it names none. */
fun preferencesPageNamed(pages: List<PreferencesPage>, name: String?): PreferencesPage =
    name?.let { pages.flatMap { it.withPages }.firstOrNull { page -> page.id.equals(it, ignoreCase = true) || page.title.equals(it, ignoreCase = true) } } ?: pages.first()

/**
 * All of Preferences: its [pages] in a list at the left, under a search over the settings of all of them, the one [shown]
 * lit with its sections under it; its settings beside them, and where they are kept at the foot of the list. A click on
 * a page shows it ([onShow]).
 *
 * Under 600 wide the list comes first, and a page takes its place. Which of the two shows is [listed], and [onListed]
 * hears it change, for a program whose Back goes from the page to the list; null leaves it to Preferences.
 */
@Composable
fun PreferencesContent(
    pages: List<PreferencesPage>, shown: PreferencesPage, modifier: Modifier, listed: Boolean? = null, onListed: (Boolean) -> Unit = {}, onShow: (PreferencesPage) -> Unit,
) {
    var query by remember { mutableStateOf("") }

    // Only what shows is asked for its settings: a page of every command is long, and the search alone needs them all.
    @Composable
    fun settingsOf(page: PreferencesPage): SettingsPage = key(page.id) {
        val own = if (page.id == shown.id || query.isNotEmpty()) page.settings(page) else page.settingsPage()
        SettingsPage(own.key, own.name, own.icon, own.sections, own.onReset, own.changed, own.about, page.pages.map { settingsOf(it) }, own.top, own.content, own.aside)
    }
    BoxWithConstraints(modifier.background(Theme.colors.window)) {
        CompositionLocalProvider(LocalOneColumn provides (maxWidth < 600.dp)) {
            Preferences(
                pages.map { settingsOf(it) }, shown.id, { id -> onShow(preferencesPageNamed(pages, id)) },
                foot = "Saved for you on this computer, not in any project.".loc, query = query, onQuery = { query = it }, listed = listed, onListed = onListed,
            )
        }
    }
}

/** Whether Preferences is under 600 wide, where the design has a setting's name above its field, which takes the whole width. */
internal val LocalOneColumn = compositionLocalOf { false }

@Deprecated("Kept for programs built against 0.46.0", level = DeprecationLevel.HIDDEN)
@Composable
fun PreferencesContent(pages: List<PreferencesPage>, shown: PreferencesPage, modifier: Modifier, onShow: (PreferencesPage) -> Unit) =
    PreferencesContent(pages, shown, modifier, null, {}, onShow)
