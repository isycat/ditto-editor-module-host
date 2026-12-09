package toolkit.appshell.keys

/**
 * Finds a modifier key tapped twice with nothing else pressed ([KeyChord.doubleTap]), as IntelliJ does
 * (ModifierKeyDoubleClickHandler): down, up, down and up again, each within 300 ms of the one before, from the times the
 * system gives the key events; a tap that follows another key by under 100 ms is that key's, as when typing a capital.
 */
class DoubleTaps {
    private var tapped = -1
    private var steps = 0
    private var last = 0L
    private var otherAt = Long.MIN_VALUE / 2

    /**
     * A key [down] or up at [at] milliseconds, with [othersHeld] modifiers other than itself held: the double tap it ends,
     * on the second release, or null.
     */
    fun key(key: Int, down: Boolean, othersHeld: Boolean, at: Long): KeyChord? {
        if (key !in TAPPED) {
            if (down) otherAt = at
            reset()
            return null
        }
        if (othersHeld || (steps == 0 && down && at - otherAt < 100)) {
            reset()
            return null
        }
        if (steps > 0 && (key != tapped || at - last > 300)) reset()
        val expected = steps % 2 == 0
        if (down != expected) {
            // A key held down repeats its press: the tap is not a tap.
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
    }

    private companion object {
        val TAPPED = setOf(KeyCodes.SHIFT, KeyCodes.CONTROL, KeyCodes.ALT, KeyCodes.META)
    }
}
