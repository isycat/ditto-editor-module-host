package toolkit.appshell.keys

import toolkit.text.loc
import toolkit.ui.SearchKind
import toolkit.ui.SearchResult

/**
 * [actions], the actions of what is in front, as quick search finds them in every program: by their titles, said to be
 * their context's, with the keys [keymap] gives them, runnable where they can act now. What only moves the caret, as its
 * own keys say ([movesCaret]), is found once it is typed and never leads.
 */
fun localSearchables(actions: List<KeyAction>, keymap: Keymap<*>): List<SearchResult> = actions.map { action ->
    SearchResult(
        action.title.loc.removeSuffix("…"), action.context.title.loc, SearchKind.COMMAND, null, keymap.label(action), action.enabled(),
        local = true, leads = keymap.defaultsOf(action).none { it.movesCaret(keymap.mac) }, run = action.run,
    )
}

/**
 * Whether the chord is one every text field moves its caret by, or selects by as it does: the arrows, Home, End and the
 * page keys, with Shift too, and with Ctrl but for the arrows up and down, which move lines or scroll with it; on a Mac
 * the arrows left and right with Option, by a word.
 */
internal fun KeyChord.movesCaret(mac: Boolean): Boolean {
    if (then != null || macControl) return false
    val sideways = key == KeyCodes.LEFT || key == KeyCodes.RIGHT
    return when {
        alt -> mac && sideways && !control
        sideways || key == KeyCodes.HOME || key == KeyCodes.END || key == KeyCodes.PAGE_UP || key == KeyCodes.PAGE_DOWN -> true
        else -> (key == KeyCodes.UP || key == KeyCodes.DOWN) && !control
    }
}
