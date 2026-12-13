package toolkit.frames

/**
 * How long the screen's refreshes are, as the ticks a [RefreshClock] waited for show them: the gaps between ticks given
 * one after another are each one refresh or a few (a frame that ran longer than a refresh missed one), so the shortest of
 * the last few is the refresh. A low share of them is taken rather than the very shortest, so one tick handed on late
 * and the next on time never halves it. Every screen is measured the same way, whatever its rate and whichever screen
 * the window is on: nothing is assumed of the system's settings.
 */
internal class RefreshCadence {
    private val gaps = LongArray(KEPT)
    private var count = 0
    private var next = 0

    /** The refresh as measured; none until enough gaps were seen. */
    private var measured = 0L

    /** Two ticks waited for came [gapNanos] apart. */
    fun refreshed(gapNanos: Long) {
        if (gapNanos !in SHORTEST_NANOS..LONGEST_NANOS) return
        gaps[next] = gapNanos
        next = (next + 1) % KEPT
        if (count < KEPT) count++
        if (count < ENOUGH) return
        val sorted = gaps.copyOf(count).also { it.sort() }
        measured = sorted[count / SHARE]
    }

    /** A refresh's length: the one measured, never longer than the clock's own [atMost] (which it takes until measured). */
    fun intervalNanos(atMost: Long): Long = if (measured == 0L) atMost else minOf(measured, atMost)

    companion object {
        /** A tick that came this long or more after the clock was asked for it was waited for: the clock waited for a refresh. */
        const val WAITED_NANOS = 500_000L

        /** The gaps kept, and how many make a measure. */
        private const val KEPT = 16
        private const val ENOUGH = 4

        /** The share of the gaps, from the shortest, the refresh is read at: a quarter. */
        private const val SHARE = 4

        /** Gaps outside these are no refresh's: shorter than a 1000 Hz screen's, or a rest of a tenth of a second. */
        private const val SHORTEST_NANOS = 1_000_000L
        private const val LONGEST_NANOS = 100_000_000L
    }
}
