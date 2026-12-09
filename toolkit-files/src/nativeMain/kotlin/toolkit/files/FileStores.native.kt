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

    /** [path] opened to be written at its end, each append handed to the system before it returns ([FileStore.appending]). */
    fun appending(path: String): Appending

    /** The environment variable [name], or null. */
    fun environment(name: String): String?

    /** The person's home directory, as the system names it: HOME on Linux and macOS, USERPROFILE on Windows. */
    fun userHome(): String?
}

/** The suffix of a file being written; it exists only until the write lands. */
internal const val SAVING = ".saving"
