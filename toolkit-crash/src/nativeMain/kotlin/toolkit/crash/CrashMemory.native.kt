@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.crash

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.ShortVar
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.value
import platform.posix.memset

/**
 * [size] bytes at [at], which the native handler reads as they are: the program's own memory, or a run's file mapped
 * there. Every target Kotlin/Native builds for is little-endian, as the records are.
 */
internal class PointerMemory(val at: CPointer<ByteVar>, override val size: Int) : CrashMemory {
    override fun byte(at: Int): Byte = this.at[at]

    override fun setByte(at: Int, value: Byte) {
        this.at[at] = value
    }

    override fun short(at: Int): Short = (this.at + at)!!.reinterpret<ShortVar>().pointed.value

    override fun setShort(at: Int, value: Short) {
        (this.at + at)!!.reinterpret<ShortVar>().pointed.value = value
    }

    override fun int(at: Int): Int = (this.at + at)!!.reinterpret<IntVar>().pointed.value

    override fun setInt(at: Int, value: Int) {
        (this.at + at)!!.reinterpret<IntVar>().pointed.value = value
    }

    override fun long(at: Int): Long = (this.at + at)!!.reinterpret<LongVar>().pointed.value

    override fun setLong(at: Int, value: Long) {
        (this.at + at)!!.reinterpret<LongVar>().pointed.value = value
    }

    /** The memory as C takes it. */
    val bytes: CPointer<UByteVar> get() = at.reinterpret()
}

// Kept for the process's life: the handler may read it as the process ends.
internal actual fun crashMemory(size: Int): CrashMemory {
    val memory = nativeHeap.allocArray<ByteVar>(size)
    memset(memory, 0, size.convert())
    return PointerMemory(memory, size)
}

internal actual fun epochMillis(): Long = toolkit.crash.handler.toolkit_crash_now()
