package toolkit.crash

import kotlin.test.Test
import kotlin.test.assertEquals

class CrashContextAllocationTest {
    /**
     * A thousand writes allocate nothing once warm. Measured over a few windows, the least of them: a fresh JVM's
     * first windows also count one-time work of its own on the thread (952 bytes on Java 25 on Linux and macOS),
     * while a write that allocated would allocate in every window.
     */
    @Test
    fun writingAllocatesNothing() {
        val context = CrashContext.inMemory()
        val trail = context.trail("frames", 8)
        val text = StringBuilder("frame 0")
        val threads = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val id = Thread.currentThread().threadId()
        repeat(1000) { trail.add(text) }
        val least = (1..5).minOf {
            val before = threads.getThreadAllocatedBytes(id)
            repeat(1000) { trail.add(text) }
            threads.getThreadAllocatedBytes(id) - before
        }
        assertEquals(0L, least)
    }
}
