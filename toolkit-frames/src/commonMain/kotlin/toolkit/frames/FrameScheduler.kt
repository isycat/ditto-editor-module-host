package toolkit.frames

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/** How a frame ended: whether it drew anything, and whether something in it asks for another. */
class FrameEnd(val drew: Boolean, val again: Boolean)

/**
 * When the interface's frames run, the same on every platform (docs/frames.md): only when something asks for one, at
 * most once a refresh, whatever a frame drew.
 *
 * - A frame runs at a refresh's tick ([RefreshClock]). After a frame, wanting another arms the clock for the next
 *   refresh: never at once, whether the frame drew or not.
 * - A tick that comes less than half a refresh after the last frame began (a clock that returned at once) waits out the
 *   rest on a timer, so frames never run faster than the screen shows them.
 * - Asked after a rest of a refresh or more, a frame runs at once: input after a rest waits for nothing.
 * - Idle, nothing is armed: no thread wakes and no timer runs. The clock hears that it may rest ([RefreshClock.rest]).
 * - Many asks before a frame make one frame.
 * - Work asked for idle time ([idle]) runs after a frame, until the next frame is due (a refresh after the frame
 *   began); with no frame wanted, one refresh's worth a refresh until it is done. Nothing waiting, nothing runs.
 *
 * All of it runs on the interface thread, which [ui] dispatches to; [request] may be called from any thread. [frame]
 * runs a frame given its time in nanoseconds ([nanoTime]'s) and says how it ended.
 */
@OptIn(ExperimentalAtomicApi::class)
class FrameScheduler(
    private val ui: CoroutineScope,
    private val refresh: RefreshClock,
    private val nanoTime: () -> Long,
    private val frame: (nanos: Long) -> FrameEnd,
) {
    /** A request on its way to the interface thread: asks after it, before it arrives, add nothing. */
    private val asked = AtomicBoolean(false)

    /** Whether a tick is awaited (the clock armed, or the timer after an early tick running). */
    private var armed = false

    /** Whether a frame runs now: what asks during it is answered by the frame's end. */
    private var running = false

    /** When the last frame began; none yet. */
    private var lastStart = Long.MIN_VALUE

    private var timer: Job? = null

    /** Work waiting for idle time, and the pass that runs it, armed after a frame or a refresh. */
    private val idleWork = IdleQueue()
    private var idlePass: Job? = null
    private var passEnds = 0L
    private val budget = IdleBudget { passEnds - nanoTime() }

    /** Frames run, frames that drew, and frames in a row that drew nothing and asked for another. On the interface thread. */
    var frames = 0L
        private set
    var drawn = 0L
        private set
    var emptyInARow = 0
        private set

    /** Hears, once a run of frames that drew nothing and asked again has gone on for [STUCK_NANOS], and again when it ends. */
    var onStuck: ((stuck: Boolean) -> Unit)? = null

    /** Asks for a frame, from any thread. */
    fun request() {
        if (asked.compareAndSet(expectedValue = false, newValue = true)) ui.launch {
            asked.store(false)
            want(afterFrame = false)
        }
    }

    /** Asks for a frame on the interface thread, as [request] does without the trip there. */
    fun requestHere() = want(afterFrame = false)

    /**
     * Runs [task] in idle time, on the interface thread: after the frames that run, before the next is due ([urgent]
     * tasks first). Asked on the interface thread.
     */
    fun idle(task: IdleTask, urgent: Boolean = false) {
        idleWork.add(task, urgent)
        // During a frame, or with one wanted, the frame's end arms the pass.
        if (!running && !armed) armIdle(atOnce = true)
    }

    /** Drops the work waiting for idle time, as a window that closes does. */
    fun dropIdleWork() {
        idleWork.clear()
        idlePass?.cancel()
        idlePass = null
    }

    /**
     * Arms the pass that runs idle work: as a task of its own after a frame or an ask ([atOnce]), else a refresh after
     * the last pass, while no frame is wanted.
     */
    private fun armIdle(atOnce: Boolean) {
        if (idlePass != null || !idleWork.waiting) return
        idlePass = ui.launch {
            if (!atOnce) delay(refresh.intervalNanos / 1_000_000)
            idlePass = null
            runIdle()
        }
    }

    private fun runIdle() {
        if (running) return
        val now = nanoTime()
        // Until the next frame is due: a refresh after the last began, where one is wanted; else a refresh from now.
        passEnds = if (armed && lastStart != Long.MIN_VALUE) lastStart + refresh.intervalNanos else now + refresh.intervalNanos
        idleWork.run(budget)
        // Left over: after the next frame where one is wanted (its end arms the pass), else a refresh from now.
        if (!armed) armIdle(atOnce = false)
    }

    private fun want(afterFrame: Boolean) {
        if (armed || running) return
        val now = nanoTime()
        if (!afterFrame && (lastStart == Long.MIN_VALUE || now - lastStart >= refresh.intervalNanos)) {
            // After a rest: at once, as a task of its own so a request never runs a frame inside its caller.
            ui.launch { tick() }
        } else {
            refresh.tickOnce(::tick)
        }
        // Armed once the tick is on its way: a clock that refuses one leaves the next ask free to try again.
        armed = true
    }

    private fun tick() {
        if (!armed) return
        val early = lastStart != Long.MIN_VALUE && nanoTime() - lastStart < refresh.intervalNanos / 2
        if (early) {
            // The clock came back at once: the rest of the refresh on a timer.
            val wait = refresh.intervalNanos - (nanoTime() - lastStart)
            timer = ui.launch {
                delay((wait + 999_999) / 1_000_000)
                timer = null
                run()
            }
            return
        }
        run()
    }

    private fun run() {
        armed = false
        running = true
        val start = nanoTime()
        lastStart = start
        val end = try {
            frame(start)
        } finally {
            running = false
        }
        frames++
        if (end.drew) drawn++
        val stuckAfter = (STUCK_NANOS / refresh.intervalNanos).toInt()
        if (!end.drew && end.again) {
            if (++emptyInARow == stuckAfter) onStuck?.invoke(true)
        } else {
            if (emptyInARow >= stuckAfter) onStuck?.invoke(false)
            emptyInARow = 0
        }
        if (end.again) want(afterFrame = true) else refresh.rest()
        armIdle(atOnce = true)
    }

    private companion object {
        /** How long frames that draw nothing may ask for more before it is told ([onStuck]): two seconds. */
        const val STUCK_NANOS = 2_000_000_000L
    }
}
