package toolkit.lwjgl

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A thread's processor time counts its running alone: time spent asleep counts nothing, and spinning costs the time
 * that passes at most. Nothing here loads the machine unnecessarily.
 */
class ThreadCpuTest {
    @Test
    fun sleepingCostsNothing() {
        val began = ThreadCpu.nanos()
        Thread.sleep(200)
        val cost = ThreadCpu.nanos() - began
        assertTrue(cost < 5_000_000, "sleeping 200 ms cost $cost ns of processor time")
    }

    @Test
    fun spinningCostsNoMoreThanPassesAndSomething() {
        val began = ThreadCpu.nanos()
        val t0 = System.nanoTime()
        // On a machine that is busy with others it may not have run in its first 100 ms: it goes on until it has.
        var cost = 0L
        while (System.nanoTime() - t0 < 100_000_000L || cost < 1_000_000L && System.nanoTime() - t0 < 5_000_000_000L) {
            Thread.onSpinWait()
            cost = ThreadCpu.nanos() - began
        }
        val passed = System.nanoTime() - t0
        // However busy the machine, a thread runs no longer than the time that passes, and a spin runs some of it. Windows
        // may count it in ticks of its clock, 15.6 ms each, and a whole one where only a part was run.
        assertTrue(cost in 1_000_000..passed + 16_000_000, "spinning ${passed / 1e6} ms cost ${cost / 1e6} ms of processor time")
    }
}
