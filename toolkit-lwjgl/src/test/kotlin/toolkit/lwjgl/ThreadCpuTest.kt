package toolkit.lwjgl

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A thread's processor time counts its running alone: time spent asleep counts nothing, and spinning costs the time
 * that passes at most. Nothing here loads the machine on purpose: tests run on the local machine while she works.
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
        while (System.nanoTime() - t0 < 100_000_000L) Thread.onSpinWait()
        val passed = System.nanoTime() - t0
        val cost = ThreadCpu.nanos() - began
        // However busy the machine, a thread runs no longer than the time that passes, and a spin runs some of it.
        assertTrue(cost in 1_000_000..passed + 2_000_000, "spinning ${passed / 1e6} ms cost ${cost / 1e6} ms of processor time")
    }
}
