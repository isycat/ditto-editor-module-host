package toolkit.crash

import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CrashContextTest {
    private fun copy(context: CrashContext): ByteBuffer {
        val memory = context.memory
        return ByteBuffer.allocate(memory.capacity()).also { for (i in 0 until memory.capacity()) it.put(i, memory.get(i)) }
    }

    @Test
    fun aValueKeepsItsLastLine() {
        val context = CrashContext.inMemory()
        val gpu = context.value("gpu")
        gpu.set("none yet")
        gpu.set("NVIDIA GeForce RTX 4080, driver 621.14")
        assertEquals(listOf("gpu" to listOf("NVIDIA GeForce RTX 4080, driver 621.14")), CrashContext.read(copy(context)))
    }

    @Test
    fun aTrailKeepsItsLastLinesOldestFirst() {
        val context = CrashContext.inMemory()
        val submissions = context.trail("submissions", 3)
        for (i in 1..5) submissions.add("submission $i")
        assertEquals(listOf("submission 3", "submission 4", "submission 5"), CrashContext.read(copy(context)).single().second)
    }

    @Test
    fun namesShowInTheOrderTheyWereMade() {
        val context = CrashContext.inMemory()
        val later = context.value("later")
        val first = context.value("first")
        later.set("b")
        first.set("a")
        assertEquals(listOf("later", "first"), CrashContext.read(copy(context)).map { it.first })
    }

    @Test
    fun textIsUtf8AndCutToFitWhole() {
        val context = CrashContext.inMemory()
        context.value("name").set("ünïcödé ✓ 🌙")
        context.value("long").set("x".repeat(5000) + "✓".repeat(500))
        val read = CrashContext.read(copy(context)).toMap()
        assertEquals("ünïcödé ✓ 🌙", read.getValue("name").single())
        val long = read.getValue("long").single()
        assertTrue(long.length in 900..960 && long.all { it == 'x' }, "cut at a whole character")
    }

    @Test
    fun anUnwrittenRecordIsLeftOut() {
        val context = CrashContext.inMemory()
        context.value("never set")
        context.trail("half used", 4).add("one")
        assertEquals(listOf("half used" to listOf("one")), CrashContext.read(copy(context)))
    }

    @Test
    fun aCleanEndIsKept() {
        val context = CrashContext.inMemory()
        assertFalse(CrashContext.endedCleanly(copy(context)))
        context.endedCleanly = true
        assertTrue(CrashContext.endedCleanly(copy(context)))
    }

    @Test
    fun movingKeepsWhatWasWritten() {
        val context = CrashContext.inMemory()
        val value = context.value("before")
        value.set("one")
        context.moveTo(ByteBuffer.allocateDirect(CrashContext.SIZE))
        context.value("after").set("two")
        value.set("three")
        assertEquals(listOf("before" to listOf("three"), "after" to listOf("two")), CrashContext.read(copy(context)))
    }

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
