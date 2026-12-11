package toolkit.appshell.keys

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import java.awt.event.InputEvent
import kotlin.test.Test
import kotlin.test.assertEquals

/** A key typed with AltGr, which Windows reports with Ctrl and Alt, is no Ctrl+Alt chord: `{` on a German keyboard. */
class AltGraphChordTest {
    private val component = java.awt.Canvas()

    /** The key as the JVM host's window hands it to Compose: the AWT event it came from carried with it. */
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private fun pressed(modifiers: Int): KeyEvent {
        val awt = java.awt.event.KeyEvent(component, java.awt.event.KeyEvent.KEY_PRESSED, 0L, modifiers, java.awt.event.KeyEvent.VK_7, '7')
        return KeyEvent(
            Key(awt.keyCode), KeyEventType.KeyDown, awt.keyChar.code,
            isCtrlPressed = awt.isControlDown, isMetaPressed = awt.isMetaDown, isAltPressed = awt.isAltDown, isShiftPressed = awt.isShiftDown,
            nativeEvent = awt,
        )
    }

    @Test
    fun altGraphsCtrlAndAltAreNotTheChords() {
        val altGraph = InputEvent.CTRL_DOWN_MASK or InputEvent.ALT_DOWN_MASK or InputEvent.ALT_GRAPH_DOWN_MASK
        assertEquals(KeyChord(java.awt.event.KeyEvent.VK_7), chordOf(pressed(altGraph)))
    }

    @Test
    fun ctrlAltIsStillCtrlAlt() {
        val ctrlAlt = InputEvent.CTRL_DOWN_MASK or InputEvent.ALT_DOWN_MASK
        // As the system names Ctrl+Alt: Control apart from Cmd on macOS (KeyChord.pressed).
        assertEquals(KeyChord.pressed(java.awt.event.KeyEvent.VK_7, true, false, false, true), chordOf(pressed(ctrlAlt)))
    }
}
