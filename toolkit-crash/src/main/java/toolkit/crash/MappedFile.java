package toolkit.crash;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

/**
 * A file mapped into memory: {@link #buffer()} its bytes, {@link #close()} unmapping it at once rather than when it is
 * collected (on Windows a file mapped into memory cannot be removed). The Java 21 version; the jar holds another for
 * Java 22 and later (src/java22), which maps through an arena: FileChannel.map without one makes its buffer by
 * reflection, some 20 ms as a program starts.
 */
final class MappedFile {
    private final ByteBuffer buffer;

    private MappedFile(ByteBuffer buffer) {
        this.buffer = buffer;
    }

    /** Maps the first {@code size} bytes of {@code channel}, read and written. The mapping outlives the channel. */
    static MappedFile map(FileChannel channel, long size) throws IOException {
        return new MappedFile(channel.map(FileChannel.MapMode.READ_WRITE, 0, size));
    }

    ByteBuffer buffer() {
        return buffer;
    }

    /** Unmaps the file. Only once nothing reads {@link #buffer()}. */
    void close() throws ReflectiveOperationException {
        Class<?> type = Class.forName("sun.misc.Unsafe");
        var field = type.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        type.getMethod("invokeCleaner", ByteBuffer.class).invoke(field.get(null), buffer);
    }
}
