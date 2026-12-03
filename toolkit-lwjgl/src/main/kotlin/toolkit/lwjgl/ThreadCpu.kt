package toolkit.lwjgl

import org.lwjgl.system.JNI
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.SharedLibrary
import java.lang.management.ManagementFactory

/**
 * The processor time the calling thread has spent running, in nanoseconds: what a piece of work cost the machine,
 * whatever else the machine was doing. A thread waiting to be scheduled, or blocked, accrues none of it, so a cost
 * measured this way on a busy machine is the cost measured on a quiet one.
 *
 * On Windows it counts the thread's own processor cycles (QueryThreadCycleTime), precise to the cycle, converted at the
 * rate the cycle counter runs ([cyclesPerNano]); the JVM's own thread time there moves only on the scheduler's 15.6 ms
 * tick, too coarse for a frame. Elsewhere it is the JVM's thread time (ThreadMXBean), which those systems keep precisely.
 */
object ThreadCpu {
    private val windows = System.getProperty("os.name").startsWith("Windows")

    private val kernel32: SharedLibrary? = if (windows) {
        LwjglSetup.ensure()
        org.lwjgl.system.Library.loadNative(ThreadCpu::class.java, "org.lwjgl", "kernel32")
    } else {
        null
    }

    private val queryThreadCycleTime: Long = kernel32?.getFunctionAddress("QueryThreadCycleTime") ?: 0L

    private val threads = ManagementFactory.getThreadMXBean()

    /** The calling thread's processor cycles so far, on Windows. */
    private fun cycles(): Long = MemoryStack.stackPush().use { stack ->
        val out = stack.mallocLong(1)
        // GetCurrentThread's pseudo handle, -2: the calling thread.
        check(JNI.invokePPI(-2L, org.lwjgl.system.MemoryUtil.memAddress(out), queryThreadCycleTime) != 0) { "QueryThreadCycleTime failed" }
        out.get(0)
    }

    /**
     * The cycle counter's rate, per nanosecond: the most cycles a thread ran in a nanosecond of several short spins, as a
     * spin the system did not interrupt counts every cycle and an interrupted one fewer.
     */
    val cyclesPerNano: Double = if (queryThreadCycleTime == 0L) 1.0 else run {
        // Measured as the object is made, so no reading of [nanos] is ever taken across it.
        var best = 0.0
        repeat(20) {
            val c0 = cycles()
            val t0 = System.nanoTime()
            while (System.nanoTime() - t0 < 2_000_000L) Thread.onSpinWait()
            val c1 = cycles()
            val t1 = System.nanoTime()
            best = maxOf(best, (c1 - c0).toDouble() / (t1 - t0))
        }
        best
    }

    /** The processor time the calling thread has run so far, in nanoseconds; differences of it are what work cost. */
    fun nanos(): Long = if (queryThreadCycleTime != 0L) (cycles() / cyclesPerNano).toLong() else threads.currentThreadCpuTime

    /** The share of the machine's processors busy now, 0 to 1, as the system reports it: to print beside a timing. */
    fun machineLoad(): Double = (ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean).cpuLoad.coerceAtLeast(0.0)
}
