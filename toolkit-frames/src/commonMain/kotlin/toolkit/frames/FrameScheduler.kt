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
 * - A tick the clock waited for is the screen's refresh: the frame runs at it, at whatever rate the screen refreshes
 *   (240 Hz gives 240 frames a second). A tick given at once (a clock that waited for nothing) that comes less than half
 *   a refresh after the last frame began waits out the rest on a timer, so frames never run faster than the screen
 *   shows them. A refresh's length ([intervalNanos]) is measured from the ticks the clock waited for, never assumed.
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

    /**
     * When the last frame began; none yet. One the scheduler's own timer ran counts from when it was due: the timer
     * waits whole milliseconds, and frames counted from its late ends would each take longer than a refresh.
     */
    private var lastStart = Long.MIN_VALUE

    /** The screen's refreshes as the clock's ticks show them ([RefreshCadence]). */
    private val cadence = RefreshCadence()

    /** When the clock was last armed, and when its last tick came; none yet. */
    private var armedAt = Long.MIN_VALUE
    private var lastTick = Long.MIN_VALUE

    /**
     * A refresh's length, in nanoseconds: the shortest the clock's ticks show, no longer than the clock's own
     * [RefreshClock.intervalNanos] ([RefreshCadence.intervalNanos]).
     */
    internal val intervalNanos: Long get() = cadence.intervalNanos(refresh.intervalNanos)

    private var timer: Job? = null

    /** Work waiting for idle time, and the pass that runs it, armed after a frame or a refresh. */
    private val idleWork = IdleQueue()
    private var idlePass: Job? = null
    private var passEnds = 0L
    private val budget = IdleBudget { passEnds - nanoTime() }

    /** The refreshes offered to the first task at rest: more than one after it gave back the time it was offered. */
    private var refreshesOffered = 1L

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
     *
     * A task may judge the time too short and give it back: Compose makes a row only in more time than its kind took on
     * average, and only a row made changes the average, so one that stalled would keep every later one from being made.
     * With no frame wanted, such a task is offered twice the time a refresh later, and so on until it runs; the tasks
     * behind it are not.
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
            if (!atOnce) delay(intervalNanos / 1_000_000)
            idlePass = null
            runIdle()
        }
    }

    private fun runIdle() {
        if (running) return
        val now = nanoTime()
        // Until the next frame is due: a refresh after the last began, where one is wanted; else a refresh from now.
        passEnds = if (armed && lastStart != Long.MIN_VALUE) lastStart + intervalNanos else now + intervalNanos
        if (armed) {
            idleWork.run(budget)
        } else {
            val gaveBack = idleWork.run(budget, extraNanos = (refreshesOffered - 1) * intervalNanos)
            refreshesOffered = if (gaveBack) minOf(refreshesOffered * 2, MOST_REFRESHES_OFFERED) else 1L
        }
        // Left over: after the next frame where one is wanted (its end arms the pass), else a refresh from now.
        if (!armed) armIdle(atOnce = false)
    }

    private fun want(afterFrame: Boolean) {
        if (armed || running) return
        val now = nanoTime()
        if (!afterFrame && (lastStart == Long.MIN_VALUE || now - lastStart >= intervalNanos)) {
            // After a rest: at once, as a task of its own so a request never runs a frame inside its caller.
            ui.launch { tick() }
        } else {
            armedAt = now
            refresh.tickOnce(::tick)
        }
        // Armed once the tick is on its way: a clock that refuses one leaves the next ask free to try again.
        armed = true
    }

    private fun tick() {
        if (!armed) return
        val now = nanoTime()
        // A tick the clock waited for came at a refresh; one given at once (a clock that waited for nothing) did not.
        val waited = armedAt != Long.MIN_VALUE && now - armedAt >= RefreshCadence.WAITED_NANOS
        if (waited && lastTick != Long.MIN_VALUE) cadence.refreshed(now - lastTick)
        armedAt = Long.MIN_VALUE
        val interval = intervalNanos
        val early = !waited && lastStart != Long.MIN_VALUE && now - lastStart < interval / 2
        if (early) {
            // The clock came back at once: the rest of the refresh on a timer.
            val due = lastStart + interval
            timer = ui.launch {
                delay((due - now + 999_999) / 1_000_000)
                timer = null
                run(due)
            }
            return
        }
        lastTick = if (waited) now else Long.MIN_VALUE
        run()
    }

    /** Runs a frame, [due] then where the scheduler's timer waited for it. */
    private fun run(due: Long? = null) {
        armed = false
        running = true
        val start = nanoTime()
        // Later than the timer's rounding, the interface thread was busy: the refreshes are counted from here again.
        lastStart = due?.takeIf { start - it < TIMER_STEP_NANOS } ?: start
        val end = try {
            frame(start)
        } finally {
            running = false
        }
        frames++
        if (end.drew) drawn++
        val stuckAfter = (STUCK_NANOS / intervalNanos).toInt()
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
        /** The most refreshes offered to a task: over a minute at 60 Hz, longer than any stall. */
        const val MOST_REFRESHES_OFFERED = 4_096L

        /** The timer's step: it waits whole milliseconds. */
        const val TIMER_STEP_NANOS = 1_000_000L

        /** How long frames that draw nothing may ask for more before it is told ([onStuck]): two seconds. */
        const val STUCK_NANOS = 2_000_000_000L
    }
}
