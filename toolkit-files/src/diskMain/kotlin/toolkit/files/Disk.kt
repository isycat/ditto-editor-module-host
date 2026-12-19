package toolkit.files

/**
 * The computer's own files, each call waiting for the system: for work already off the interface's thread that reads and
 * writes many files in turn, as a project's asset index or a cook does, the same on the JVM and natively. [systemFiles]
 * makes the same calls from a coroutine, on the IO threads. Paths are [FilePath]s; each call throws [FileProblem] saying
 * which file and why. A browser has no disk: a page reads through [FileStore] alone.
 */
expect object Disk {
    fun read(file: FilePath): ByteArray

    /** Up to [length] bytes of [file] from byte [from], fewer where it ends first. */
    fun read(file: FilePath, from: Long, length: Int): ByteArray

    /** Writes [bytes] to [file] whole: beside it first, then moved over it in one step, its directories made on the way. */
    fun write(file: FilePath, bytes: ByteArray)

    fun kind(path: FilePath): FileKind?

    /** What [directory] holds, each with its kind, size and last change; an entry the system cannot read is left out. */
    fun entries(directory: FilePath): List<FileEntry>

    fun makeDirectories(directory: FilePath)

    /** Deletes the file, or empty directory, at [path]; nothing where there is none. */
    fun delete(path: FilePath)

    /** Moves the file or directory at [from] to [to] in one step, a file there replaced. */
    fun move(from: FilePath, to: FilePath)

    /** The size of the file at [file], in bytes; null where there is no file. */
    fun size(file: FilePath): Long?

    /** When [path] last changed, in ms since 1970; null where nothing is there. */
    fun modified(path: FilePath): Long?

    /** [path] absolute with every link followed. */
    fun realPath(path: FilePath): FilePath

    /** The SHA-256 of the file at [file], as lowercase hex, read in pieces. */
    fun sha256(file: FilePath): String
}
