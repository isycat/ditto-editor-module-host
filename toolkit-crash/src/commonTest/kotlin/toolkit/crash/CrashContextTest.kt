package toolkit.crash

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CrashContextTest {
    private fun copy(context: CrashContext): ByteArray = context.current.bytes(0, context.current.size)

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
        context.moveTo(crashMemory(CrashContext.SIZE))
        context.value("after").set("two")
        value.set("three")
        assertEquals(listOf("before" to listOf("three"), "after" to listOf("two")), CrashContext.read(copy(context)))
    }

    @Test
    fun aSnapshotIsWhatAReportReads() {
        val context = CrashContext.inMemory()
        context.trail("opening a file", 4).add("open requested: README.md")
        context.value("gpu").set("none")
        assertEquals(listOf("opening a file" to listOf("open requested: README.md"), "gpu" to listOf("none")), context.snapshot())
        assertEquals(CrashContext.read(copy(context)), context.snapshot())
    }
}
