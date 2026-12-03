package toolkit.lwjgl

import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.libffi.FFICIF
import org.lwjgl.system.libffi.FFIType
import org.lwjgl.system.libffi.LibFFI

/**
 * A C function at [address] called through libffi, for the system calls LWJGL binds no Java method for and whose
 * arguments fit none of its own call shapes. [returns] and [arguments] are its C types ([Type]); each argument is passed
 * as a Long, and the result comes back as one, sign-extended where the type is signed: a double as its bits
 * (java.lang.Double.doubleToRawLongBits), a structure passed by value as the address of its bytes; a structure returned
 * by value is written where the caller says ([callInto]). Prepared once, then called from any thread.
 */
class NativeFunction(private val address: Long, private val returns: Type, private vararg val arguments: Type) {
    /** C's integer, pointer and floating types, and structures of doubles, as libffi names them. */
    enum class Type(internal val ffi: FFIType, internal val size: Int) {
        VOID(LibFFI.ffi_type_void, 0),

        /** A one-byte integer, as C's char and Objective-C's BOOL. */
        BYTE(LibFFI.ffi_type_sint8, 1),
        INT(LibFFI.ffi_type_sint32, 4),
        UINT(LibFFI.ffi_type_uint32, 4),
        SHORT(LibFFI.ffi_type_sint16, 2),
        LONG(LibFFI.ffi_type_sint64, 8),
        ULONG(LibFFI.ffi_type_uint64, 8),
        POINTER(LibFFI.ffi_type_pointer, 8),
        DOUBLE(LibFFI.ffi_type_double, 8),

        /** A structure of two doubles passed by value, as Core Graphics' CGSize and CGPoint: its address is passed. */
        TWO_DOUBLES(doubles(2), 16),

        /** A structure of four doubles passed by value, as Core Graphics' CGRect: its address is passed. */
        FOUR_DOUBLES(doubles(4), 32),
        ;

        internal val structure: Boolean get() = size > 8
    }

    // The call's description, and the argument types it points at: kept for as long as the function is.
    private val types = MemoryUtil.memAllocPointer(maxOf(1, arguments.size))
    private val cif = FFICIF.calloc()

    init {
        LwjglSetup.ensure()
        require(address != MemoryUtil.NULL) { "no such function" }
        for ((index, type) in arguments.withIndex()) types.put(index, type.ffi)
        types.limit(arguments.size)
        check(LibFFI.ffi_prep_cif(cif, LibFFI.FFI_DEFAULT_ABI, returns.ffi, types) == LibFFI.FFI_OK) { "libffi cannot call this shape" }
    }

    /** Calls the function with [values], one for each of its arguments; its result (0 for none). */
    fun call(vararg values: Long): Long = callWith(values)

    /**
     * Calls the function with [values], one for each of its arguments, as [call] does, without making anything: a caller
     * that keeps one array for its arguments calls it as often as it likes and leaves nothing for the collector.
     */
    fun callWith(values: LongArray): Long {
        require(!returns.structure) { "a structure returned by value is written where the caller says: callInto" }
        return invoke(values, 0L)
    }

    /**
     * Calls the function with [values], as [callWith] does, where it returns a structure by value: its bytes are written
     * at [into], which holds as many as [returns] has. Makes nothing.
     */
    fun callInto(values: LongArray, into: Long) {
        require(returns.structure) { "the function returns no structure" }
        invoke(values, into)
    }

    private fun invoke(values: LongArray, into: Long): Long {
        require(values.size == arguments.size) { "${arguments.size} arguments, not ${values.size}" }
        MemoryStack.stackPush().use { stack ->
            // Addresses on the thread's own stack, not buffers, so nothing is made: the arguments' slots, libffi's
            // pointers to them, and where the result goes.
            val slots = stack.nmalloc(8, maxOf(1, values.size) * 8)
            val pointers = stack.nmalloc(8, maxOf(1, values.size) * 8)
            for (index in values.indices) {
                val value = values[index]
                // libffi reads each argument where its pointer points: a structure's own bytes, as they are.
                if (arguments[index].structure) {
                    MemoryUtil.memPutAddress(pointers + index * 8L, value)
                    continue
                }
                val slot = slots + index * 8L
                when (arguments[index].size) {
                    1 -> MemoryUtil.memPutByte(slot, value.toByte())
                    2 -> MemoryUtil.memPutShort(slot, value.toShort())
                    4 -> MemoryUtil.memPutInt(slot, value.toInt())
                    else -> MemoryUtil.memPutLong(slot, value)
                }
                MemoryUtil.memPutAddress(pointers + index * 8L, slot)
            }
            // libffi widens results narrower than a register to a whole one.
            if (into != 0L) {
                LibFFI.nffi_call(cif.address(), address, into, pointers)
                return 0
            }
            val result = stack.nmalloc(8, 8)
            LibFFI.nffi_call(cif.address(), address, result, pointers)
            val whole = MemoryUtil.memGetLong(result)
            return when (returns) {
                Type.VOID -> 0
                Type.INT -> whole.toInt().toLong()
                Type.SHORT -> whole.toShort().toLong()
                Type.BYTE -> whole.toByte().toLong()
                Type.UINT -> whole and 0xFFFFFFFFL
                else -> whole
            }
        }
    }
}

/** libffi's description of a structure of [count] doubles, kept for as long as the program runs. */
private fun doubles(count: Int): FFIType {
    val elements = MemoryUtil.memAllocPointer(count + 1)
    repeat(count) { elements.put(it, LibFFI.ffi_type_double) }
    elements.put(count, MemoryUtil.NULL)
    return FFIType.calloc().type(LibFFI.FFI_TYPE_STRUCT).elements(elements)
}
