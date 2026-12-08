package com.isycat.editormodule.host

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.TEXT_EDITING_CHORDS
import toolkit.appshell.keys.chordOf
import toolkit.ui.TextFocus

/**
 * One window's keys, in the same order on every target. [first], before what has the keyboard sees the key: only the
 * program's commands that act whatever has it ([HOST_COMMANDS], as Save). Then what has the keyboard, a text field
 * taking its own first. [last], for a key nothing took: the document in front's own actions, then the rest of the
 * program's commands. Where nothing in the interface has the keyboard (a view of a document's own), [only] takes the
 * key at once, so none is lost. While a field in this window ([text]) is typed in, the text keys are the field's, never
 * the program's; a field in another window has no say.
 */
class InputRouter(private val state: HostDocuments, val text: TextFocus, private val onSearch: () -> Unit) {
    /** [pressed], before what has the keyboard in the window sees it. Whether it was taken. */
    fun first(pressed: KeyChord): Boolean {
        TextFocus.keysIn(text)
        if (typed(pressed)) return false
        val command = state.settings.keymap.command(pressed) ?: return false
        return command in HOST_COMMANDS && perform(state, command, onSearch)
    }

    /** [pressed], which nothing that has the keyboard in the window took. Whether it was taken. */
    fun last(pressed: KeyChord): Boolean {
        if (typed(pressed)) return false
        val keymap = state.settings.keymap
        // A field being typed in, or about to be (quick search's, a name being given), has the keyboard, not the
        // document behind it. One action that cannot act now leaves its key to the program's commands.
        if (!text.typing) {
            keymap.action(pressed, state.front?.keyActions.orEmpty().filter { it.enabled() })?.let { action ->
                action.run()
                return true
            }
        }
        val command = keymap.command(pressed) ?: return false
        return perform(state, command, onSearch)
    }

    /** [pressed] where nothing in the interface has the keyboard: every step at once. Whether it was taken. */
    fun only(pressed: KeyChord): Boolean = first(pressed) || last(pressed)

    private fun typed(pressed: KeyChord): Boolean = text.typing && pressed in TEXT_EDITING_CHORDS
}

/**
 * A window's keys through Compose, as the browser and native frames take them: each pressed goes to [router]'s
 * [InputRouter.first] before what has the keyboard, and, where nothing took it, to [InputRouter.last].
 */
fun Modifier.routesKeys(router: InputRouter): Modifier =
    onPreviewKeyEvent { event -> event.type == KeyEventType.KeyDown && chordOf(event)?.let(router::first) == true }
        .onKeyEvent { event -> event.type == KeyEventType.KeyDown && chordOf(event)?.let(router::last) == true }
