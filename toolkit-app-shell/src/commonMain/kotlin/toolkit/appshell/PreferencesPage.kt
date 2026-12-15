package toolkit.appshell

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import toolkit.text.SourceText

/**
 * A page of Preferences: its tab's [title], [icon] and tooltip [description] (English, translated as shown), and its [content]. [id] names it where
 * an agent or a command asks for it ([PreferencesWindow]'s first page), as its title does too. [pages] stand under it in
 * the rail, as an IDE's settings nest a language's under its editor's.
 */
class PreferencesPage(
    val title: SourceText,
    val icon: ImageVector,
    val description: SourceText,
    val id: String = title.lowercase(),
    val pages: List<PreferencesPage> = emptyList(),
    val content: @Composable (Modifier) -> Unit,
) {
    /** A page with none under it, as pages were made before they nested. */
    constructor(title: SourceText, icon: ImageVector, description: SourceText, id: String = title.lowercase(), content: @Composable (Modifier) -> Unit) :
        this(title, icon, description, id, emptyList(), content)

    /** It, then every page under it, as the rail lists them. */
    val withPages: List<PreferencesPage> get() = listOf(this) + pages.flatMap { it.withPages }
}
