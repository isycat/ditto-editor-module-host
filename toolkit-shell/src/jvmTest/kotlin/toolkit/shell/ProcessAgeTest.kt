package toolkit.shell

import java.lang.management.ManagementFactory
import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A process's age is told by the order things started in, never by how long a start took: the launcher's part of it
 * is the system's time to make the process and load its runtime, which grows with how busy the machine is (1,284 ms
 * on a busy PC, 12-10), so no bound on it holds.
 */
class ProcessAgeTest {
    /** The process started before its JVM did: at least as old as the JVM, to the hundredth of a second Linux counts in. */
    @Test
    fun theProcessIsAtLeastAsOldAsItsJvm() {
        val uptime = ManagementFactory.getRuntimeMXBean().uptime
        val age = assertNotNull(ProcessAge.millis())
        assertTrue(age >= uptime - TICK, "process $age ms old, its JVM $uptime ms")
    }

    /** The process started after the one that started it: never older than its parent, counted the same way. */
    @Test
    fun theProcessIsNoOlderThanItsParent() {
        val parent = assertNotNull(ProcessHandle.current().parent().orElse(null), "the process has a parent")
        val age = assertNotNull(ProcessAge.millis())
        val parentAge = assertNotNull(ProcessAge.millisOf(parent))
        assertTrue(age <= parentAge + TICK, "process $age ms old, its parent $parentAge ms")
    }

    /**
     * Java's own start instant, where it is exact, is the same start: on Linux it is rounded to the boot's whole second,
     * so the two differ by less than one (254 ms on 12-02).
     */
    @Test
    fun javasOwnStartIsTheSameStartToTheBootsSecond() {
        val own = ProcessHandle.current().info().startInstant().orElse(null) ?: return
        val age = assertNotNull(ProcessAge.millis())
        val javas = Duration.between(own, Instant.now()).toMillis()
        assertTrue(abs(javas - age) <= BOOT_SECOND + TICK, "process $age ms old, Java says $javas ms")
    }

    private companion object {
        /** The coarsest count of a process's start: Linux's clock tick, a hundredth of a second, both ways. */
        const val TICK = 20L

        /** How far Java's own start instant is from the kernel's on Linux at most: the boot time's rounding. */
        const val BOOT_SECOND = 1000L
    }
}
