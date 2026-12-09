package toolkit.appshell.keys

/**
 * Finds a modifier key tapped twice with nothing else pressed ([KeyChord.doubleTap]), as IntelliJ does
 * (ModifierKeyDoubleClickHandler): down, up, down and up again, each within 300 ms of the one before, from the times the
 * system gives the key events; a tap that follows another key by under 100 ms is that key's, as when typing a capital.
 * Tapped twice and held, each key pressed meanwhile is the tap and that key ([KeyChord.doubleTap] with `held`), as
 * IntelliJ's Double Ctrl+Up adds a caret above, once for each press of Up.
 */
class DoubleTaps {
    private var tapped = -1
    private var steps = 0
    private var last = 0L
    private var otherAt = Long.MIN_VALUE / 2
    private var pressedWhileHeld = false

    /**
     * A key [down] or up at [at] milliseconds, with the modifier keys [held] (of Shift, Ctrl, Alt and Meta, as the event
     * says, the key itself included or not): the double tap it ends, on the second release, or the tapped key held with
     * the key pressed; null for none.
     */
    fun key(key: Int, down: Boolean, held: Set<Int>, at: Long): KeyChord? {
        if (key !in TAPPED) {
            if (steps == 3 && held == setOf(tapped)) {
                if (!down) return null
                pressedWhileHeld = true
                return KeyChord.doubleTap(tapped, key)
            }
            if (down) otherAt = at
            reset()
            return null
        }
        if ((held - key).isNotEmpty() || (steps == 0 && down && at - otherAt < 100)) {
            reset()
            return null
        }
        if (steps > 0 && (key != tapped || at - last > 300)) reset()
        if (down != (steps % 2 == 0) || pressedWhileHeld) {
            // A key held down repeats its press: the tap is not a tap. Let go after keys pressed while it was held, it ends them.
            reset()
            return null
        }
        if (steps == 0) tapped = key
        steps++
        last = at
        if (steps < 4) return null
        reset()
        return KeyChord.doubleTap(key)
    }

    private fun reset() {
        steps = 0
        tapped = -1
        pressedWhileHeld = false
    }

    private companion object {
        val TAPPED = setOf(KeyCodes.SHIFT, KeyCodes.CONTROL, KeyCodes.ALT, KeyCodes.META)
    }
}
