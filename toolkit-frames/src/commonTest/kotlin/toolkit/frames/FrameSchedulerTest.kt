package toolkit.frames

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The scheduler's rules (docs/frames.md), on a clock stepped by hand and the test's own time. */
@OptIn(ExperimentalCoroutinesApi::class)
class FrameSchedulerTest {
    /** A refresh clock the test ticks: [armed] while a tick is awaited. */
    private class SteppedClock(private val scope: TestScope) : RefreshClock {
        var waiting: (() -> Unit)? = null
        var rests = 0
        val armed get() = waiting != null

        override fun tickOnce(onTick: () -> Unit) {
            check(waiting == null) { "armed twice" }
            waiting = onTick
        }

        override fun rest() {
            rests++
        }

        /** A refresh: the time moves on by one, and the tick awaited (if any) comes. */
        fun refresh() {
            scope.advanceTimeBy(16)
            val tick = waiting ?: return
            waiting = null
            tick()
            scope.runCurrent()
        }
    }

    private fun TestScope.nanos() = testScheduler.currentTime * 1_000_000

    @Test
    fun idleArmsNothingAndManyAsksMakeOneFrame() = runTest {
        val clock = SteppedClock(this)
        var frames = 0
        val scheduler = FrameScheduler(backgroundScope, clock, { nanos() }) { frames++; FrameEnd(drew = true, again = false) }
        repeat(10) { clock.refresh() }
        assertEquals(0, frames, "no ask, no frame")
        assertTrue(!clock.armed, "no ask, nothing armed")
        advanceTimeBy(100)
        repeat(5) { scheduler.request() }
        runCurrent()
        assertEquals(1, frames, "asked after a rest, one frame at once")
        assertTrue(!clock.armed, "nothing armed after a frame that asks for no other")
        assertEquals(1, clock.rests, "the clock told it may rest")
    }

    @Test
    fun aFrameThatDrawsNothingAndAsksAgainRunsOncePerRefresh() = runTest {
        val clock = SteppedClock(this)
        var frames = 0
        val scheduler = FrameScheduler(backgroundScope, clock, { nanos() }) { frames++; FrameEnd(drew = false, again = true) }
        advanceTimeBy(100)
        scheduler.request()
        runCurrent()
        assertEquals(1, frames)
        // However long the time between refreshes, nothing runs until the refresh.
        advanceTimeBy(10)
        runCurrent()
        assertEquals(1, frames, "never at once after a frame")
        repeat(30) { clock.refresh() }
        assertEquals(31, frames, "one frame a refresh")
    }

    @Test
    fun askedDuringAFrameItRunsOnceAtTheNextRefresh() = runTest {
        val clock = SteppedClock(this)
        var frames = 0
        lateinit var scheduler: FrameScheduler
        scheduler = FrameScheduler(backgroundScope, clock, { nanos() }) {
            frames++
            if (frames == 1) repeat(3) { scheduler.request() }
            FrameEnd(drew = true, again = false)
        }
        advanceTimeBy(100)
        scheduler.request()
        runCurrent()
        assertEquals(1, frames)
        assertTrue(clock.armed, "the asks made in the frame wait for the refresh")
        clock.refresh()
        assertEquals(2, frames)
        clock.refresh()
        assertEquals(2, frames, "three asks, one frame")
    }

    @Test
    fun aClockThatReturnsAtOnceStillPacesFramesToTheRefresh() = runTest {
        var frames = 0
        // A clock whose wait returns at once, as a DwmFlush with no composition to wait for.
        val atOnce = object : RefreshClock {
            override fun tickOnce(onTick: () -> Unit) {
                backgroundScope.launch { onTick() }
            }
        }
        val scheduler = FrameScheduler(backgroundScope, atOnce, { nanos() }) { frames++; FrameEnd(drew = true, again = true) }
        advanceTimeBy(100)
        scheduler.request()
        advanceTimeBy(1_000)
        runCurrent()
        assertTrue(frames in 55..62, "frames in a second: $frames")
    }

    /** A screen refreshing every [periodMillis] ms of the test's time, whatever the clock says of its interval. */
    private fun TestScope.screen(periodMillis: Long) = object : RefreshClock {
        override fun tickOnce(onTick: () -> Unit) {
            backgroundScope.launch {
                delay(periodMillis - testScheduler.currentTime % periodMillis)
                onTick()
            }
        }
    }

    @Test
    fun aFastScreenGetsAFrameEachRefreshNotSixtyASecond() = runTest {
        // 250 Hz, where the clock tells no interval of its own (the default, 60 Hz): a frame each refresh.
        var frames = 0
        val scheduler = FrameScheduler(backgroundScope, screen(4), { nanos() }) { frames++; FrameEnd(drew = true, again = true) }
        advanceTimeBy(100)
        scheduler.request()
        advanceTimeBy(1_000)
        runCurrent()
        assertTrue(frames in 245..252, "frames in a second: $frames")
        assertEquals(4_000_000L, scheduler.intervalNanos, "the refresh measured from the ticks")
    }

    @Test
    fun aClockThatReturnsAtOnceOnAFastScreenIsPacedToTheRefreshMeasured() = runTest {
        // A 250 Hz screen's clock that, from the second hundredth frame on, returns at once: paced to the 4 ms measured.
        var frames = 0
        val fast = screen(4)
        val clock = object : RefreshClock {
            override fun tickOnce(onTick: () -> Unit) {
                if (frames < 200) fast.tickOnce(onTick) else backgroundScope.launch { onTick() }
            }
        }
        val scheduler = FrameScheduler(backgroundScope, clock, { nanos() }) { frames++; FrameEnd(drew = true, again = true) }
        advanceTimeBy(100)
        scheduler.request()
        advanceTimeBy(2_000)
        runCurrent()
        assertTrue(frames in 490..502, "frames in two seconds: $frames")
    }

