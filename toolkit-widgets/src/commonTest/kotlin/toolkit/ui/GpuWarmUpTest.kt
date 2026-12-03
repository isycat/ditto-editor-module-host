package toolkit.ui

import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals

/** The drawings a view asks the host to make off screen: each key once a process, with its parts as asked. */
class GpuWarmUpTest {
    @Test
    fun eachKeyIsDrawnOnceAProcess() {
        val warmUp = GpuWarmUp()
        warmUp.ask(GpuWarmUp.Drawing("canvas", IntSize(8, 8), listOf({}, {})))
        warmUp.ask(GpuWarmUp.Drawing("canvas", IntSize(8, 8), listOf({})))
        warmUp.ask(GpuWarmUp.Drawing("menu", IntSize(8, 8), listOf({})))
        assertEquals(listOf("canvas" to 2, "menu" to 1), warmUp.take().map { it.key to it.parts.size })
        assertEquals(emptyList(), warmUp.take())
        // A page that opens again asks again: its drawing was made, and is not made twice.
        warmUp.ask(GpuWarmUp.Drawing("canvas", IntSize(8, 8), listOf({})))
        assertEquals(emptyList(), warmUp.take())
    }
}
