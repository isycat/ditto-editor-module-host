package toolkit.appshell.keys

import kotlin.test.Test
import kotlin.test.assertEquals

/** Chords as the keymap file and menus write them: two-key chords and macOS's Control key read back as written. */
class KeyChordTest {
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
}
