package toolkit.files

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

actual val systemFiles: FileStore = NativeFileStore()

actual val FilePath.shown: String get() = NativeFiles.shown(text)

actual val shownSeparator: String get() = NativeFiles.separator

/**
 * The computer's own files in a native program, through the system's C library, each written whole beside and moved
 * over the old in one step ([NativeFiles.writeWhole]). Calls wait while the work runs [on] that context: the IO
 * threads, or a host's own (its tests' runs at once).
 */
class NativeFileStore(private val on: CoroutineContext = Dispatchers.IO) : FileStore {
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

    // Named as the system finally names it: Windows' temporary path may be 8.3 (RUNNER~1), macOS's /var is a link.
    override suspend fun temporaryDirectory(prefix: String): FilePath =
        withContext(on) { Disk.temporaryDirectory(prefix) }

    override fun appending(file: FilePath): Appending {
        file.parent?.let { NativeFiles.makeDirectories(it.text) }
        return NativeFiles.appending(file.text)
    }
}

/** The computer's own files through the system's C library ([NativeFiles]), each written whole beside and moved over the old. */
actual object Disk {
    actual fun read(file: FilePath): ByteArray = NativeFiles.read(file.text)

    actual fun read(file: FilePath, from: Long, length: Int): ByteArray = NativeFiles.read(file.text, from, length)

    actual fun write(file: FilePath, bytes: ByteArray) {
        file.parent?.let { NativeFiles.makeDirectories(it.text) }
        NativeFiles.writeWhole(file.text, bytes, flushed = true)
    }

    actual fun writeUnflushed(file: FilePath, bytes: ByteArray) {
        file.parent?.let { NativeFiles.makeDirectories(it.text) }
        NativeFiles.writeWhole(file.text, bytes, flushed = false)
    }

    actual fun kind(path: FilePath): FileKind? = NativeFiles.kind(path.text)

    actual fun entries(directory: FilePath): List<FileEntry> =
        NativeFiles.entries(directory.text).map { FileEntry(directory.resolve(it.name), it.kind, it.size, it.modified) }

    actual fun makeDirectories(directory: FilePath) = NativeFiles.makeDirectories(directory.text)

    actual fun delete(path: FilePath) = NativeFiles.delete(path.text)

    actual fun move(from: FilePath, to: FilePath) = NativeFiles.move(from.text, to.text)

    actual fun size(file: FilePath): Long? = NativeFiles.size(file.text)

    actual fun modified(path: FilePath): Long? = NativeFiles.modified(path.text)

    actual fun setModified(path: FilePath, millis: Long) = NativeFiles.setModified(path.text, millis)

    actual fun realPath(path: FilePath): FilePath = FilePath.of(NativeFiles.realPath(path.text))

    actual fun temporaryDirectory(prefix: String): FilePath = FilePath.of(NativeFiles.realPath(NativeFiles.temporaryDirectory(prefix)))

    actual fun stat(path: FilePath): FileStat? = NativeFiles.stat(path.text)?.let { FileStat(path, it.kind, it.size, it.modifiedNanos) }

    actual fun list(directory: FilePath): List<FileStat> =
        NativeFiles.listed(directory.text).map { (name, stat) -> FileStat(directory.resolve(name), stat.kind, stat.size, stat.modifiedNanos) }

    actual fun browse(directory: FilePath): List<BrowsedFile> =
        NativeFiles.browsed(directory.text).map { BrowsedFile(directory.resolve(it.name), it.isDirectory, it.size, it.modified, it.hidden) }

    actual fun roots(): List<FilePath> = NativeFiles.roots().map(FilePath::of)

    actual fun absolute(path: FilePath): FilePath = if (path.isAbsolute) path else FilePath.of(NativeFiles.workingDirectory()).resolve(path)

    actual fun sameFile(a: FilePath, b: FilePath): Boolean = NativeFiles.sameFile(a.text, b.text)

    actual fun sha256(file: FilePath): String {
        val sha = Sha256()
        var at = 0L
        while (true) {
            val piece = NativeFiles.read(file.text, at, PIECE)
            sha.update(piece)
            at += piece.size
            if (piece.size < PIECE) break
        }
        return hexOf(sha.digest())
    }

    actual fun copy(from: FilePath, to: FilePath) {
        to.parent?.let { NativeFiles.makeDirectories(it.text) }
        NativeFiles.copy(from.text, to.text)
    }

    private const val PIECE = 1 shl 16
}

