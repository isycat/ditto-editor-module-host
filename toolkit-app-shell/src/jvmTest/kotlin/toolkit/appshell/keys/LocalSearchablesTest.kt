package toolkit.appshell.keys

import toolkit.ui.search
import kotlin.test.Test
import kotlin.test.assertEquals

/** What is in front's own actions in quick search: those that only move the caret never lead it. */
class LocalSearchablesTest {
    private val context = KeyContext("code", "Code editor")
    private fun action(title: String, vararg keys: KeyChord) = KeyAction(title.lowercase().replace(' ', '-'), title, "", context, keys.toList()) {}

    @Test
    fun theCaretsStepsComeLastUntilTheyAreTyped() {
        val actions = listOf(
            action("Caret left", KeyChord(KeyCodes.LEFT)),
            action("Caret a word right", KeyChord(KeyCodes.RIGHT, control = true)),
            action("Select to the document start", KeyChord(KeyCodes.HOME, control = true, shift = true)),
            action("Caret up", KeyChord(KeyCodes.UP)),
            action("Move the line up", KeyChord(KeyCodes.UP, control = true, shift = true)),
            action("Go to the next change", KeyChord(KeyCodes.DOWN, alt = true)),
            action("Find usages", KeyChord(KeyCodes.F1 + 6, alt = true)),
            action("Sort the lines"),
        )
        fun found(query: String) = search(localSearchables(actions, Keymap(emptyList<KeyCommand>(), mac = false)), query).map { it.title }
        assertEquals(
            listOf("Move the line up", "Go to the next change", "Find usages", "Sort the lines", "Caret left", "Caret a word right", "Select to the document start", "Caret up"), found(""),
        )
        assertEquals("Caret left", found("caret left").first())
    }

    @Test
    fun aMacsOptionArrowsMoveTheCaretByAWord() {
        val word = KeyChord(KeyCodes.LEFT, alt = true)
        assertEquals(listOf(true, false), listOf(true, false).map { word.movesCaret(it) })
        assertEquals(false, KeyChord(KeyCodes.UP, alt = true, shift = true).movesCaret(mac = true))
    }
}
