package toolkit.appshell

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.SettingsAside
import com.isycat.compose.ditto.SettingsPage
import com.isycat.compose.ditto.SettingsSection
import toolkit.text.SourceText
import toolkit.text.loc

/**
 * A page of Preferences: its [title], [icon] and tooltip [description] in the list (English, translated as shown), and
 * what it holds: settings by section ([of]), which the search over every page finds, or [content] with a layout of its
 * own, found by its title alone. [id] names it where an agent or a command asks for it, as its title does too. [pages]
 * stand under it in the list, as an IDE's settings nest a language's under its editor's.
 */
class PreferencesPage internal constructor(
    val title: SourceText,
    val icon: ImageVector,
    val description: SourceText,
    val id: String,
    internal val settings: @Composable (PreferencesPage) -> SettingsPage,
    val pages: List<PreferencesPage>,
) {
    constructor(
        title: SourceText, icon: ImageVector, description: SourceText, id: String = title.lowercase(), pages: List<PreferencesPage> = emptyList(),
        content: @Composable (Modifier) -> Unit,
    ) : this(title, icon, description, id, { page -> page.settingsPage(content = content) }, pages)

    /** It, then every page under it, as the list has them. */
    val withPages: List<PreferencesPage> get() = listOf(this) + pages.flatMap { it.withPages }

    /** What it holds, by itself, as Preferences shows it beside its list: for a window that lists the pages elsewhere. */
    @Composable
    fun Body(modifier: Modifier) = androidx.compose.runtime.key(id) { com.isycat.compose.ditto.SettingsPageBody(settings(this), modifier) }

    internal fun settingsPage(
        sections: List<SettingsSection> = emptyList(),
        onReset: (() -> Unit)? = null,
        changed: Boolean = sections.any { of -> of.settings.any { it.default != null } },
        top: (@Composable androidx.compose.foundation.layout.ColumnScope.(@Composable () -> Unit) -> Unit)? = null,
        content: (@Composable (Modifier) -> Unit)? = null,
        aside: SettingsAside? = null,
    ) = SettingsPage(id, title.loc, icon, sections, onReset, changed, description.loc, top = top, content = content, aside = aside)

    companion object {
        /**
         * A page of settings in [sections], in the words shown, asked for again as anything they read changes.
         * [onReset] puts the whole page back; by default it puts back each setting that says it is changed, and a page
         * of lists the person made, which has none to put back, gives [resets] false.
         * [aside] is what a thing picked on the page is set by, in a panel at the right, while one is; a press anywhere
         * else or Escape puts it away.
         */
        fun of(
            title: SourceText, icon: ImageVector, description: SourceText, id: String = title.lowercase(), pages: List<PreferencesPage> = emptyList(),
            resets: Boolean = true, onReset: (() -> Unit)? = null, aside: @Composable () -> SettingsAside? = { null }, sections: @Composable () -> List<SettingsSection>,
        ): PreferencesPage = PreferencesPage(title, icon, description, id, pages = pages, settings = { page ->
            val shown = sections()
            val eachBack = { for (section in shown) for (setting in section.settings) if (setting.default != null) setting.onDefault() }
            page.settingsPage(shown, if (resets) onReset ?: eachBack else null, aside = aside())
        })

        @Deprecated("Kept for programs built against 0.46.0", level = DeprecationLevel.HIDDEN)
        fun of(
            title: SourceText, icon: ImageVector, description: SourceText, id: String = title.lowercase(), pages: List<PreferencesPage> = emptyList(),
            resets: Boolean = true, onReset: (() -> Unit)? = null, sections: @Composable () -> List<SettingsSection>,
        ): PreferencesPage = of(title, icon, description, id, pages, resets, onReset, { null }, sections)
    }
}
