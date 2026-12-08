package toolkit.appshell.keys

import toolkit.text.loc
import toolkit.ui.SearchKind
import toolkit.ui.SearchResult

/**
 * [actions], the actions of what is in front, as quick search finds them in every program: by their titles, said to be
 * their context's, with the keys [keymap] gives them, runnable where they can act now.
 */
fun localSearchables(actions: List<KeyAction>, keymap: Keymap<*>): List<SearchResult> = actions.map { action ->
    SearchResult(
        action.title.loc.removeSuffix("…"), action.context.title.loc, SearchKind.COMMAND, action.icon, keymap.label(action), action.enabled(),
        local = true, run = action.run,
    )
}
