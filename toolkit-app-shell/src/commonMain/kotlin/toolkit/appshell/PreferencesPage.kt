package toolkit.appshell

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import toolkit.text.SourceText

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
