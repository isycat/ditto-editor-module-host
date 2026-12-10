package toolkit.ui.host

import java.util.concurrent.atomic.AtomicLong

/**
 * Watches that the interface answers: a frame asked for runs, and a frame that runs ends, within [limitNanos]. Where
 * either does not, [onStall] hears what was waited for, once until frames run again, as it happens: the interface
 * thread may never come back to say so itself. On a thread of its own, [name]d, which sleeps while nothing is asked
 * for, so an idle interface wakes nothing. A gap the watching thread itself slept through (the machine asleep) is no
 * stall.
 */
internal class FrameWatch(
    name: String,
    private val limitNanos: Long = LIMIT_NANOS,
    private val nanoTime: () -> Long = System::nanoTime,
    private val onStall: (String) -> Unit,
) {
    /** When the oldest frame asked for and not yet run was asked for; [NONE] while none is. */
    private val askedAt = AtomicLong(NONE)

    /** When the frame running now began; [NONE] while none runs, [UNTIMED] while the first runs. */
    private val frameAt = AtomicLong(NONE)

    /** Frames begun, to tell that frames ran again after a stall was told. */
    private val begun = AtomicLong()

    private val lock = Object()

    init {
        Thread(::watch, name).apply {
            isDaemon = true
            start()
        }
    }

    /** A frame is asked for, from any thread. */
    fun asked() {
        if (askedAt.compareAndSet(NONE, nanoTime())) wake()
    }

    /**
     * Whether a frame has ended since the last window was set up: the first frame, which loads and compiles what every
     * later one uses, is not timed, nor is a frame asked for before it, which waits on it; neither is a window's setting up
     * (its scene made and first composed, [windowSetsUp]) and the frame after it, which load the classes it first uses.
     */
    @Volatile private var started = false

    /** A window is set up, on the interface thread: untimed until the next frame ends, as the first frame. */
    fun windowSetsUp() {
        started = false
    }

    /** A frame begins, on the interface thread: it answers what was asked for until now. */
    fun frameStarts() {
        askedAt.set(NONE)
        frameAt.set(if (started) nanoTime() else UNTIMED)
        begun.incrementAndGet()
        wake()
    }

    /**
     * The frame ends. One that wants [again] asks for the next; what was asked during it stays asked for, as it runs a
     * frame after this one.
     */
    fun frameEnds(again: Boolean) {
        frameAt.set(NONE)
        started = true
        if (again) askedAt.compareAndSet(NONE, nanoTime())
    }

    private fun wake() = synchronized(lock) { lock.notifyAll() }

    private fun watch() {
        // The frames begun when a stall was last told; none told while [NONE].
        var told = NONE
        var last = nanoTime()
        while (true) {
            synchronized(lock) {
                while (askedAt.get() == NONE && frameAt.get() == NONE) {
                    told = NONE
                    lock.wait()
                    last = nanoTime()
                }
            }
            Thread.sleep(limitNanos / 4 / 1_000_000)
            val now = nanoTime()
            if (now - last > limitNanos) {
                // Slept through far longer than asked: the machine was asleep, not the interface. Watched afresh.
                askedAt.updateAndGet { if (it == NONE) NONE else now }
                frameAt.updateAndGet { if (it == NONE || it == UNTIMED) it else now }
            }
            last = now
            if (told != NONE) {
                // Told once until frames run again.
                if (begun.get() == told) continue
                told = NONE
            }
            val asked = askedAt.get()
            val frame = frameAt.get()
            val reason = when {
                frame != NONE && frame != UNTIMED && now - frame > limitNanos -> "a frame ran ${millis(now - frame)} ms without ending"
                asked != NONE && frame == NONE && started && now - asked > limitNanos -> "a frame asked for ${millis(now - asked)} ms ago never ran"
                else -> null
            }
            if (reason != null) {
                told = begun.get()
                onStall(reason)
            }
        }
    }

    private fun millis(nanos: Long) = nanos / 1_000_000

    companion object {
        /** How long the interface may not answer before it is reported: two seconds. */
        const val LIMIT_NANOS = 2_000_000_000L

        private const val NONE = Long.MIN_VALUE
        private const val UNTIMED = Long.MIN_VALUE + 1
    }
}
