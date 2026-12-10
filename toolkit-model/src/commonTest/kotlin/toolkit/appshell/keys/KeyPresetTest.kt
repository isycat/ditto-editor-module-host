package toolkit.appshell.keys

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Shipped schemes ([KeyPreset]): asked for on the first start, bound as they say, and changed only in a copy. */
class KeyPresetTest {
    private val find = ProgramCommand("find", "Find", "", "Edit", listOf(KeyChord(KeyCodes.F, control = true)))
    private val comment = ProgramCommand("comment", "Comment", "", "Edit", listOf(KeyChord(KeyCodes.SLASH, control = true)))
    private val ctrlKC = KeyChord(KeyCodes.K, control = true).copy(then = KeyChord(KeyCodes.C, control = true))
    private val other = KeyPreset("Other", mapOf("comment" to listOf(ctrlKC), "find" to emptyList()))

    private fun keymap(file: () -> String?, write: (String) -> Unit = {}) = Keymap(listOf(find, comment), file, write, mac = false, presets = listOf(other))

    @Test
    fun withNoKeymapFileItIsTheFirstStartAndAChoiceIsKept() {
        var file: String? = null
        val keys = keymap({ file }, { file = it })
        assertTrue(keys.firstStart)
        assertEquals(listOf(Keymap.STANDARD, "Other"), keys.schemes)
        keys.startWith("Other")
        assertEquals(listOf(ctrlKC), keys.chords(comment))
        assertEquals(emptyList(), keys.chords(find), "a preset leaves without keys what the other program has none for")
        assertEquals(listOf(ctrlKC), keys.command(ctrlKC)?.let(keys::chords))
        val again = keymap({ file })
        assertFalse(again.firstStart)
        assertEquals("Other", again.scheme)
        assertEquals(listOf(ctrlKC), again.chords(comment))
        assertFalse("[Other]" in file!!, "a shipped scheme's keys are not written: $file")
    }

    @Test
    fun startingWithTheStandardSchemeIsKeptToo() {
        var file: String? = null
        keymap({ file }, { file = it }).startWith(Keymap.STANDARD)
        assertNotNull(file)
        assertFalse(keymap({ file }).firstStart)
    }

    @Test
    fun aChangeToAPresetIsMadeInACopyOfIt() {
        var file: String? = "scheme = Other\n"
        val keys = keymap({ file }, { file = it })
        val ctrlG = KeyChord(KeyCodes.G, control = true)
        keys.assign(find, ctrlG)
        assertEquals(Keymap.MY_KEYS, keys.scheme)
        assertEquals(listOf(ctrlG), keys.chords(find))
        assertEquals(listOf(ctrlKC), keys.chords(comment), "the copy keeps the preset's other keys")
        keys.choose("Other")
        assertEquals(emptyList(), keys.chords(find), "the preset itself is as shipped")
        assertEquals(listOf(Keymap.STANDARD, "Other", Keymap.MY_KEYS), keys.schemes)
        assertNotNull(keys.nameProblem("Other"))
        assertNotNull(keys.rename("Mine"), "a preset keeps its name")
    }

    @Test
    fun aPersonsSchemeIsRenamedRemovedAndPutBackAsItWas() {
        var file: String? = "scheme = ${Keymap.STANDARD}\n"
        val keys = keymap({ file }, { file = it })
        val ctrlG = KeyChord(KeyCodes.G, control = true)
        keys.assign(find, ctrlG)
        assertEquals(Keymap.MY_KEYS, keys.scheme, "Standard is shipped: the change is made in a copy")
        assertEquals(null, keys.rename("Mine"))
        assertEquals("Mine", keymap({ file }).scheme, "the name is kept")
        val removed = assertNotNull(keys.remove())
        assertEquals(Keymap.STANDARD, keys.scheme, "removing it binds Standard")
        assertEquals(listOf(KeyChord(KeyCodes.F, control = true)), keys.chords(find))
        keys.restore(removed)
        assertEquals("Mine", keys.scheme)
        assertEquals(listOf(ctrlG), keys.chords(find), "and it is put back as it was")
        assertEquals(listOf(ctrlG), keymap({ file }).chords(find))
    }

    @Test
    fun anotherProgramsPresetInUseAndItsSectionsAreKept() {
        // The file another program wrote: its preset "Theirs" in use, and a scheme of the person's named as our preset.
        var file: String? = "scheme = Theirs\n[Other]\nfind = Ctrl+J\n"
        val keys = keymap({ file }, { file = it })
        assertEquals(Keymap.STANDARD, keys.scheme, "a preset this program lacks binds the standard keys here")
        keys.choose("Other")
        keys.choose(Keymap.STANDARD)
        assertTrue("find = Ctrl+J" in file!!, "the other program's section named as our preset is kept: $file")
        var theirs: String? = "scheme = Theirs\n"
        keymap({ theirs }, { theirs = it }).startWith("Other")
        assertEquals("scheme = Theirs\n", theirs, "answered elsewhere already: the answer stands, nothing written")
    }

    @Test
    fun aTwoKeyChordTakesTheKeyItStartsWithFromTheCommandThatHadIt() {
        val ctrlK = KeyChord(KeyCodes.K, control = true)
        var file: String? = null
        val keys = keymap({ file }, { file = it })
        keys.assign(find, ctrlK)
        assertEquals(find, keys.assign(comment, ctrlKC))
        assertEquals(emptyList(), keys.chords(find), "Ctrl+K alone could never run once Ctrl+K Ctrl+C starts with it")
        assertTrue(keys.startsChord(ctrlK))
    }

    @Test
    fun aCommaKeyReadsBackFromTheFile() {
        var file: String? = null
        val keys = keymap({ file }, { file = it })
        val ctrlComma = KeyChord(KeyCodes.COMMA, control = true)
        keys.assign(find, ctrlComma)
        keys.assign(comment, ctrlComma.copy(shift = true))
        assertEquals(listOf(ctrlComma), keymap({ file }).chords(find), "$file")
        assertEquals(listOf(ctrlComma.copy(shift = true)), keymap({ file }).chords(comment), "$file")
    }
    @Test
    fun aProgramsOwnStandardKeysBindAndEachProgramKeepsItsOwnForWhatThePersonLeft() {
        val f4 = KeyChord(KeyCodes.F4)
        var file: String? = null
        val ours = Keymap(listOf(find, comment), { file }, { file = it }, mac = false, standard = mapOf("find" to listOf(f4)))
        assertEquals(listOf(f4), ours.chords(find), "the program's standard scheme binds its own keys")
        assertEquals(listOf(f4), ours.defaultsOf(find))
        assertFalse(ours.isChanged(find))
        val ctrlG = KeyChord(KeyCodes.G, control = true)
        ours.assign(comment, ctrlG)
        assertFalse("find" in file!!, "keys left as the program's standard has them are not written: $file")
        ours.reset(comment)
        ours.assign(find, ctrlG)
        ours.reset(find)
        assertEquals(listOf(f4), ours.chords(find), "a reset gives the program's own keys back")
        // Another program sharing the file, without those standard keys, keeps the declared ones.
        val theirs = Keymap(listOf(find, comment), { file }, mac = false)
        assertEquals(find.defaults, theirs.chords(find))
    }
}
