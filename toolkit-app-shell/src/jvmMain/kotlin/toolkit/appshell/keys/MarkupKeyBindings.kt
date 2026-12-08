package toolkit.appshell.keys

import toolkit.ui.MarkupChord
import toolkit.ui.MarkupCommand
import toolkit.ui.MarkupKeys

/**
 * The bug report's markup keys (F12's card, [toolkit.ui.MarkupCommand]) as keys of the keymap: one context of its
 * own, listed and rebound on the keys page like a module's, and heard only while the report's picture has the keyboard.
 * Every program with F12 binds them so, from the one keymap file.
 */
object MarkupKeyBindings {
    val CONTEXT = KeyContext("bug-report", "Bug report picture")

    val DECLARED: Map<MarkupCommand, KeyDeclaration> = MarkupCommand.entries.associateWith { command ->
        KeyDeclaration(command.id, command.title, command.explains, CONTEXT, command.defaults.map { KeyChord(it.key, it.control, it.shift, it.alt) })
    }

    /** The markup's keys as [keymap] binds them, the person's own where they chose others. */
    fun of(keymap: Keymap<*>): MarkupKeys = object : MarkupKeys {
        override fun command(chord: MarkupChord): MarkupCommand? {
            val pressed = KeyChord(chord.key, chord.control, chord.shift, chord.alt)
            return DECLARED.entries.firstOrNull { (_, declared) -> pressed in keymap.chords(declared) }?.key
        }

        override fun label(command: MarkupCommand): String? = keymap.label(DECLARED.getValue(command))
    }
}
