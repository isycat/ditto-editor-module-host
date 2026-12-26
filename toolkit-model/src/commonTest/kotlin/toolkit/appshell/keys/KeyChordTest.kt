package toolkit.appshell.keys

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Chords as the keymap file and menus write them: two-key chords and macOS's Control key read back as written. */
class KeyChordTest {
    @kotlin.test.AfterTest
    fun byName() {
        MacKeySigns.shown = false
    }

    @Test
    fun aMacsModifiersReadAsSignsWhereTheProgramShowsThemSo() {
        val all = KeyChord(KeyCodes.C, control = true, shift = true, alt = true, macControl = true)
        assertEquals("Ctrl+Cmd+Shift+Option+C", all.text(mac = true), "by name until it does")
        MacKeySigns.shown = true
        assertEquals("⌃⌥⇧⌘C", all.text(mac = true))
        assertEquals("⌘Page Up", KeyChord(KeyCodes.PAGE_UP, control = true).text(mac = true))
        assertEquals("⌘K ⌘C", KeyChord(KeyCodes.K, control = true, then = KeyChord(KeyCodes.C, control = true)).text(mac = true))
        assertEquals("Double ⇧", KeyChord.doubleTap(KeyCodes.SHIFT).text(mac = true))
        assertEquals("Double ⌃Page Up", KeyChord.doubleTap(KeyCodes.CONTROL, KeyCodes.PAGE_UP).text(mac = true))
        assertEquals("⌥", KeyChord.alone(KeyCodes.ALT).text(mac = true))
        assertEquals("MacCtrl+Ctrl+Shift+Alt+C", all.text(mac = false), "other systems' stay as they are")
        assertEquals("Ctrl+Cmd+Shift+Option+C", all.named(mac = true))
        assertEquals(all, KeyChord.parse(all.toString()), "and files as they were")
    }

    @Test
    fun aTwoKeyChordWritesBothKeysAndReadsBack() {
        val chord = KeyChord(KeyCodes.K, control = true).copy(then = KeyChord(KeyCodes.C, control = true))
        assertEquals("Ctrl+K Ctrl+C", chord.toString())
        assertEquals("Cmd+K Cmd+C", chord.text(mac = true))
        assertEquals(chord, KeyChord.parse("Ctrl+K Ctrl+C"))
        assertEquals(KeyChord(KeyCodes.K, control = true), chord.first)
    }

    @Test
    fun aKeyWhoseNameHasASpaceStillReadsAsOneKeyOrTwo() {
        assertEquals(KeyChord(KeyCodes.PAGE_UP, control = true), KeyChord.parse("Ctrl+Page Up"))
        assertEquals(KeyChord(KeyCodes.K, control = true).copy(then = KeyChord(KeyCodes.PAGE_UP)), KeyChord.parse("Ctrl+K Page Up"))
    }

    @Test
    fun macosControlKeyIsApartFromCmd() {
        val chord = KeyChord(KeyCodes.SPACE, macControl = true)
        assertEquals("Ctrl+Space", chord.text(mac = true))
        assertEquals("MacCtrl+Space", chord.toString())
        assertEquals(chord, KeyChord.parse("MacCtrl+Space"))
        assertEquals(KeyChord(KeyCodes.SPACE, control = true, macControl = true), KeyChord.parse("MacCtrl+Ctrl+Space"))
    }

    @Test
    fun aModifierAloneIsAChordLikeAnother() {
        val names = listOf(KeyCodes.ALT to "Alt", KeyCodes.SHIFT to "Shift", KeyCodes.CONTROL to "Ctrl", KeyCodes.META to "Meta")
        for ((key, name) in names) {
            val alone = KeyChord.alone(key)
            assertTrue(alone.loneModifier && !alone.doubleTap)
            assertEquals(name, alone.toString())
            assertEquals(alone, KeyChord.parse(name))
        }
        assertEquals(listOf("Option", "Cmd", "Ctrl"), listOf(KeyCodes.ALT, KeyCodes.META, KeyCodes.CONTROL).map { KeyChord.alone(it).text(mac = true) })
        assertFalse(KeyChord.doubleTap(KeyCodes.ALT).loneModifier)
        assertNull(KeyChord.parse("Alt Enter"), "a modifier alone is no key of a two-key chord")
        assertNull(KeyChord.parse("Ctrl+Alt"))
    }

    @Test
    fun aModifierAloneClashesWithItsDoubleTapOnlyAndIsKeptInTheFile() {
        fun command(id: String, vararg keys: KeyChord) = ProgramCommand(id, id, "", "Keys", keys.toList())
        val alt = KeyChord.alone(KeyCodes.ALT)
        val inspect = command("inspect")
        val enter = command("enter", KeyChord(KeyCodes.ENTER, alt = true))
        val twice = command("twice", KeyChord.doubleTap(KeyCodes.ALT))
        val twiceShift = command("twice-shift", KeyChord.doubleTap(KeyCodes.SHIFT))
        val commands = listOf(inspect, enter, twice, twiceShift)
        var file: String? = null
        val keymap = Keymap(commands, { file }, { file = it }, mac = false)
        assertEquals(twice, keymap.assign(inspect, alt))
        assertEquals(emptyList(), keymap.chords(twice))
        assertEquals(enter.defaults, keymap.chords(enter))
        assertEquals(twiceShift.defaults, keymap.chords(twiceShift))
        assertTrue("inspect = Alt\n" in file!!, file)
        assertEquals(inspect, Keymap(commands, { file }, mac = false).command(alt))
        assertEquals(inspect, keymap.assign(twice, KeyChord.doubleTap(KeyCodes.ALT)))
    }
}
