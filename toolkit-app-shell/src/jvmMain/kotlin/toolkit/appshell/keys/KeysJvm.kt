package toolkit.appshell.keys

import java.awt.event.KeyEvent
import toolkit.ui.host.SystemChord
import toolkit.ui.host.SystemKeys

/** The chord [event] presses, or null while only modifiers are down; on macOS Cmd as Ctrl and Control apart ([KeyChord.pressed]). */
fun KeyChord.Companion.of(event: KeyEvent): KeyChord? = pressed(event.keyCode, event.isControlDown, event.isMetaDown, event.isShiftDown, event.isAltDown)

/** Whether [event] presses it, a chord of one key: its key, with exactly its modifiers held. */
fun KeyChord.matches(event: KeyEvent): Boolean = KeyChord.of(event) == this

/** The action among [active] that [event] runs, as [Keymap.action] says. */
fun Keymap<*>.action(event: KeyEvent, active: List<KeyAction>): KeyAction? = KeyChord.of(event)?.let { action(it, active) }

/** The command [event] runs, as [Keymap.command] says. */
fun <C : KeyCommand> Keymap<C>.command(event: KeyEvent, on: Set<KeyScope> = KeyScope.ALL): C? = KeyChord.of(event)?.let { command(it, on) }

/** Asks this desktop's [system] which chords it keeps, into [Keymap.held]. */
fun Keymap<*>.learnHeld(system: SystemKeys) = learnHeld { asked ->
    val byChord = asked.associateBy { SystemChord(it.key, it.control, it.shift, it.alt) }
    system.held(byChord.keys).mapKeys { (chord, _) -> byChord.getValue(chord) }
}
