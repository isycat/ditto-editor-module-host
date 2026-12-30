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
/** The computer's own files through java.nio, written whole with [AtomicFiles] ([Disk]). */
actual object Disk {
    actual fun read(file: FilePath): ByteArray = io(file) { Files.readAllBytes(file.path) }

    actual fun read(file: FilePath, from: Long, length: Int): ByteArray = io(file) {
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

    actual fun write(file: FilePath, bytes: ByteArray) = io(file) { AtomicFiles.write(file.path, bytes) }

    actual fun writeUnflushed(file: FilePath, bytes: ByteArray) = io(file) { AtomicFiles.write(file.path, bytes, flushed = false) }

    actual fun kind(path: FilePath): FileKind? = io(path) {
        val file = path.path
        when {
            Files.isDirectory(file) -> FileKind.DIRECTORY
            Files.exists(file) -> FileKind.FILE
            else -> null
        }
    }

    actual fun entries(directory: FilePath): List<FileEntry> = io(directory) {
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

    actual fun makeDirectories(directory: FilePath) = io(directory) { Files.createDirectories(directory.path); Unit }

    actual fun delete(path: FilePath) = io(path) { Files.deleteIfExists(path.path); Unit }

    actual fun move(from: FilePath, to: FilePath) = io(from) {
        Files.move(from.path, to.path, java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        Unit
    }

    actual fun size(file: FilePath): Long? = io(file) { if (Files.isRegularFile(file.path)) Files.size(file.path) else null }

    actual fun modified(path: FilePath): Long? = io(path) {
        if (Files.exists(path.path)) Files.getLastModifiedTime(path.path).toMillis() else null
    }

    actual fun setModified(path: FilePath, millis: Long) = io(path) {
        val time = java.nio.file.attribute.FileTime.fromMillis(millis)
        Files.getFileAttributeView(path.path, java.nio.file.attribute.BasicFileAttributeView::class.java).setTimes(time, time, null)
        Unit
    }

    actual fun realPath(path: FilePath): FilePath = io(path) { path.path.toRealPath().filePath }

    actual fun temporaryDirectory(prefix: String): FilePath = io(FilePath.of(System.getProperty("java.io.tmpdir").orEmpty())) {
        Files.createTempDirectory(Install.temporary(), prefix).toRealPath().filePath
    }

    actual fun stat(path: FilePath): FileStat? = try {
        statOf(path, Files.readAttributes(path.path, BasicFileAttributes::class.java, java.nio.file.LinkOption.NOFOLLOW_LINKS))
    } catch (_: NoSuchFileException) {
        null
    } catch (failure: IOException) {
        throw FileProblem("$path can't be read: ${failure.message ?: failure::class.simpleName}", failure)
    }

    /**
     * By a walk one level deep, which hands each entry over with the attributes the listing itself came with where the
     * system's listing carries them (Windows): reading them again entry by entry is a call to the system for every file.
     * A walk does not go into a link, so a directory reached by one is listed entry by entry.
     */
    actual fun list(directory: FilePath): List<FileStat> = io(directory) {
        val start = directory.path
        val entries = ArrayList<FileStat>()
        var link = false
        Files.walkFileTree(start, emptySet(), 1, object : java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
            override fun visitFile(file: java.nio.file.Path, attributes: BasicFileAttributes): java.nio.file.FileVisitResult {
                if (file == start) {
                    if (!attributes.isSymbolicLink) throw java.nio.file.NotDirectoryException(start.toString())
                    link = true
                    return java.nio.file.FileVisitResult.TERMINATE
                }
                entries += statOf(directory.resolve(file.fileName.toString()), attributes)
                return java.nio.file.FileVisitResult.CONTINUE
            }

            // Only an entry gone since it was listed is left out: one that cannot be read fails the call, as the directory does.
            override fun visitFileFailed(file: java.nio.file.Path, problem: IOException): java.nio.file.FileVisitResult {
                if (file == start || problem !is NoSuchFileException) throw problem
                return java.nio.file.FileVisitResult.CONTINUE
            }
        })
        if (link) listedEach(directory) else entries
    }

    private fun listedEach(directory: FilePath): List<FileStat> = Files.newDirectoryStream(directory.path).use { listing ->
        listing.mapNotNull { child ->
            val attributes = try {
                Files.readAttributes(child, BasicFileAttributes::class.java, java.nio.file.LinkOption.NOFOLLOW_LINKS)
            } catch (_: NoSuchFileException) {
                return@mapNotNull null
            }
            statOf(directory.resolve(child.fileName.toString()), attributes)
        }
    }

    actual fun browse(directory: FilePath): List<BrowsedFile> = io(directory) {
        Files.newDirectoryStream(directory.path).use { listing ->
            listing.map { child ->
                val attributes = runCatching { child.readAttributes<BasicFileAttributes>() }.getOrNull()
                    ?: runCatching { child.readAttributes<BasicFileAttributes>(java.nio.file.LinkOption.NOFOLLOW_LINKS) }.getOrNull()
                val name = child.fileName.toString()
                BrowsedFile(
                    directory.resolve(name),
                    attributes?.isDirectory == true,
                    if (attributes?.isDirectory == false) attributes.size() else -1L,
                    attributes?.lastModifiedTime()?.toMillis() ?: 0L,
                    name.startsWith(".") || runCatching { Files.isHidden(child) }.getOrDefault(false),
                )
            }
        }
    }

    actual fun roots(): List<FilePath> = java.nio.file.FileSystems.getDefault().rootDirectories.map { it.filePath }

    actual fun absolute(path: FilePath): FilePath = if (path.isAbsolute) path else Path("").toAbsolutePath().filePath.resolve(path)

    actual fun sameFile(a: FilePath, b: FilePath): Boolean = io(a) { Files.isSameFile(a.path, b.path) }

    private fun statOf(path: FilePath, attributes: BasicFileAttributes) = FileStat(
        path,
        when {
            attributes.isRegularFile -> FileKind.FILE
            attributes.isDirectory -> FileKind.DIRECTORY
            else -> null
        },
        if (attributes.isRegularFile) attributes.size() else 0L,
        attributes.lastModifiedTime().to(java.util.concurrent.TimeUnit.NANOSECONDS),
    )

    actual fun sha256(file: FilePath): String = io(file) {
        val sha = Sha256()
        Files.newInputStream(file.path).use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                sha.update(buffer, 0, count)
            }
        }
        hexOf(sha.digest())
    }

    actual fun copy(from: FilePath, to: FilePath) {
        val target = to.path
        val temporary = io(to) {
            target.parent?.let { Files.createDirectories(it) }
            AtomicFiles.ownBeside(target)
        }
        io(from) {
            try {
                Files.copy(from.path, temporary, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            } catch (failure: java.io.IOException) {
                Files.deleteIfExists(temporary)
                throw failure
            }
        }
        // Deletes the temporary where it fails.
        io(to) { AtomicFiles.replace(temporary, target) }
    }

    private fun <T> io(path: FilePath, work: () -> T): T = try {
        work()
    } catch (missing: NoSuchFileException) {
        throw FileProblem("There is no $path", missing, FileProblem.Reason.MISSING, null)
    } catch (failure: java.nio.file.AccessDeniedException) {
        throw FileProblem("$path can't be read or written: ${failure.reason ?: "access is denied"}", failure, FileProblem.Reason.DENIED, failure.reason)
    } catch (failure: IOException) {
        val why = (if (failure is java.nio.file.FileSystemException) failure.reason else failure.message) ?: failure::class.simpleName
        // A failure of the file written beside [path] names that one, which the person never saw: the reason alone is said.
        val beside = failure is java.nio.file.FileSystemException && failure.file.orEmpty().endsWith(SAVING)
        val said = if (beside) why else failure.message ?: failure::class.simpleName
        throw FileProblem("$path can't be read or written: $said", failure, FileProblem.Reason.OTHER, why)
    }
}

/**
 * The computer's own files, through java.nio, written whole with [AtomicFiles]: [Disk]'s calls, waited for while they run [on]
 * that context: Java's IO threads, or a host's own (its tests' runs at once).
 */
class SystemFileStore(private val on: CoroutineContext = Dispatchers.IO) : FileStore {
    override suspend fun read(file: FilePath): ByteArray = withContext(on) { Disk.read(file) }

    override suspend fun read(file: FilePath, from: Long, length: Int): ByteArray = withContext(on) { Disk.read(file, from, length) }

    override suspend fun write(file: FilePath, bytes: ByteArray) = withContext(on) { Disk.write(file, bytes) }

    override suspend fun writeUnflushed(file: FilePath, bytes: ByteArray) = withContext(on) { Disk.writeUnflushed(file, bytes) }

    override suspend fun kind(path: FilePath): FileKind? = withContext(on) { Disk.kind(path) }

    override suspend fun entries(directory: FilePath): List<FileEntry> = withContext(on) { Disk.entries(directory) }

    override suspend fun makeDirectories(directory: FilePath) = withContext(on) { Disk.makeDirectories(directory) }

    override suspend fun delete(path: FilePath) = withContext(on) { Disk.delete(path) }

    override suspend fun move(from: FilePath, to: FilePath) = withContext(on) { Disk.move(from, to) }

    override suspend fun size(file: FilePath): Long? = withContext(on) { Disk.size(file) }

    override suspend fun modified(path: FilePath): Long? = withContext(on) { Disk.modified(path) }

    override suspend fun realPath(path: FilePath): FilePath = withContext(on) { Disk.realPath(path) }

    override suspend fun temporaryDirectory(prefix: String): FilePath = withContext(on) { Disk.temporaryDirectory(prefix) }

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
