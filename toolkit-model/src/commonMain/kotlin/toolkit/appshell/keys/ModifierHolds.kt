package toolkit.appshell.keys

/**
 * What a command does with a modifier key it is bound to alone ([KeyChord.loneModifier]), as the key itself tells it:
 * [pressed] as it goes down, then once either [released], as it is let go with nothing else pressed since, or
 * [cancelled], at the first other key, modifier, mouse button or turn of the wheel, or as the window loses the keyboard.
 * The other key still does its own work. How long the key was held is for the command to tell, from the two moments.
 */
class KeyHold(val pressed: () -> Unit = {}, val cancelled: () -> Unit = {}, val released: () -> Unit)

/**
 * Follows one window's modifier keys for those bound alone: each key going down or up goes to [key], a press of the
 * mouse or a turn of its wheel to [interrupted], and the window's losing the keyboard to [left].
 */
class ModifierHolds {
    /** The modifier key whose press was taken, until it is let go; null for none (a key with no name of its own is [KeyCodes.UNDEFINED]). */
    private var taken: Int? = null

    /** What its press began, until it ended. */
    private var begun: KeyHold? = null

    /** Whether a modifier key's press began something that has not ended yet. */
    val holding: Boolean get() = begun != null

    /**
     * A key [down] or up, with the modifier keys [held] (of Shift, Ctrl, Alt and Meta, as the event says, the key itself
     * included or not). [bound] gives what a modifier pressed alone does, null for one that does nothing; [altGraph]
     * is whether the event says AltGr is held, or is AltGr's own, which is never Alt. Whether the key was taken: a taken
     * modifier's press, its repeats and its letting go, however it ended, never reach the system, whose menus Alt opens.
     */
    fun key(key: Int, down: Boolean, held: Set<Int>, altGraph: Boolean, bound: (KeyChord) -> KeyHold?): Boolean {
        val code = if (key == KeyCodes.WINDOWS) KeyCodes.META else key
        if (!down) {
            if (code != taken) return false
            taken = null
            val ended = begun
            begun = null
            if (altGraph) ended?.cancelled?.invoke() else ended?.released?.invoke()
            return true
        }
        // Held down, it repeats its press.
        if (code == taken && !altGraph) return true
        interrupted()
        if (code !in KeyChord.TAPPED_KEYS || altGraph || (held - code).isNotEmpty()) return false
        val hold = bound(KeyChord.alone(code)) ?: return false
        taken = code
        begun = hold
        hold.pressed()
        return true
    }

    /** Something else was pressed: what the modifier's press began is cancelled, and its letting go does nothing. */
    fun interrupted() {
        val ended = begun ?: return
        begun = null
        ended.cancelled()
    }

    /** The window has the keyboard no more, and may never hear the key let go: the next press is a new one. */
    fun left() {
        interrupted()
        taken = null
    }
}
