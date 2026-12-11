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
        // The count read once first: its own first read may set itself up, which is no write's.
        val id = Thread.currentThread().threadId()
        threads.getThreadAllocatedBytes(id)
        val before = threads.getThreadAllocatedBytes(id)
        repeat(1000) { trail.add(text) }
        assertEquals(0L, threads.getThreadAllocatedBytes(id) - before)
    }
}