    @Test
    fun timedRefreshesPaceFramesThatAskAgain() = runTest {
        var frames = 0
        val clock = TimedRefreshes(backgroundScope, { nanos() })
        val scheduler = FrameScheduler(backgroundScope, clock, { nanos() }) { frames++; FrameEnd(drew = false, again = frames < 1_000) }
        advanceTimeBy(100)
        scheduler.request()
        advanceTimeBy(1_000)
        runCurrent()
        assertTrue(frames in 55..62, "frames in a second: $frames")
    }

    @Test
    fun timedRefreshesKeepSixtyASecondOverWholeMilliseconds() = runTest {
        val clock = TimedRefreshes(backgroundScope, { nanos() })
        var frames = 0
        val scheduler = FrameScheduler(backgroundScope, clock, { nanos() }) { frames++; FrameEnd(drew = true, again = true) }
        scheduler.request()
        advanceTimeBy(10_000)
        // A timer waits whole milliseconds; each refresh a third of one too long gave 588 in ten seconds.
        assertTrue(frames in 598..602, "$frames frames in ten seconds")
    }

    @Test
    fun framesThatDrawNothingAndAskForMoreAreToldOnceAndWhenTheyEnd() = runTest {
        val clock = SteppedClock(this)
        var asking = true
        val heard = ArrayList<Boolean>()
        val scheduler = FrameScheduler(backgroundScope, clock, { nanos() }) { FrameEnd(drew = false, again = asking) }
        scheduler.onStuck = { heard += it }
        advanceTimeBy(100)
        scheduler.request()
        runCurrent()
        repeat(200) { clock.refresh() }
        assertEquals(listOf(true), heard, "told once, after two seconds' frames")
        asking = false
        clock.refresh()
        assertEquals(listOf(true, false), heard)
        assertTrue(!clock.armed)
    }

    @Test
    fun idleWorkRunsAfterTheFrameAndStopsBeforeTheNextIsDue() = runTest {
        val clock = SteppedClock(this)
        val ran = ArrayList<String>()
        var spent = 0L
        var frames = 0
        lateinit var scheduler: FrameScheduler
        // A row takes 6 ms, and starts only where it fits, as Compose's prefetch does.
        fun row(n: Int) = IdleTask { budget ->
            if (budget.nanosLeft() < 6_000_000) return@IdleTask true
            ran += "row $n"
            spent += 6_000_000
            false
        }
        scheduler = FrameScheduler(backgroundScope, clock, { nanos() + spent }) {
            frames++
            ran += "frame"
            // Asked during the frame, as a lazy list asks for its next rows.
            if (frames == 1) repeat(3) { scheduler.idle(row(it)) }
            FrameEnd(drew = true, again = frames < 2)
        }
        advanceTimeBy(100)
        scheduler.request()
        runCurrent()
        assertEquals(listOf("frame", "row 0", "row 1"), ran, "two rows fit in the 16 ms before the next frame is due")
        clock.refresh()
        assertEquals(listOf("frame", "row 0", "row 1", "frame", "row 2"), ran, "the third after the next frame")
    }

    @Test
    fun urgentIdleWorkRunsFirstAndUnfinishedWorkGoesOnBeforeTheRest() = runTest {
        val clock = SteppedClock(this)
        val ran = ArrayList<String>()
        var spent = 0L
        val scheduler = FrameScheduler(backgroundScope, clock, { nanos() + spent }) { FrameEnd(drew = true, again = false) }
        advanceTimeBy(100)
        var parts = 0
        scheduler.idle(IdleTask { ran += "later"; false })
        scheduler.idle(IdleTask { ran += "long ${parts++}"; spent += 20_000_000; parts < 2 }, urgent = true)
        runCurrent()
        assertEquals(listOf("long 0"), ran, "a task out of time ends the pass")
        advanceTimeBy(16)
        runCurrent()
        assertEquals(listOf("long 0", "long 1"), ran, "at rest, a refresh's worth a refresh; the unfinished task first")
        advanceTimeBy(16)
        runCurrent()
        assertEquals(listOf("long 0", "long 1", "later"), ran)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(3, ran.size, "nothing waiting, nothing runs")
        assertTrue(!clock.armed, "idle work asks for no frame")
    }

    @Test
    fun aTaskThatFindsTheTimeTooShortIsOfferedMoreAtRestAndAloneIs() = runTest {
        val clock = SteppedClock(this)
        val scheduler = FrameScheduler(backgroundScope, clock, { nanos() }) { FrameEnd(drew = true, again = false) }
        val offered = ArrayList<Long>()
        // As Compose's prefetch after a stall of 100 ms: it runs only in more time than that.
        scheduler.idle(IdleTask { budget -> offered += budget.nanosLeft() / 1_000_000; budget.nanosLeft() <= 100_000_000 })
        scheduler.idle(IdleTask { budget -> offered += budget.nanosLeft() / 1_000_000; false })
        advanceTimeBy(500)
        assertEquals(listOf(16L, 33L, 66L, 133L, 16L), offered, "twice the time each refresh; the task behind it a refresh's")
        scheduler.idle(IdleTask { budget -> offered += budget.nanosLeft() / 1_000_000; false })
        runCurrent()
        assertEquals(16L, offered.last(), "a refresh's again for the next")
    }
}
