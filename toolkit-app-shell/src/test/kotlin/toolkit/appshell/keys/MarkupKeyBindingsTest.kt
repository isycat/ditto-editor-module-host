package toolkit.appshell.keys

import toolkit.ui.MarkupChord
import toolkit.ui.MarkupCommand
import java.awt.event.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The bug report picture's keys run through the keymap: the defaults, then the keys the person chose instead. */
class MarkupKeyBindingsTest {
    @Test
    fun theKeysPageRebindsTheMarkupsKeys() {
        val keymap = Keymap(emptyList<KeyCommand>(), mac = false)
        val keys = MarkupKeyBindings.of(keymap)
        assertEquals(MarkupCommand.ELLIPSE, keys.command(MarkupChord(KeyEvent.VK_E)))
        assertEquals(MarkupCommand.REDO, keys.command(MarkupChord(KeyEvent.VK_Z, control = true, shift = true)))
        assertEquals("E", keys.label(MarkupCommand.ELLIPSE))
        val ellipse = MarkupKeyBindings.DECLARED.getValue(MarkupCommand.ELLIPSE)
        keymap.assign(ellipse, KeyChord(KeyEvent.VK_O), MarkupKeyBindings.DECLARED.values.toList())
        assertEquals(MarkupCommand.ELLIPSE, keys.command(MarkupChord(KeyEvent.VK_O)))
        assertNull(keys.command(MarkupChord(KeyEvent.VK_E)))
        assertEquals("O", keys.label(MarkupCommand.ELLIPSE))
    }

    @Test
    fun noTwoMarkupCommandsShareADefaultKey() {
        val chords = MarkupKeyBindings.DECLARED.values.flatMap { it.defaults }
        assertEquals(chords.size, chords.toSet().size, "$chords")
    }
}