/** What [NativeFiles.stat] says of a file: its kind (null for a link or other), size in bytes and last change in ns since 1970. */
internal class NativeStat(val kind: FileKind?, val size: Long, val modifiedNanos: Long)

/** A file or directory as the system lists it: its name in its directory, its kind, size in bytes and last change in ms since 1970. */
internal class NativeEntry(val name: String, val kind: FileKind, val size: Long, val modified: Long)

/** An entry of a directory as [Disk.browse] gives it, by its name there. */
internal class NativeBrowsed(val name: String, val isDirectory: Boolean, val size: Long, val modified: Long, val hidden: Boolean)

/**
 * The system's own file calls, one implementation per system family: POSIX's on macOS and Linux, Windows' wide-character
 * ones on Windows. Paths are [FilePath] texts, `/`-separated; each throws [FileProblem] saying which file and why.
 */
internal expect object NativeFiles {
    /** What the system's paths are shown with between names. */
    val separator: String

    /** [path] as the person reads it on this system. */
    fun shown(path: String): String

    fun read(path: String): ByteArray

    /** Up to [length] bytes of [path] from byte [from], fewer where it ends first. */
    fun read(path: String, from: Long, length: Int): ByteArray

    /**
     * Writes [bytes] to a sibling ending in [SAVING], then moves it over [path] in one step: a reader sees the old file
     * or the new. Where [flushed], returns once the disk has it ([WholeSteps]).
     */
    fun writeWhole(path: String, bytes: ByteArray, flushed: Boolean)

    fun kind(path: String): FileKind?

    fun entries(directory: String): List<NativeEntry>

    fun makeDirectories(path: String)

    /** Deletes the file, or empty directory, at [path]; nothing where there is none. */
    fun delete(path: String)

    /** Moves the file or directory at [from] to [to] in one step, a file there replaced ([FileStore.move]). */
    fun move(from: String, to: String)

    /** The size of the file at [path], in bytes; null where there is no file. */
    fun size(path: String): Long?

    /** When [path] last changed, in ms since 1970; null where nothing is there. */
    fun modified(path: String): Long?

    /** Sets when [path] last changed, and was last read, to [millis], ms since 1970. */
    fun setModified(path: String, millis: Long)

    /** [path] absolute with every link followed, `/`-separated; [FileProblem] where nothing is there. */
    fun realPath(path: String): String

    /** A new empty directory among the system's temporary files, named [prefix] and a unique ending; its path. */
    fun temporaryDirectory(prefix: String): String

    /** [path] opened to be written at its end, each append handed to the system before it returns ([FileStore.appending]). */
    fun appending(path: String): Appending

    /** [path] as the system records it, a link not followed; null where nothing is there ([Disk.stat]). */
    fun stat(path: String): NativeStat?

    /** What [directory] holds, by name, each as [stat] says it; one gone while listed left out. */
    fun listed(directory: String): List<Pair<String, NativeStat>>

    /** What [directory] holds as a person browsing it sees it ([Disk.browse]). */
    fun browsed(directory: String): List<NativeBrowsed>

    /** The roots the system's paths start from ([Disk.roots]). */
    fun roots(): List<String>

    /** The directory the program runs in. */
    fun workingDirectory(): String

    /** Copies [from] into a sibling of [to] ending in [SAVING], then moves it over [to] in one step ([Disk.copy]). */
    fun copy(from: String, to: String)

    /** Whether [a] and [b] are one file, links followed ([Disk.sameFile]); [FileProblem] where either is not there. */
    fun sameFile(a: String, b: String): Boolean

    /** The environment variable [name], or null. */
    fun environment(name: String): String?

    /** The person's home directory, as the system names it: HOME on Linux and macOS, USERPROFILE on Windows. */
    fun userHome(): String?
}
