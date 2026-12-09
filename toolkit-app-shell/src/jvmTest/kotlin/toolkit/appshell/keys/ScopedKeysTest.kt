package toolkit.appshell.keys

import java.awt.event.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A module's keys acting in scopes of its own: run only where one is on, the most particular first, chosen and kept per key. */
class ScopedKeysTest {
    private val sketch = KeyScope("cad.sketch", "In a sketch", "in a sketch")
    private val picked = KeyScope("cad.picked", "With something picked", "with something picked")
    private val cad = KeyContext("cad", "CAD")
    private val delete = KeyChord(KeyEvent.VK_DELETE)

    private fun key(id: String, vararg scopes: KeyScope, run: () -> Unit = {}) =
        KeyAction(id, id, "", cad, listOf(delete), scopes = scopes.toList(), run = run)

    @Test
    fun aScopedKeyRunsOnlyWhereOneOfItsScopesIsOnTheMostParticularFirst() {
        val keymap = Keymap(emptyList<KeyCommand>(), mac = false)
        val removePoint = key("remove-point", sketch)
        val removePicked = key("remove-picked", picked, KeyScope.EVERYWHERE)
        val actions = listOf(removePicked, removePoint)
        assertSame(removePoint, keymap.action(delete, actions, listOf(sketch, picked, KeyScope.EVERYWHERE)), "in a sketch, the sketch's own")
        assertSame(removePicked, keymap.action(delete, actions, listOf(picked, KeyScope.EVERYWHERE)))
        assertNull(keymap.action(delete, actions, listOf(KeyScope.EVERYWHERE)), "removing what is picked acts where something is, until told to act everywhere")
        assertNull(keymap.action(delete, actions), "a scoped key never runs where no scope is asked about")
        keymap.scope(removePicked, setOf(picked, KeyScope.EVERYWHERE), actions)
        assertSame(removePicked, keymap.action(delete, actions, listOf(KeyScope.EVERYWHERE)))
    }

    @Test
    fun aKeysScopesAreKeptPerKeyAndReadBackByTheirIds() {
        var file: String? = null
        val keymap = Keymap(emptyList<KeyCommand>(), { file }, { file = it }, mac = false)
        val removePicked = key("remove-picked", picked, KeyScope.EVERYWHERE)
        keymap.scope(removePicked, setOf(KeyScope.EVERYWHERE), listOf(removePicked))
        assertTrue("scope.cad/remove-picked = EVERYWHERE" in file.orEmpty(), "everywhere is kept for a key that starts elsewhere: $file")
        assertTrue(keymap.isChanged(removePicked))
        val again = Keymap(emptyList<KeyCommand>(), { file }, mac = false)
        assertEquals(setOf(KeyScope.EVERYWHERE), again.scopesOf(removePicked))
        again.reset(removePicked)
        assertEquals(setOf(picked), again.scopesOf(removePicked), "reset, it acts where it starts")
    }

    @Test
    fun keysClashOnlyWhereTheirScopesMeet() {
        val keymap = Keymap(emptyList<KeyCommand>(), mac = false)
        val inSketch = key("close-sketch", sketch, picked)
        val onPicked = key("hide-picked", picked)
        val escape = KeyChord(KeyEvent.VK_ESCAPE)
        keymap.assign(inSketch, escape, listOf(inSketch, onPicked))
        assertNull(keymap.assign(onPicked, escape, listOf(inSketch, onPicked)), "one key in two scopes that never meet")
        assertEquals(listOf(escape), keymap.chords(inSketch))
        // Made to act with something picked too, the sketch's key takes it from the other there.
        keymap.scope(inSketch, setOf(sketch, picked), listOf(inSketch, onPicked))
        assertEquals(emptyList(), keymap.chords(onPicked))
    }

    @Test
    fun theHostsOwnScopesKeepTheirNamesInTheFile() {
        assertEquals(listOf("TOOL", "DOCUMENT", "VIEW", "EVERYWHERE"), KeyScope.entries.map { it.id })
        assertEquals(setOf(KeyScope.TOOL, sketch), KeyScope.read("TOOL, cad.sketch"))
        assertEquals("DOCUMENT,cad.sketch", KeyScope.written(setOf(sketch, KeyScope.DOCUMENT)))
    }

    @Test
    fun aCommandKeptInAScopeTheProgramHasNotActsEverywhere() {
        val save = ProgramCommand("save", "Save", "", "File", listOf(KeyChord(KeyEvent.VK_S, control = true)))
        var file: String? = null
        Keymap(listOf(save), { file }, { file = it }, mac = false, scopes = listOf(KeyScope.DOCUMENT, KeyScope.EVERYWHERE)).scope(save, setOf(KeyScope.DOCUMENT))
        val kept = file.orEmpty().replace("scope.save = DOCUMENT", "scope.save = Elsewhere")
        assertTrue("Elsewhere" in kept, kept)
        val keymap = Keymap(listOf(save), { kept }, mac = false, scopes = listOf(KeyScope.DOCUMENT, KeyScope.EVERYWHERE))
        assertEquals(setOf(KeyScope.EVERYWHERE), keymap.scopesOf(save))
        assertSame(save, keymap.command(KeyChord(KeyEvent.VK_S, control = true)))
    }

    @Test
    fun aHostScopeTheProgramDoesNotListStaysAsParticularAsTheHostHasIt() {
        val chord = KeyChord(KeyEvent.VK_ESCAPE)
        val leave = ProgramCommand("leave", "Leave", "", "Tools", listOf(chord))
        val close = ProgramCommand("close", "Close", "", "File", listOf(chord))
        val keymap = Keymap(listOf(close, leave), mac = false, scopes = listOf(KeyScope.DOCUMENT, KeyScope.EVERYWHERE))
        keymap.scope(leave, setOf(KeyScope.TOOL))
        assertSame(leave, keymap.command(chord, KeyScope.ALL), "with a tool chosen, the tool's command before one acting everywhere")
    }
}
