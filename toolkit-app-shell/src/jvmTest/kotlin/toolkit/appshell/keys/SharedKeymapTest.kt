package toolkit.appshell.keys

import java.awt.event.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** One keymap file for every program of a product: each binds its own commands and keeps the others' lines as read. */
class SharedKeymapTest {
    private class Own(override val id: String, override val defaults: List<KeyChord>) : KeyCommand {
        override val title = id
        override val explains = id
        override val heading = "Own"
    }

    private val ctrlJ = KeyChord(KeyEvent.VK_J, control = true)
    private val code = KeyContext("code", "Code editor")
    private val duplicate = KeyDeclaration("duplicate-lines", "Duplicate lines", "", code, listOf(KeyChord(KeyEvent.VK_D, control = true)))

    @Test
    fun aProgramKeepsTheLinesOfCommandsOnlyOthersHave() {
        var file: String? = "scheme = Mine\n[Mine]\nfour-views = Ctrl+Alt+F\nscope.frame = TOOL\n"
        val ide = Keymap(listOf(WindowCommands.CLOSE_TAB, WindowCommands.NEXT_TAB), { file }, { file = it }, mac = false)
        ide.assign(WindowCommands.CLOSE_TAB, ctrlJ)
        val written = file!!
        assertTrue("four-views = Ctrl+Alt+F" in written, "the editor's own command, unknown here, kept: $written")
        assertTrue("scope.frame = TOOL" in written, "its scope kept too: $written")
        val editor = Keymap(listOf(Own("four-views", emptyList()), WindowCommands.CLOSE_TAB), { file }, mac = false)
        assertEquals(listOf(ctrlJ), editor.chords(WindowCommands.CLOSE_TAB), "a window command rebound in one program holds in another")
        assertEquals("Ctrl+Alt+F", editor.label(editor.commands.first()))
    }

    @Test
    fun whereAKeptKeyActsIsKeptWithItsChords() {
        val sketch = KeyScope("SKETCH", "In a sketch", "in a sketch")
        val scoped = KeyDeclaration("finish", "Finish", "", code, listOf(ctrlJ), scopes = listOf(sketch, KeyScope.TOOL))
        var theirs: String? = null
        val keeper = Keymap(emptyList<KeyCommand>(), { theirs }, { theirs = it }, mac = false)
        var mine: String? = null
        val program = Keymap(emptyList<KeyCommand>(), { mine }, { mine = it }, mac = false)
        program.keepActionsIn(setOf(scoped.key)) { keeper }
        // Kept twice, as by two windows sharing the settings: one keeper all the same.
        program.keepActionsIn(setOf(scoped.key)) { keeper }
        program.scope(scoped, setOf(KeyScope.TOOL), listOf(scoped))
        assertEquals(setOf(KeyScope.TOOL), keeper.scopesOf(scoped), "changed in the keymap that keeps it")
        assertEquals(setOf(KeyScope.TOOL), program.scopesOf(scoped), "and read from it")
        assertEquals(null, mine, "never in the program's own")
        assertTrue(program.isChanged(scoped))
    }

    @Test
    fun anActionReboundInOneProgramHoldsInAnother() {
        var file: String? = null
        val editor = Keymap(listOf(WindowCommands.PREFERENCES), { file }, { file = it }, mac = false)
        editor.assign(duplicate, ctrlJ, listOf(duplicate))
        val ide = Keymap(listOf(WindowCommands.CLOSE_TAB), { file }, mac = false)
        assertEquals(listOf(ctrlJ), ide.chords(duplicate))
        assertEquals(listOf(ctrlJ), Keymap(emptyList<KeyCommand>(), { file }).chords(duplicate))
    }

