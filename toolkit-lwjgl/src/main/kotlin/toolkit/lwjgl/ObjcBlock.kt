package toolkit.lwjgl

import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.macosx.MacOSXLibrary

/**
 * Objective-C's blocks (the closures AppKit takes as arguments, as an event monitor's handler) made on macOS of a C
 * function: [global] calls [invoke], whose first argument is the block itself, then the block's own, [signature] its
 * Objective-C type encoding. A global block, which the runtime never copies or frees: its memory is the caller's, freed
 * with [free] once nothing holds the block.
 */
object ObjcBlock {
    fun global(invoke: Long, signature: String): Long {
        val encoded = signature.toByteArray(Charsets.US_ASCII)
        // Block_literal: isa, flags, reserved, invoke, descriptor; Block_descriptor: reserved, size, signature.
        val literal = MemoryUtil.nmemCallocChecked(1, BLOCK_SIZE + 24L + encoded.size + 1)
        val descriptor = literal + BLOCK_SIZE
        val text = descriptor + 24
        MemoryUtil.memPutAddress(literal, globalBlock)
        MemoryUtil.memPutInt(literal + 8, BLOCK_IS_GLOBAL or BLOCK_HAS_SIGNATURE)
        MemoryUtil.memPutAddress(literal + 16, invoke)
        MemoryUtil.memPutAddress(literal + 24, descriptor)
        MemoryUtil.memPutLong(descriptor + 8, BLOCK_SIZE)
        MemoryUtil.memPutAddress(descriptor + 16, text)
        for ((index, byte) in encoded.withIndex()) MemoryUtil.memPutByte(text + index, byte)
        return literal
    }

    fun free(block: Long) = MemoryUtil.nmemFree(block)

    private val globalBlock by lazy {
        LwjglSetup.ensure()
        MacOSXLibrary.create("/usr/lib/libSystem.B.dylib").getFunctionAddress("_NSConcreteGlobalBlock").also { check(it != 0L) { "no blocks runtime" } }
    }

    private const val BLOCK_SIZE = 32L
    private const val BLOCK_IS_GLOBAL = 1 shl 28
    private const val BLOCK_HAS_SIGNATURE = 1 shl 30
}
