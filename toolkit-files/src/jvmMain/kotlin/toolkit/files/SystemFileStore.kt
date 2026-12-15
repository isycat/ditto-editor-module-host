package toolkit.files

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext
import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import kotlin.io.path.Path
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.readAttributes

/** [path] as the toolkit's [FilePath]. */
val Path.filePath: FilePath get() = FilePath.of(toAbsolutePath().normalize().invariantSeparatorsPathString)

/** The JVM's path to where [FilePath] is. */
val FilePath.path: Path get() = Path(text)

/**
 * The computer's own files, through java.nio, written whole with [AtomicFiles]. Calls wait while the work runs [on]
 * that context: Java's IO threads, or a host's own (its tests' runs at once).
 */
class SystemFileStore(private val on: CoroutineContext = Dispatchers.IO) : FileStore {
    override suspend fun read(file: FilePath): ByteArray = io(file) { Files.readAllBytes(file.path) }

    override suspend fun read(file: FilePath, from: Long, length: Int): ByteArray = io(file) {
        java.nio.channels.FileChannel.open(file.path, StandardOpenOption.READ).use { channel ->
            val buffer = java.nio.ByteBuffer.allocate(length)
            var at = from
            while (buffer.hasRemaining()) {
                val got = channel.read(buffer, at)
                if (got <= 0) break
                at += got
            }
            buffer.array().copyOf(buffer.position())
        }
    }

    override suspend fun write(file: FilePath, bytes: ByteArray) = io(file) { AtomicFiles.write(file.path, bytes) }

    override suspend fun kind(path: FilePath): FileKind? = io(path) {
        val file = path.path
        when {
            Files.isDirectory(file) -> FileKind.DIRECTORY
            Files.exists(file) -> FileKind.FILE
            else -> null
        }
    }

    override suspend fun entries(directory: FilePath): List<FileEntry> = io(directory) {
        Files.newDirectoryStream(directory.path).use { listing ->
            listing.mapNotNull { child ->
                val attributes = runCatching { child.readAttributes<BasicFileAttributes>() }.getOrNull() ?: return@mapNotNull null
                FileEntry(
                    directory.resolve(child.fileName.toString()),
                    if (attributes.isDirectory) FileKind.DIRECTORY else FileKind.FILE,
                    if (attributes.isDirectory) 0L else attributes.size(),
                    attributes.lastModifiedTime().toMillis(),
                )
            }
        }
    }

    override suspend fun makeDirectories(directory: FilePath) = io(directory) { Files.createDirectories(directory.path); Unit }

    override suspend fun delete(path: FilePath) = io(path) { Files.deleteIfExists(path.path); Unit }

    override suspend fun move(from: FilePath, to: FilePath) = io(from) {
        Files.move(from.path, to.path, java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        Unit
    }

    override suspend fun size(file: FilePath): Long? = io(file) { if (Files.isRegularFile(file.path)) Files.size(file.path) else null }

    override suspend fun modified(path: FilePath): Long? = io(path) {
        if (Files.exists(path.path)) Files.getLastModifiedTime(path.path).toMillis() else null
    }

    override suspend fun realPath(path: FilePath): FilePath = io(path) { path.path.toRealPath().filePath }

    override suspend fun temporaryDirectory(prefix: String): FilePath = io(FilePath.of(System.getProperty("java.io.tmpdir").orEmpty())) {
        Files.createTempDirectory(prefix).toRealPath().filePath
    }

    override fun appending(file: FilePath): Appending {
        val writer = try {
            file.parent?.let { Files.createDirectories(it.path) }
            Files.newBufferedWriter(file.path, Charsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
        } catch (failure: IOException) {
            throw FileProblem("$file can't be written: ${failure.message ?: failure::class.simpleName}", failure)
        }
        return object : Appending {
            private var out: java.io.Writer? = writer

            override fun append(text: String) {
                val to = out ?: return
                try {
                    to.write(text)
                    to.flush()
                } catch (failure: IOException) {
                    close()
                }
            }

            override fun close() {
                runCatching { out?.close() }
                out = null
            }
        }
    }

    private suspend fun <T> io(path: FilePath, work: () -> T): T = withContext(on) {
        try {
            work()
        } catch (missing: NoSuchFileException) {
            throw FileProblem("There is no $path", missing)
        } catch (failure: IOException) {
            throw FileProblem("$path can't be read or written: ${failure.message ?: failure::class.simpleName}", failure)
        }
    }
}
