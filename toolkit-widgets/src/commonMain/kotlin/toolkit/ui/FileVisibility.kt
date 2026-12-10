package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import toolkit.files.GitIgnore
import toolkit.files.Preferences
import toolkit.files.FilePath
import toolkit.text.loc

/**
 * What every file panel shows of a directory (the IDE's, the editor's source panel): dotfiles (a name starting with `.`)
 * and the files git ignores, each shown or hidden on its own, both hidden until the person shows them. One choice for
 * every panel and every program, kept for the next start.
 */
class FileVisibility(private val kept: Preferences? = Preferences.shared()) {
    var dotfiles: Boolean by mutableStateOf(kept?.read(DOTFILES_KEY)?.trim() == "true")
        private set
    var ignored: Boolean by mutableStateOf(kept?.read(IGNORED_KEY)?.trim() == "true")
        private set

    fun showDotfiles(shown: Boolean) {
        dotfiles = shown
        kept?.write(DOTFILES_KEY, shown.toString())
    }

    fun showIgnored(shown: Boolean) {
        ignored = shown
        kept?.write(IGNORED_KEY, shown.toString())
    }

    /** What a panel lists, as now chosen, by git's rules for its directory ([ignore], from [GitIgnore.of]; null outside a work tree). */
    fun filter(ignore: GitIgnore?): Filter = Filter(dotfiles, ignore.takeUnless { ignored })

    /** Whether a file or directory shows, by its name and git's rules ([ignore], none where ignored files show). */
    class Filter internal constructor(private val dotfiles: Boolean, private val ignore: GitIgnore?) {
        suspend fun shows(path: FilePath, directory: Boolean): Boolean {
            if (!dotfiles && path.name.startsWith(".")) return false
            return ignore == null || !ignore.ignored(path, directory)
        }

        /** Whether an entry of [dir] shows, by its [name], as [shows] says, git's rules for the directory read once for all of them. */
        suspend fun within(dir: FilePath): (name: String, directory: Boolean) -> Boolean {
            val rules = ignore?.within(dir)
            return { name, directory -> (dotfiles || !name.startsWith(".")) && (rules == null || !rules.ignored(name, directory)) }
        }

        companion object {
            /** Shows everything. */
            val ALL = Filter(dotfiles = true, ignore = null)

            /** Shows all but dotfiles, as a panel does by default outside a git work tree. */
            val HIDE_DOTFILES = Filter(dotfiles = false, ignore = null)
        }
    }

    companion object {
        /** The one every panel of this program shows by, so a choice in one holds in all. */
        val shared: FileVisibility by lazy { FileVisibility() }

        private const val DOTFILES_KEY = "files-show-dotfiles"
        private const val IGNORED_KEY = "files-show-ignored"
    }
}

/**
 * The eye at a file panel's top right: a menu with what the panel shows ([FileVisibility]), dotfiles and git-ignored
 * files, each ticked where shown. It stands over the panel's rows, which run under it.
 */
@Composable
fun FileVisibilityMenu(visibility: FileVisibility, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        IconButton(Icons.Eye, "What the files show".loc, selected = open) { open = true }
        if (open) PopupMenu(
            listOf(
                MenuItem("Dotfiles".loc, checked = visibility.dotfiles) { visibility.showDotfiles(!visibility.dotfiles) },
                MenuItem("Git-ignored files".loc, checked = visibility.ignored) { visibility.showIgnored(!visibility.ignored) },
            ),
            onDismiss = { open = false }, below = true,
        )
    }
}
