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

    /**
     * Writes [bytes] to [file] whole: beside it first, then moved over it in one step, its directories made on the way.
     * Returns once the disk has it, so a power cut after it loses nothing.
     */
    fun write(file: FilePath, bytes: ByteArray)

    /** As [write], but not waiting for the disk to have it: for the many files of a cook or a cache, made again if lost. */
    fun writeUnflushed(file: FilePath, bytes: ByteArray)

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

    /** Sets when [path] last changed, and was last read, to [millis], ms since 1970, as a cache marks what it read lately. */
    fun setModified(path: FilePath, millis: Long)

    /** [path] absolute with every link followed. */
    fun realPath(path: FilePath): FilePath

    /** A new empty directory among the system's temporary files (on Windows the program's own, once it has named its product), its name starting [prefix], as a real path. */
    fun temporaryDirectory(prefix: String): FilePath

    /** What is at [path] as the system records it, a link not followed; null where nothing is there. */
    fun stat(path: FilePath): FileStat?

    /** What [directory] holds, each as [stat] says it; an entry gone while listed is left out. */
    fun list(directory: FilePath): List<FileStat>

    /**
     * What [directory] holds as a person browsing it sees it: a link as what it leads to, and an entry the system will
     * not say more of (another person's, one on a share gone away) by its name alone, where [list] fails or leaves it out.
     */
    fun browse(directory: FilePath): List<BrowsedFile>

    /** Where the computer's files start: `/`, or on Windows each drive there is, as `C:/`. */
    fun roots(): List<FilePath>

    /** [path] itself where it is absolute, else read from the directory the program runs in. */
    fun absolute(path: FilePath): FilePath

    /** Whether [a] and [b] are one file, links followed: one under two spellings on a system that ignores case. */
    fun sameFile(a: FilePath, b: FilePath): Boolean

    /** The SHA-256 of the file at [file], as lowercase hex, read in pieces. */
    fun sha256(file: FilePath): String

    /**
     * Copies the file at [from] to [to] in pieces, into a sibling of [to] ending in [SAVING] first, then moved over it in
     * one step, its directories made on the way: a reader of [to] sees the old file or the whole copy.
     */
    fun copy(from: FilePath, to: FilePath)
}

/** The suffix of a file [Disk] is writing beside the one it replaces; it exists only until the write lands. */
const val SAVING = ".saving"

/**
 * A file or directory as a person browsing its directory sees it ([Disk.browse]): its [size] in bytes, -1 for a directory
 * or where the system does not say; when it last changed, in ms since 1970, 0 where it does not say; and whether the
 * system's file manager leaves it out unless asked ([hidden]).
 */
class BrowsedFile(val path: FilePath, val isDirectory: Boolean, val size: Long, val modified: Long, val hidden: Boolean) {
    override fun toString() = "$path (${if (isDirectory) "directory" else "$size bytes"}, modified $modified ms${if (hidden) ", hidden" else ""})"
}

/**
 * A file or directory as the system records it ([Disk.stat]): [kind] null for a link, which is not followed, or anything
 * else that is neither; its [size] in bytes (0 for a directory) and its last change in ns since 1970, as finely as the
 * system keeps it (Windows: 100 ns).
 */
class FileStat(val path: FilePath, val kind: FileKind?, val size: Long, val modifiedNanos: Long) {
    override fun equals(other: Any?) = other is FileStat && other.path == path && other.kind == kind && other.size == size && other.modifiedNanos == modifiedNanos
    override fun hashCode() = path.hashCode() * 31 + modifiedNanos.hashCode()
    override fun toString() = "$path ($kind, $size bytes, modified $modifiedNanos ns)"
}
