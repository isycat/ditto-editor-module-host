package toolkit.lwjgl

import org.lwjgl.system.Callback
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.libffi.FFICIF
import org.lwjgl.system.libffi.FFIClosure
import org.lwjgl.system.libffi.LibFFI
import toolkit.lwjgl.NativeFunction.Type

/**
 * A C function made of Kotlin, for the system calls that take one LWJGL has no type for ([NativeFunction]'s other
 * half): [body] runs whenever C calls [address], on the thread that calls it, given its arguments as [NativeFunction]
 * passes them (each a Long: a double as its bits, a structure by value as the address of its bytes) and returning its
 * result as one. An exception [body] throws goes to its thread's handler, never into C, and the result is 0. Lives until
 * [close], which C must not call it after.
 */
class NativeCallback(returns: Type, private vararg val arguments: Type, private val body: (LongArray) -> Long) : AutoCloseable {
    private val closure = NativeClosure(returns, *arguments) { values -> body(given(values)) }

    /** Where C calls it. */
    val address: Long get() = closure.address

    /** The arguments, read from where C put them. */
    private fun given(values: Long) = LongArray(arguments.size) { index ->
        val at = NativeClosure.argument(values, index)
        val type = arguments[index]
        when {
            type.structure -> at
            type == Type.UINT -> MemoryUtil.memGetInt(at).toLong() and 0xFFFFFFFFL
            type.size == 1 -> MemoryUtil.memGetByte(at).toLong()
            type.size == 2 -> MemoryUtil.memGetShort(at).toLong()
            type.size == 4 -> MemoryUtil.memGetInt(at).toLong()
            else -> MemoryUtil.memGetLong(at)
        }
    }

    override fun close() = closure.close()
}

/**
 * A C function made of Kotlin, as [NativeCallback] is, that makes nothing as C calls it: [body] is given where C put the
 * arguments' pointers (`arguments`, one address per argument, 8 bytes apart, each pointing at its value) and returns
 * the result as a Long, so a callback C calls hundreds of times a second leaves nothing for the collector. An exception
 * [body] throws goes to its thread's handler, never into C, and the result is 0. Lives until [close].
 *
 * The closure is libffi's own, made here, and what it runs is a callback of LWJGL's of one fixed shape
 * ([ClosureFunction]): LWJGL 3.3 and 3.4 make callbacks of other shapes in ways the other does not have, and a program
 * may bring either.
 */
class NativeClosure(returns: Type, vararg arguments: Type, body: Body) : AutoCloseable {
    /** The callback's work: [arguments] is where the arguments' pointers are; its result, 0 for none. */
    fun interface Body {
        fun call(arguments: Long): Long
    }

    // The call's description, and the argument types it points at: kept for as long as the callback is.
    private val types = MemoryUtil.memAllocPointer(maxOf(1, arguments.size))
    private val cif = FFICIF.calloc()

    /** What the closure runs, as C calls it. */
    private val function: Long
    private val closure: FFIClosure

    /** Where C calls it. */
    val address: Long

    init {
        LwjglSetup.ensure()
        require(!returns.structure) { "a structure returned by value is written where the caller says, which this does not do" }
        for ((index, type) in arguments.withIndex()) types.put(index, type.ffi)
        types.limit(arguments.size)
        check(LibFFI.ffi_prep_cif(cif, LibFFI.FFI_DEFAULT_ABI, returns.ffi, types) == LibFFI.FFI_OK) { "libffi cannot make this shape" }
        function = Run(returns != Type.VOID, body).address()
        MemoryStack.stackPush().use { stack ->
            val code = stack.mallocPointer(1)
            closure = LibFFI.ffi_closure_alloc(FFIClosure.SIZEOF.toLong(), code) ?: throw OutOfMemoryError("no room for a libffi closure")
            address = code.get(0)
        }
        check(LibFFI.ffi_prep_closure_loc(closure, cif, function, MemoryUtil.NULL, address) == LibFFI.FFI_OK) { "libffi cannot make this closure" }
    }

    override fun close() {
        LibFFI.ffi_closure_free(closure)
        Callback.free(function)
        cif.free()
        MemoryUtil.memFree(types)
    }

    /** Runs [body] straight from C's call, with nothing between that would box a Long. */
    private class Run(private val gives: Boolean, private val body: Body) : ClosureFunction {
        override fun invoke(cif: Long, result: Long, arguments: Long, data: Long) {
            val value = try {
                body.call(arguments)
            } catch (thrown: Throwable) {
                val thread = Thread.currentThread()
                thread.uncaughtExceptionHandler.uncaughtException(thread, thrown)
                0L
            }
            // libffi takes a result narrower than a register as a whole one (ffi_arg), widened as its type is.
            if (gives) MemoryUtil.memPutLong(result, value)
        }
    }

    companion object {
        /** The [index]th argument's pointer, from where C put them. */
        fun argument(arguments: Long, index: Int): Long = MemoryUtil.memGetAddress(arguments + index * 8L)
    }
}
