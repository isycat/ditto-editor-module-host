package toolkit.ui.host

import java.awt.event.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Each system's held chords as it writes them, read as the toolkit's chords: GNOME's accelerators, Windows' input method hot keys, macOS's hot keys. */
class SystemKeysTest {
    @Test
    fun gnomesSettingsNameTheWindowMenuOnAltSpace() {
        val listed = """
            org.gnome.desktop.wm.keybindings activate-window-menu ['<Alt>space']
            org.gnome.desktop.wm.keybindings switch-input-source ['<Super>space', 'XF86Keyboard']
            org.gnome.desktop.wm.keybindings close ['<Alt>F4']
            org.gnome.desktop.wm.keybindings panel-run-dialog ['<Alt>F2']
            org.gnome.desktop.wm.keybindings move-to-workspace-left ['<Control><Shift><Alt>Left']
            org.gnome.desktop.wm.keybindings minimize @as []
        """.trimIndent()
        assertEquals(
            mapOf(
                SystemChord(KeyEvent.VK_SPACE, alt = true) to "the window menu",
                SystemChord(KeyEvent.VK_F4, alt = true) to "closing the window",
                SystemChord(KeyEvent.VK_F2, alt = true) to "the run dialog",
                SystemChord(KeyEvent.VK_LEFT, control = true, shift = true, alt = true) to "move to workspace left",
            ),
            X11Keys.gnomeChords(listed),
            "Super's chords and keys the toolkit never binds are left out",
        )
        assertEquals(SystemChord(KeyEvent.VK_K, control = true), X11Keys.accelerator("<Primary>k"))
        assertNull(X11Keys.accelerator("<Super>space"))
    }

    @Test
    fun keysymsAreTheXServersForTheKeysTheToolkitBinds() {
        assertEquals(0x20L, X11Keys.keysymOf(KeyEvent.VK_SPACE))
        assertEquals('k'.code.toLong(), X11Keys.keysymOf(KeyEvent.VK_K))
        assertEquals(0xFFBEL, X11Keys.keysymOf(KeyEvent.VK_F1))
        assertEquals(0xFF53L, X11Keys.keysymOf(KeyEvent.VK_RIGHT))
    }

    @Test
    fun windowsInputMethodHotKeysAsChords() {
        // MOD_CONTROL, either side's (MOD_LEFT | MOD_RIGHT), and the space bar: Chinese input methods' on and off.
        assertEquals(SystemChord(KeyEvent.VK_SPACE, control = true), Win32Keys.chordOf(0x2 or 0xC000, 0x20))
        assertEquals(SystemChord(KeyEvent.VK_SPACE, shift = true), Win32Keys.chordOf(0x4, 0x20))
        assertNull(Win32Keys.chordOf(0x400, 0x20), "one held with any modifiers")
        assertNull(Win32Keys.chordOf(0x2, 0xBA), "a key whose Windows code is not AWT's")
        // Asked only where a layout of their language is installed: Windows keeps them on an English system too.
        assertEquals(listOf(0x04, 0x11, 0x12, 0x04), listOf(0x10, 0x30, 0x50, 0x70).map(Win32Keys::languageOf))
    }

    @Test
    fun macHotKeysAsChordsWithCmdForCtrl() {
        // Spotlight: the space bar (49) with Command.
        assertEquals(SystemChord(KeyEvent.VK_SPACE, control = true), MacKeys.chordOf(49, 0x100000))
        // The screenshot of an area: 4 (21) with Command and Shift.
        assertEquals(SystemChord(KeyEvent.VK_4, control = true, shift = true), MacKeys.chordOf(21, 0x120000))
        assertEquals(SystemChord(KeyEvent.VK_K, alt = true), MacKeys.chordOf(40, 0x80000))
        assertNull(MacKeys.chordOf(49, 0x40000), "the input source's Control+Space: the toolkit binds no Control on a Mac")
    }
}
