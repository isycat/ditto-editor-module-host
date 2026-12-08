package toolkit.files

/**
 * The files a program reads and writes, wherever they are: the computer's own on the desktop ([SystemFileStore] on the
 * JVM), the origin's private files in a browser. Every call may wait, as a browser's file calls all do.
 */
interface FileStore {
    /** The bytes of the file at [file]; a [FileProblem] where there is none or it can't be read. */
    suspend fun read(file: FilePath): ByteArray

    /**
     * Writes [bytes] as the whole of [file], making its directories, so that a reader, or a crash, sees the old file or
     * the new one and nothing between.
     */
    suspend fun write(file: FilePath, bytes: ByteArray)

    /** What is at [path]: a file, a directory, or null for nothing. */
    suspend fun kind(path: FilePath): FileKind?

    /** The files and directories in [directory], in no order; a [FileProblem] where it is no directory. */
    suspend fun entries(directory: FilePath): List<FileEntry>

    /** Makes [directory] and those it is in, where they are not there yet. */
    suspend fun makeDirectories(directory: FilePath)

    /** Deletes the file, or empty directory, at [path]; nothing where there is none. */
    suspend fun delete(path: FilePath)

    /**
     * Moves the file or directory at [from] to [to] in one step, a file there replaced; a [FileProblem] where nothing is
     * at [from] (as when another program moved it first).
     */
    suspend fun move(from: FilePath, to: FilePath)

    /** The size of the file at [file], in bytes; null where there is no file. */
    suspend fun size(file: FilePath): Long?
}

/** What a [FilePath] names in a [FileStore]. */
enum class FileKind { FILE, DIRECTORY }

/** A file or directory a [FileStore] lists: its [size] in bytes (0 for a directory) and when it last changed, in ms since 1970. */
data class FileEntry(val path: FilePath, val kind: FileKind, val size: Long, val modified: Long)

/** A file that could not be read or written: [message] says which and why. */
class FileProblem(message: String, cause: Throwable? = null) : Exception(message, cause)
