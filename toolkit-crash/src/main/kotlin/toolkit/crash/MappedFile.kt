package toolkit.crash

import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * A file mapped into memory: [buffer] its bytes, [close] unmapping it at once rather than when it is collected (on
 * Windows a file mapped into memory cannot be removed). This is the Java 21 version; the jar holds another for Java 22
 * and later (src/java22), which maps through an arena: FileChannel.map without one makes its buffer by reflection,
 * some 20 ms as a program starts.
 */
internal class MappedFile private constructor(val buffer: ByteBuffer) {
    /** Unmaps the file. Only once nothing reads [buffer]. */
    fun close() {
        val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        unsafe.javaClass.getMethod("invokeCleaner", ByteBuffer::class.java).invoke(unsafe, buffer)
    }

    companion object {
        /** Maps the first [size] bytes of [channel], read and written. The mapping outlives the channel. */
        fun map(channel: FileChannel, size: Long): MappedFile =
            MappedFile(channel.map(FileChannel.MapMode.READ_WRITE, 0, size))
    }
}
