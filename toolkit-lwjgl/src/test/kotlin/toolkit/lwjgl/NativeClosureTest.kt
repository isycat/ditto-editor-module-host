package toolkit.lwjgl

import org.lwjgl.system.MemoryUtil
import toolkit.lwjgl.NativeFunction.Type.BYTE
import toolkit.lwjgl.NativeFunction.Type.DOUBLE
import toolkit.lwjgl.NativeFunction.Type.INT
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.UINT
import toolkit.lwjgl.NativeFunction.Type.ULONG
import toolkit.lwjgl.NativeFunction.Type.VOID
import kotlin.test.Test
import kotlin.test.assertEquals

/** C functions made of Kotlin, called as C calls them, on every system: they need no library of the system's. */
class NativeClosureTest {
    @Test
    fun closuresOfDifferentShapesLiveBesideEachOther() {
        val said = ArrayList<Long>()
        val sum = NativeCallback(INT, INT, BYTE, UINT) { (a, b, c) -> a + b + c }
        val half = NativeCallback(DOUBLE, DOUBLE) { (value) -> (Double.fromBits(value) / 2).toRawBits() }
        val told = NativeCallback(VOID, POINTER) { (value) -> said.add(value); 0 }
        try {
            assertEquals(-6L, NativeFunction(sum.address, INT, INT, BYTE, UINT).call(-10, -3, 7))
            assertEquals(2.5, Double.fromBits(NativeFunction(half.address, DOUBLE, DOUBLE).call(5.0.toRawBits())))
            NativeFunction(told.address, VOID, POINTER).call(0x1234_5678_9ABCL)
            assertEquals(listOf(0x1234_5678_9ABCL), said)
        } finally {
            listOf(sum, half, told).forEach { it.close() }
        }
    }

    /** Nine arguments, as XGetGeometry and libffi's calls beyond the registers take: the last come on the stack. */
    @Test
    fun argumentsPastTheRegistersArrive() {
        val shape = Array(9) { ULONG }
        NativeClosure(ULONG, *shape) { arguments ->
            (0 until 9).fold(0L) { sum, index -> sum * 10 + MemoryUtil.memGetLong(NativeClosure.argument(arguments, index)) }
        }.use { digits ->
            assertEquals(123456789L, NativeFunction(digits.address, ULONG, *shape).call(1, 2, 3, 4, 5, 6, 7, 8, 9))
        }
    }

    @Test
    fun aClosureIsMadeAndClosedManyTimes() {
        repeat(2000) { round ->
            NativeCallback(INT, INT) { (value) -> value + round }.use { assertEquals(1L + round, NativeFunction(it.address, INT, INT).call(1)) }
        }
    }
}
