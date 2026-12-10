package toolkit.ui.host

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** An interface that stops answering is reported as it happens, once, and one that answers is not ([FrameWatch]). */
class FrameWatchTest {
    private val told = LinkedBlockingQueue<String>()

    private fun watch() = FrameWatch("frame watch test", limitNanos = LIMIT) { told.add(it) }

    /** The first frame, which is not timed, run and ended. */
    private fun FrameWatch.started() = apply { frameStarts(); frameEnds(again = false) }

    @Test
    fun aFrameAskedForThatNeverRunsIsToldOnce() {
        val watch = watch().started()
        watch.asked()
        val reason = told.poll(WAIT_SECONDS, TimeUnit.SECONDS)
        assertTrue(reason != null && "never ran" in reason, "told: $reason")
        assertNull(told.poll(LIMIT * 3 / 1_000_000, TimeUnit.MILLISECONDS), "told once")
        // Frames run again, and a later stall is told again.
        watch.frameStarts()
        watch.frameEnds(again = false)
        watch.asked()
        assertTrue(told.poll(WAIT_SECONDS, TimeUnit.SECONDS) != null, "a later stall told")
    }

    @Test
    fun aFrameThatNeverEndsIsTold() {
        val watch = watch().started()
        watch.frameStarts()
        val reason = told.poll(WAIT_SECONDS, TimeUnit.SECONDS)
        assertTrue(reason != null && "without ending" in reason, "told: $reason")
    }

    @Test
    fun framesThatAnswerAndTheFirstFrameAreNotTold() {
        // The first frame, however long it takes.
        val watch = watch()
        watch.frameStarts()
        Thread.sleep(LIMIT * 2 / 1_000_000)
        watch.frameEnds(again = true)
        // Frames asked for and run, each in time, for several limits' length.
        val until = System.nanoTime() + LIMIT * 4
        while (System.nanoTime() < until) {
            watch.asked()
            Thread.sleep(LIMIT / 10 / 1_000_000)
            watch.frameStarts()
            watch.frameEnds(again = false)
        }
        assertEquals(null, told.poll(LIMIT * 2 / 1_000_000, TimeUnit.MILLISECONDS))
    }

    @Test
    fun anAskDuringTheFirstFrameIsNotToldWhileItRuns() {
        val watch = watch()
        watch.frameStarts()
        watch.asked()
        assertNull(told.poll(LIMIT * 3 / 1_000_000, TimeUnit.MILLISECONDS), "the first frame is not timed, nor what waits on it")
        watch.frameEnds(again = false)
        // Asked for during it, the next frame is due: one that never comes is told.
        assertTrue(told.poll(WAIT_SECONDS, TimeUnit.SECONDS)?.contains("never ran") == true)
    }

    @Test
    fun aWindowSettingUpBeforeItsFirstFrameIsNotTold() {
        // As dittoCODE's first window on the local machine (12-10, 16 stall reports): a frame asked for, then the window's scene made
        // and first composed on the interface thread, loading its classes, for longer than the limit; then frames run.
        val watch = watch()
        watch.asked()
        assertNull(told.poll(LIMIT * 3 / 1_000_000, TimeUnit.MILLISECONDS), "a frame asked for before the first is not timed")
        watch.started()
        // A later window: its setting up and its first frame are not timed either.
        watch.windowSetsUp()
        watch.asked()
        assertNull(told.poll(LIMIT * 3 / 1_000_000, TimeUnit.MILLISECONDS), "a window setting up is not timed")
        watch.started()
        watch.asked()
        assertTrue(told.poll(WAIT_SECONDS, TimeUnit.SECONDS)?.contains("never ran") == true, "then a frame that never comes is told")
    }

    @Test
    fun aFrameThatAsksForAnotherThatNeverComesIsTold() {
        val watch = watch().started()
        watch.frameStarts()
        watch.frameEnds(again = true)
        assertTrue(told.poll(WAIT_SECONDS, TimeUnit.SECONDS)?.contains("never ran") == true)
    }

    private companion object {
        const val LIMIT = 500_000_000L
        const val WAIT_SECONDS = 10L
    }
}
