package toolkit.lwjgl

import org.junit.Assume
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.Platform
import org.lwjgl.system.linux.LinuxLibrary
import toolkit.lwjgl.NativeFunction.Type.DOUBLE
import toolkit.lwjgl.NativeFunction.Type.INT
import toolkit.lwjgl.NativeFunction.Type.TWO_DOUBLES
import kotlin.test.Test
import kotlin.test.assertEquals

/** C calls through libffi of every shape [NativeFunction] passes: integers, doubles, and structures of doubles by value, given and returned. */
class NativeFunctionTest {
    private val math = run {
        LwjglSetup.ensure()
        Assume.assumeTrue("the C library's mathematics by its Linux name", Platform.get() == Platform.LINUX)
        LinuxLibrary("libm.so.6")
    }

    @Test
    fun integersAndDoublesGoInAndComeBack() {
        val abs = NativeFunction(org.lwjgl.system.linux.LinuxLibrary("libc.so.6").getFunctionAddress("abs"), INT, INT)
        assertEquals(7L, abs.call(-7L))
        val pow = NativeFunction(math.getFunctionAddress("pow"), DOUBLE, DOUBLE, DOUBLE)
        assertEquals(1024.0, java.lang.Double.longBitsToDouble(pow.call(2.0.toRawBits(), 10.0.toRawBits())))
    }

    @Test
    fun aStructureOfTwoDoublesGoesByValue() {
        // C's double complex is passed as a structure of two doubles is.
        val cabs = NativeFunction(math.getFunctionAddress("cabs"), DOUBLE, TWO_DOUBLES)
        MemoryStack.stackPush().use { stack ->
            val value = stack.doubles(3.0, 4.0)
            assertEquals(5.0, java.lang.Double.longBitsToDouble(cabs.call(org.lwjgl.system.MemoryUtil.memAddress(value))))
        }
    }

    @Test
    fun aStructureOfTwoDoublesComesBackByValue() {
        // conj gives a double complex back, as a structure of two doubles comes back.
        val conj = NativeFunction(math.getFunctionAddress("conj"), TWO_DOUBLES, TWO_DOUBLES)
        MemoryStack.stackPush().use { stack ->
            val value = stack.doubles(3.0, 4.0)
            val into = stack.mallocDouble(2)
            conj.callInto(longArrayOf(org.lwjgl.system.MemoryUtil.memAddress(value)), org.lwjgl.system.MemoryUtil.memAddress(into))
            assertEquals(listOf(3.0, -4.0), List(2) { into.get(it) })
        }
    }

    @Test
    fun cCallsKotlinBack() {
        // qsort orders by a comparator of C's shape: int (*)(const void *, const void *).
        val compare = NativeCallback(INT, NativeFunction.Type.POINTER, NativeFunction.Type.POINTER) { (a, b) ->
            org.lwjgl.system.MemoryUtil.memGetInt(a).compareTo(org.lwjgl.system.MemoryUtil.memGetInt(b)).toLong()
        }
        compare.use {
            val qsort = NativeFunction(
                LinuxLibrary("libc.so.6").getFunctionAddress("qsort"), NativeFunction.Type.VOID,
                NativeFunction.Type.POINTER, NativeFunction.Type.ULONG, NativeFunction.Type.ULONG, NativeFunction.Type.POINTER,
            )
            MemoryStack.stackPush().use { stack ->
                val numbers = stack.ints(5, -3, 9, 0, 2)
                qsort.call(org.lwjgl.system.MemoryUtil.memAddress(numbers), 5, 4, compare.address)
                assertEquals(listOf(-3, 0, 2, 5, 9), List(5) { numbers.get(it) })
            }
        }
    }

    @Test
    fun aCallbackTakesAndGivesDoublesAndStructures() {
        val length = NativeCallback(DOUBLE, TWO_DOUBLES, DOUBLE) { (point, scale) ->
            val x = org.lwjgl.system.MemoryUtil.memGetDouble(point)
            val y = org.lwjgl.system.MemoryUtil.memGetDouble(point + 8)
            (Math.hypot(x, y) * java.lang.Double.longBitsToDouble(scale)).toRawBits()
        }
        length.use {
            val call = NativeFunction(length.address, DOUBLE, TWO_DOUBLES, DOUBLE)
            MemoryStack.stackPush().use { stack ->
                val point = stack.doubles(3.0, 4.0)
                assertEquals(10.0, java.lang.Double.longBitsToDouble(call.call(org.lwjgl.system.MemoryUtil.memAddress(point), 2.0.toRawBits())))
            }
        }
    }

    @Test
    fun aThrowingCallbackGivesZeroAndReportsIt() {
        val caught = java.util.concurrent.atomic.AtomicReference<Throwable>()
        val thread = Thread.currentThread()
        val before = thread.uncaughtExceptionHandler
        thread.uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, thrown -> caught.set(thrown) }
        try {
            NativeCallback(INT, INT) { error("broken") }.use { broken ->
                assertEquals(0L, NativeFunction(broken.address, INT, INT).call(4))
            }
        } finally {
            thread.uncaughtExceptionHandler = before
        }
        assertEquals("broken", caught.get()?.message)
    }
}
