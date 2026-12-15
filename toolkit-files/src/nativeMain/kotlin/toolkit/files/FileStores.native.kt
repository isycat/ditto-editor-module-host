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
    override suspend fun read(file: FilePath): ByteArray = withContext(on) { NativeFiles.read(file.text) }

    override suspend fun read(file: FilePath, from: Long, length: Int): ByteArray = withContext(on) { NativeFiles.read(file.text, from, length) }

    override suspend fun write(file: FilePath, bytes: ByteArray) = withContext(on) {
        file.parent?.let { NativeFiles.makeDirectories(it.text) }
        NativeFiles.writeWhole(file.text, bytes)
    }

    override suspend fun kind(path: FilePath): FileKind? = withContext(on) { NativeFiles.kind(path.text) }

    override suspend fun entries(directory: FilePath): List<FileEntry> = withContext(on) {
        NativeFiles.entries(directory.text).map { FileEntry(directory.resolve(it.name), it.kind, it.size, it.modified) }
    }

    override suspend fun makeDirectories(directory: FilePath) = withContext(on) { NativeFiles.makeDirectories(directory.text) }

    override suspend fun delete(path: FilePath) = withContext(on) { NativeFiles.delete(path.text) }

    override suspend fun move(from: FilePath, to: FilePath) = withContext(on) { NativeFiles.move(from.text, to.text) }

    override suspend fun size(file: FilePath): Long? = withContext(on) { NativeFiles.size(file.text) }

    override suspend fun modified(path: FilePath): Long? = withContext(on) { NativeFiles.modified(path.text) }

    override suspend fun realPath(path: FilePath): FilePath = withContext(on) { FilePath.of(NativeFiles.realPath(path.text)) }

    // Named as the system finally names it: Windows' temporary path may be 8.3 (RUNNER~1), macOS's /var is a link.
    override suspend fun temporaryDirectory(prefix: String): FilePath =
        withContext(on) { FilePath.of(NativeFiles.realPath(NativeFiles.temporaryDirectory(prefix))) }

    override fun appending(file: FilePath): Appending {
        file.parent?.let { NativeFiles.makeDirectories(it.text) }
        return NativeFiles.appending(file.text)
    }
}

/** A file or directory as the system lists it: its name in its directory, its kind, size in bytes and last change in ms since 1970. */
internal class NativeEntry(val name: String, val kind: FileKind, val size: Long, val modified: Long)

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

    /** Writes [bytes] to a sibling ending in [SAVING], then moves it over [path] in one step: a reader sees the old file or the new. */
    fun writeWhole(path: String, bytes: ByteArray)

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

    /** [path] absolute with every link followed, `/`-separated; [FileProblem] where nothing is there. */
    fun realPath(path: String): String

    /** A new empty directory among the system's temporary files, named [prefix] and a unique ending; its path. */
    fun temporaryDirectory(prefix: String): String

    /** [path] opened to be written at its end, each append handed to the system before it returns ([FileStore.appending]). */
    fun appending(path: String): Appending

    /** The environment variable [name], or null. */
    fun environment(name: String): String?

    /** The person's home directory, as the system names it: HOME on Linux and macOS, USERPROFILE on Windows. */
    fun userHome(): String?
}

/** The suffix of a file being written; it exists only until the write lands. */
internal const val SAVING = ".saving"
