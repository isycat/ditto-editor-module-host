package toolkit.lwjgl

import org.lwjgl.system.Callback
import org.lwjgl.system.CallbackI
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.libffi.FFICIF
import org.lwjgl.system.libffi.LibFFI
import toolkit.lwjgl.NativeFunction.Type

/**
 * A C function made of Kotlin, for the system calls that take one LWJGL has no type for ([NativeFunction]'s other
 * half): [body] runs whenever C calls [address], on the thread that calls it, given its arguments as [NativeFunction]
 * passes them (each a Long: a double as its bits, a structure by value as the address of its bytes) and returning its
 * result as one. An exception [body] throws goes to its thread's handler, never into C, and the result is 0. Lives until
 * [close], which C must not call it after.
 */
class NativeCallback(private val returns: Type, private vararg val arguments: Type, private val body: (LongArray) -> Long) : AutoCloseable {
    // The call's description, and the argument types it points at: kept for as long as the callback is.
    private val types = MemoryUtil.memAllocPointer(maxOf(1, arguments.size))
    private val cif = FFICIF.calloc()

    private val closure: Callback

    init {
        LwjglSetup.ensure()
        require(!returns.structure) { "a structure returned by value is written where the caller says, which this does not do" }
        for ((index, type) in arguments.withIndex()) types.put(index, type.ffi)
        types.limit(arguments.size)
        check(LibFFI.ffi_prep_cif(cif, LibFFI.FFI_DEFAULT_ABI, returns.ffi, types) == LibFFI.FFI_OK) { "libffi cannot make this shape" }
        closure = Closure(cif, ::called)
    }

    /** Where C calls it. */
    val address: Long get() = closure.address()

    private fun called(result: Long, values: Long) {
        val given = LongArray(arguments.size) { index ->
            val at = MemoryUtil.memGetAddress(values + index * 8L)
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
        val value = try {
            body(given)
        } catch (thrown: Throwable) {
            val thread = Thread.currentThread()
            thread.uncaughtExceptionHandler.uncaughtException(thread, thrown)
            0L
        }
        // libffi takes a result narrower than a register as a whole one (ffi_arg), widened as its type is.
        if (returns != Type.VOID) MemoryUtil.memPutLong(result, value)
    }

    override fun close() {
        closure.free()
        cif.free()
        MemoryUtil.memFree(types)
    }

    /** LWJGL's closure on [cif], calling [call] with where the result goes and where the arguments' pointers are. */
    private class Closure(private val cif: FFICIF, private val call: (Long, Long) -> Unit) : Callback(cif), CallbackI {
        override fun getCallInterface(): FFICIF = cif

        override fun callback(ret: Long, args: Long) = call(ret, args)

        override fun address(): Long = super<Callback>.address()
    }
}

/**
 * A C function made of Kotlin, as [NativeCallback] is, that makes nothing as C calls it: [body] is given where C put the
 * arguments' pointers (`arguments`, one address per argument, 8 bytes apart, each pointing at its value) and returns
 * the result as a Long, so a callback C calls hundreds of times a second leaves nothing for the collector. An exception
 * [body] throws goes to its thread's handler, never into C, and the result is 0. Lives until [close].
 */
class NativeClosure(private val returns: Type, private vararg val arguments: Type, private val body: Body) : AutoCloseable {
    /** The callback's work: [arguments] is where the arguments' pointers are; its result, 0 for none. */
    fun interface Body {
        fun call(arguments: Long): Long
    }

    private val types = MemoryUtil.memAllocPointer(maxOf(1, arguments.size))
    private val cif = FFICIF.calloc()
    private val closure: Callback

    init {
        LwjglSetup.ensure()
        require(!returns.structure) { "a structure returned by value is written where the caller says, which this does not do" }
        for ((index, type) in arguments.withIndex()) types.put(index, type.ffi)
        types.limit(arguments.size)
        check(LibFFI.ffi_prep_cif(cif, LibFFI.FFI_DEFAULT_ABI, returns.ffi, types) == LibFFI.FFI_OK) { "libffi cannot make this shape" }
        closure = Closure(cif, returns != Type.VOID, body)
    }

    /** Where C calls it. */
    val address: Long get() = closure.address()

    override fun close() {
        closure.free()
        cif.free()
        MemoryUtil.memFree(types)
    }

    /** LWJGL's closure on [cif], running [body] straight from C's call, with nothing between that would box a Long. */
    private class Closure(private val cif: FFICIF, private val gives: Boolean, private val body: Body) : Callback(cif), CallbackI {
        override fun getCallInterface(): FFICIF = cif

        override fun callback(ret: Long, args: Long) {
            val value = try {
                body.call(args)
            } catch (thrown: Throwable) {
                val thread = Thread.currentThread()
                thread.uncaughtExceptionHandler.uncaughtException(thread, thrown)
                0L
            }
            // libffi takes a result narrower than a register as a whole one (ffi_arg).
            if (gives) MemoryUtil.memPutLong(ret, value)
        }

        override fun address(): Long = super<Callback>.address()
    }

    companion object {
        /** The [index]th argument's pointer, from where C put them. */
        fun argument(arguments: Long, index: Int): Long = MemoryUtil.memGetAddress(arguments + index * 8L)
    }
}
