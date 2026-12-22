package toolkit.frames

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The screen's refreshes, as a platform tells them: the one thing a platform gives the [FrameScheduler] besides its
 * interface thread. It knows nothing of frames.
 */
interface RefreshClock {
    /** A refresh's length, in nanoseconds. */
    val intervalNanos: Long get() = SIXTY_HERTZ

    /** Calls [onTick] once, on the interface thread, at the screen's next refresh: later, never inside this call. */
    fun tickOnce(onTick: () -> Unit)

    /** No frame is wanted for now: what the clock holds to hear refreshes may go until [tickOnce] is called again. */
    fun rest() {}

    companion object {
        const val SIXTY_HERTZ = 16_666_667L
    }
}

/**
 * Refreshes told by time alone, a refresh after the last tick: where nothing tells the screen's (off the screen, a
 * system that has none to tell), on the interface thread's own timer. The timer waits whole milliseconds, so a tick comes
 * up to one late: the next is counted from when this one was due, not from when it came, or every refresh would be
 * longer than it is.
 */
class TimedRefreshes(
    private val ui: CoroutineScope,
    private val nanoTime: () -> Long,
    override val intervalNanos: Long = RefreshClock.SIXTY_HERTZ,
) : RefreshClock {
    /** When the last tick was due; none yet. */
    private var last = Long.MIN_VALUE

    override fun tickOnce(onTick: () -> Unit) {
        val now = nanoTime()
        val due = if (last == Long.MIN_VALUE) now else maxOf(last + intervalNanos, now)
        ui.launch {
            if (due > now) delay((due - now + 999_999) / 1_000_000)
            last = due
            onTick()
        }
    }
}
