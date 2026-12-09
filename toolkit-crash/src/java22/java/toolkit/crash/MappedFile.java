package toolkit.crash;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

/**
 * A file mapped into memory: {@link #buffer()} its bytes, {@link #close()} unmapping it at once. The Java 22 and later
 * version of src/main's, in the jar's META-INF/versions/22: mapped through an arena of its own, with no reflection, and
 * unmapped by closing it.
 */
final class MappedFile {
    private final Arena arena;
    private final ByteBuffer buffer;

    private MappedFile(Arena arena, ByteBuffer buffer) {
        this.arena = arena;
        this.buffer = buffer;
    }

    /** Maps the first {@code size} bytes of {@code channel}, read and written. The mapping outlives the channel. */
    static MappedFile map(FileChannel channel, long size) throws IOException {
        // Shared: the breadcrumbs are written from every thread.
        Arena arena = Arena.ofShared();
        try {
            return new MappedFile(arena, channel.map(FileChannel.MapMode.READ_WRITE, 0, size, arena).asByteBuffer());
        } catch (IOException | RuntimeException | Error failure) {
            arena.close();
            throw failure;
        }
    }

    ByteBuffer buffer() {
        return buffer;
    }

    /** Unmaps the file. Only once nothing reads {@link #buffer()}. */
    void close() {
        arena.close();
    }
}