    @Test
    fun twoProgramsOpenTogetherKeepEachOthersChanges() {
        var file: String? = null
        val editor = Keymap(listOf(WindowCommands.PREFERENCES, WindowCommands.CLOSE_TAB), { file }, { file = it }, mac = false)
        val ide = Keymap(listOf(WindowCommands.CLOSE_TAB, WindowCommands.NEXT_TAB), { file }, { file = it }, mac = false)
        // The editor rebinds Preferences and a code key, then the IDE, which read the file before, rebinds Next tab.
        editor.assign(WindowCommands.PREFERENCES, ctrlJ)
        editor.assign(duplicate, KeyChord(KeyEvent.VK_D, control = true, shift = true), listOf(duplicate))
        val ctrlL = KeyChord(KeyEvent.VK_L, control = true)
        ide.assign(WindowCommands.NEXT_TAB, ctrlL)
        val again = Keymap(listOf(WindowCommands.PREFERENCES, WindowCommands.NEXT_TAB), { file }, mac = false)
        assertEquals(listOf(ctrlJ), again.chords(WindowCommands.PREFERENCES), "the editor's change is kept: $file")
        assertEquals(listOf(ctrlL), again.chords(WindowCommands.NEXT_TAB), "the IDE's too")
        assertEquals(listOf(KeyChord(KeyEvent.VK_D, control = true, shift = true)), ide.chords(duplicate), "and the IDE takes up the editor's code key")
        // A key reset in one goes back to its default for both.
        editor.reset(duplicate)
        assertEquals(listOf(ctrlL), Keymap(listOf(WindowCommands.NEXT_TAB), { file }, mac = false).chords(WindowCommands.NEXT_TAB), "a reset elsewhere keeps the IDE's key")
        assertEquals(duplicate.defaults, Keymap(emptyList<KeyCommand>(), { file }).chords(duplicate))
    }

    @Test
    fun macOsHasItsOwnDefaultsForTheWindowCommands() {
        val mac = Keymap(listOf(WindowCommands.CLOSE_TAB), mac = true)
        assertEquals(listOf(KeyChord(KeyEvent.VK_W, control = true)), mac.chords(WindowCommands.CLOSE_TAB))
        assertEquals("Cmd+W", mac.label(WindowCommands.CLOSE_TAB))
    }

    @Test
    fun actionsKeptInAnotherProgramsKeymapAreReadAndChangedThere() {
        var own: String? = null
        var other: String? = "scheme = Mine\n[Mine]\ncode/duplicate-lines = Ctrl+J\nfour-views = Ctrl+Alt+F\n"
        val theirs = Keymap(emptyList<KeyCommand>(), { other }, { other = it }, mac = false)
        val program = Keymap(listOf(WindowCommands.PREFERENCES), { own }, { own = it }, mac = false)
        var keptThere = true
        program.keepActionsIn(setOf(duplicate.key)) { if (keptThere) theirs else null }
        assertEquals(listOf(ctrlJ), program.chords(duplicate), "read from the other program's keymap")
        assertTrue(program.isChanged(duplicate))
        // A change is made there, with the lines it has of other commands kept.
        val ctrlK = KeyChord(KeyEvent.VK_K, control = true)
        program.assign(duplicate, ctrlK, listOf(duplicate))
        assertTrue("code/duplicate-lines = Ctrl+K" in other!! && "four-views = Ctrl+Alt+F" in other!!, "changed there, the rest kept: $other")
        assertEquals(null, own, "nothing written to the program's own")
        assertEquals(listOf(ctrlK), program.chords(duplicate))
        // Kept here again: the program's own keys, the defaults.
        keptThere = false
        assertEquals(duplicate.defaults, program.chords(duplicate))
        assertEquals(false, program.isChanged(duplicate))
        program.assign(duplicate, ctrlJ, listOf(duplicate))
        assertTrue("code/duplicate-lines = Ctrl+J" in own!!, "changed in the program's own: $own")
        assertTrue("code/duplicate-lines = Ctrl+K" in other!!, "the other's left as it was")
    }

    @Test
    fun controlSpaceIsQuickSearchsOnAMacToo() {
        val all = listOf(WindowCommands.QUICK_SEARCH, WindowCommands.NEXT_TAB, WindowCommands.PREVIOUS_TAB)
        val mac = Keymap(all, mac = true)
        val chord = KeyChord(KeyCodes.SPACE, macControl = true)
        assertEquals(WindowCommands.QUICK_SEARCH, mac.command(chord))
        assertEquals(listOf(WindowCommands.QUICK_SEARCH), all.filter { chord in mac.chords(it) })
        assertEquals("Cmd+K", mac.label(WindowCommands.QUICK_SEARCH))
    }
}
