package toolkit.crash

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A direct buffer's memory, which the native handler reads through JNI: memory of the JVM's own, or a mapped file. */
internal class BufferMemory(buffer: ByteBuffer) : CrashMemory {
    val buffer: ByteBuffer = buffer.order(ByteOrder.LITTLE_ENDIAN)

    override val size: Int get() = buffer.capacity()

    override fun byte(at: Int): Byte = buffer.get(at)

    override fun setByte(at: Int, value: Byte) {
        buffer.put(at, value)
    }

    override fun short(at: Int): Short = buffer.getShort(at)

    override fun setShort(at: Int, value: Short) {
        buffer.putShort(at, value)
    }

    override fun int(at: Int): Int = buffer.getInt(at)

    override fun setInt(at: Int, value: Int) {
        buffer.putInt(at, value)
    }

    override fun long(at: Int): Long = buffer.getLong(at)

    override fun setLong(at: Int, value: Long) {
        buffer.putLong(at, value)
    }
}

internal actual fun crashMemory(size: Int): CrashMemory = BufferMemory(ByteBuffer.allocateDirect(size))

/** The direct buffer the context's records are in now, which the native handler is given. */
internal val CrashContext.buffer: ByteBuffer get() = (current as BufferMemory).buffer

internal actual fun epochMillis(): Long = System.currentTimeMillis()
