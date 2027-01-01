package toolkit.ui.host

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A wait for the system that never returns ([BoundedWait]) holds nobody up for good: the interface's frames go on by time. */
class BoundedWaitTest {
    @Test
    fun ticksGoOnWhileAWaitDoesNotReturnAndFollowItAgainOnceItDoes() {
        val stuck = CountDownLatch(1)
        val calls = AtomicInteger()
        // The third call hangs, as a compositor that tells no frame and no error.
        val wait = BoundedWait("bounded wait test", 50_000_000L) {
            if (calls.incrementAndGet() == 3) stuck.await()
            true
        }
        val came = java.util.Collections.synchronizedList(ArrayList<Boolean>())
        val clock = RefreshWaiter("refresh waiter test", waitForRefresh = { came += wait.next() }, rested = {}, deliver = { it.run() })
        fun tick() {
            val ticked = CountDownLatch(1)
            clock.tickOnce { ticked.countDown() }
            assertTrue(ticked.await(10, TimeUnit.SECONDS), "a tick after $came")
        }
        repeat(20) { tick() }
        assertEquals(listOf(true, true, false), came.take(3))
        assertFalse(came.drop(2).any { it })
        assertEquals(3, calls.get(), "no other call while one is out")
        stuck.countDown()
        val end = System.nanoTime() + 10_000_000_000L
        while (!came.last() && System.nanoTime() < end) tick()
        assertTrue(came.last(), "the refreshes are followed again")
    }

    @Test
    fun aWaitThatReturnsInTimeTellsWhatItReturned() {
        val answers = ArrayDeque(listOf(true, false, true))
        val wait = BoundedWait("bounded wait test", 10_000_000_000L) { answers.removeFirst() }
        assertEquals(listOf(true, false, true), List(3) { wait.next() })
    }
}
