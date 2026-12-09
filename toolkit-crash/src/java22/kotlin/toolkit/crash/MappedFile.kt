package toolkit.crash

import java.lang.foreign.Arena
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * A file mapped into memory: [buffer] its bytes, [close] unmapping it at once. The Java 22 and later version of
 * src/main's, in the jar's META-INF/versions/22: mapped through an arena of its own, with no reflection, and unmapped by
 * closing it.
 */
internal class MappedFile private constructor(private val arena: Arena, val buffer: ByteBuffer) {
    /** Unmaps the file. Only once nothing reads [buffer]. */
    fun close() = arena.close()

    companion object {
        /** Maps the first [size] bytes of [channel], read and written. The mapping outlives the channel. */
        fun map(channel: FileChannel, size: Long): MappedFile {
            // Shared: the breadcrumbs are written from every thread.
            val arena = Arena.ofShared()
            return try {
                MappedFile(arena, channel.map(FileChannel.MapMode.READ_WRITE, 0, size, arena).asByteBuffer())
            } catch (failure: Throwable) {
                arena.close()
                throw failure
            }
        }
    }
}
