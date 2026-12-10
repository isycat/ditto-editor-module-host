package toolkit.crash

import kotlin.test.Test
import kotlin.test.assertEquals

class CrashContextAllocationTest {
    @Test
    fun writingAllocatesNothing() {
        val context = CrashContext.inMemory()
        val trail = context.trail("frames", 8)
        val text = StringBuilder("frame 0")
        val threads = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        repeat(1000) { trail.add(text) }
        val before = threads.getThreadAllocatedBytes(Thread.currentThread().threadId())
        repeat(1000) { trail.add(text) }
        assertEquals(0L, threads.getThreadAllocatedBytes(Thread.currentThread().threadId()) - before)
    }
}
