package toolkit.ui.host

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The interface's refreshes, waited for on a thread of their own ([RefreshWaiter]): a tick asked for always comes,
 * however long that thread is kept from running, as on a machine at full load. A tick refused or lost there leaves the
 * frame scheduler waiting for it for ever: the window draws nothing more (the freeze of 12-09, with a menu open).
 */
class RefreshWaiterTest {
    @Test
    fun aTickAskedForWhileTheThreadIsKeptFromRunningAfterRestsStillComes() {
        // The thread held up as it tells the first rest, as a thread the system does not run for a while.
        val held = CountDownLatch(1)
        val holding = CountDownLatch(1)
        val rests = AtomicInteger()
        val ticked = CountDownLatch(1)
        val clock = RefreshWaiter(
            "refresh waiter test",
            waitForRefresh = {},
            rested = { if (rests.incrementAndGet() == 1) { holding.countDown(); held.await() } },
            deliver = { it.run() },
        )
        clock.rest()
        assertTrue(holding.await(HUNG_SECONDS, TimeUnit.SECONDS))
        // Frames run at once after a rest, never through the clock, and each that wants no other asks for a rest.
        repeat(3) { clock.rest() }
        // The next frame wants another: its tick is taken, whatever is waiting.
        clock.tickOnce { ticked.countDown() }
        held.countDown()
        assertTrue(ticked.await(HUNG_SECONDS, TimeUnit.SECONDS), "the tick came")
        // The rests asked for before the tick were dropped by it: none was told after the first.
        assertEquals(1, rests.get())
    }

    @Test
    fun ticksComeOneAfterAnotherWithRestsBetween() {
        val ticks = AtomicInteger()
        val rested = AtomicInteger()
        val clock = RefreshWaiter("refresh waiter test", waitForRefresh = {}, rested = { rested.incrementAndGet() }, deliver = { it.run() })
        repeat(1000) {
            val ticked = CountDownLatch(1)
            clock.tickOnce { ticks.incrementAndGet(); ticked.countDown() }
            assertTrue(ticked.await(HUNG_SECONDS, TimeUnit.SECONDS))
            clock.rest()
        }
        assertEquals(1000, ticks.get())
    }

    @Test
    fun aRefreshThatComesWhileAFrameRunsGivesItsNextTickAtOnceAndOneNotYetComeAtTheRefresh() {
        val refreshes = java.util.concurrent.Semaphore(0)
        val waiting = java.util.concurrent.Semaphore(0)
        val clock = RefreshWaiter(
            "refresh waiter test",
            waitForRefresh = { waiting.release(); refreshes.acquire() },
            rested = {},
            deliver = { it.run() },
        )
        val ticks = AtomicInteger()
        // The first tick at the first refresh.
        clock.tickOnce { ticks.incrementAndGet() }
        assertTrue(waiting.tryAcquire(HUNG_SECONDS, TimeUnit.SECONDS))
        refreshes.release()
        // Its frame runs: the next refresh is waited for meanwhile, and comes before the frame asks for another.
        assertTrue(waiting.tryAcquire(HUNG_SECONDS, TimeUnit.SECONDS), "the next refresh waited for while the frame runs")
        assertEquals(1, ticks.get())
        refreshes.release()
        // Once it has come and gone, the frame's ask is given at once, with no refresh more.
        val deadline = System.nanoTime() + HUNG_SECONDS * 1_000_000_000L
        val given = CountDownLatch(1)
        while (System.nanoTime() < deadline && !clock.dueAtOnce) Thread.onSpinWait()
        clock.tickOnce { ticks.incrementAndGet(); given.countDown() }
        assertTrue(given.await(HUNG_SECONDS, TimeUnit.SECONDS), "given at once, the refresh having come while its frame ran")
        assertEquals(2, ticks.get())
        // The frame given at once asks for another before the next refresh: that one waits for it.
        assertTrue(waiting.tryAcquire(HUNG_SECONDS, TimeUnit.SECONDS))
        val third = CountDownLatch(1)
        clock.tickOnce { ticks.incrementAndGet(); third.countDown() }
        assertEquals(2, ticks.get(), "not given before its refresh")
        refreshes.release()
        assertTrue(third.await(HUNG_SECONDS, TimeUnit.SECONDS), "given at the refresh")
    }

    private companion object {
        const val HUNG_SECONDS = 10L
    }
}
