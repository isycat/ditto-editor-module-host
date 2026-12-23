package toolkit.files

/**
 * The files a program reads and writes, wherever they are: the computer's own on the desktop ([SystemFileStore] on the
 * JVM), the origin's private files in a browser. Every call may wait, as a browser's file calls all do.
 */
interface FileStore {
    /** The bytes of the file at [file]; a [FileProblem] where there is none or it can't be read. */
    suspend fun read(file: FilePath): ByteArray

    /**
     * Up to [length] bytes of the file at [file] from byte [from], fewer where it ends first: a part of a large file
     * (a zip's directory at its end) without reading the rest. A [FileProblem] as [read].
     */
    suspend fun read(file: FilePath, from: Long, length: Int): ByteArray = read(file).let { whole ->
        val start = from.coerceIn(0, whole.size.toLong()).toInt()
        whole.copyOfRange(start, minOf(whole.size, start + length))
    }

    /**
     * Writes [bytes] as the whole of [file], making its directories, so that a reader, or a crash, sees the old file or
     * the new one and nothing between. On a computer's disk it returns once the disk has the new file, so a power cut
     * after it loses nothing: a program says "saved" then.
     */
    suspend fun write(file: FilePath, bytes: ByteArray)

    /**
     * As [write], but not waiting for the disk to have it: quicker, for what a power cut may take without losing the
     * person's work (a crash copy written every so often, a cache).
     */
    suspend fun writeUnflushed(file: FilePath, bytes: ByteArray) = write(file, bytes)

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

    /**
     * When the file or directory at [path] last changed, in ms since 1970; null where nothing is there, or where the
     * store keeps no time for it (a browser's directories).
     */
    suspend fun modified(path: FilePath): Long?

    /** [path] as the system finally names it: absolute, every link followed; a [FileProblem] where nothing is there. */
    suspend fun realPath(path: FilePath): FilePath

    /**
     * A new, empty directory of the program's own among the system's temporary files, its name starting with [prefix]:
     * for work files a program then writes and moves into place ([move] replaces in one step).
     */
    suspend fun temporaryDirectory(prefix: String): FilePath

    /**
     * [file], made with its directories where it is not there yet, to be written at its end as a program runs (its
     * log). Unlike the other calls, this one and the [Appending]'s never wait: where the system writes without waiting
     * (the desktop's), each [Appending.append] is in the file as it returns, so a crash loses none of it; where every
     * file call waits (a browser's), the text is written in order as soon as the store can. A [FileProblem] where it
     * can't be opened.
     */
    fun appending(file: FilePath): Appending
}

/** This store, each [FileStore.write] to it one that does not wait for the disk ([FileStore.writeUnflushed]). */
fun FileStore.unflushed(): FileStore {
    val store = this
    return object : FileStore by store {
        override suspend fun write(file: FilePath, bytes: ByteArray) = store.writeUnflushed(file, bytes)
    }
}

/**
 * A file being written at its end ([FileStore.appending]). Calls come one at a time: whoever writes keeps its writers in
 * turn (a log holds its lock while it writes).
 */
interface Appending {
    /** Writes [text] at the file's end. A failure to write (the disk full, the file gone) ends the file, never the caller. */
    fun append(text: String)

    /** Lets the file go; appends after it do nothing. */
    fun close()
}

/** What a [FilePath] names in a [FileStore]. */
enum class FileKind { FILE, DIRECTORY }

/** A file or directory a [FileStore] lists: its [size] in bytes (0 for a directory) and when it last changed, in ms since 1970. */
data class FileEntry(val path: FilePath, val kind: FileKind, val size: Long, val modified: Long)

/**
 * A file that could not be read or written: [message] says which and why. On the JVM it is an IOException, so code that
 * catches the JVM's file failures catches it too, whichever API read the file.
 */
class FileProblem internal constructor(
    message: String,
    cause: Throwable?,
    /** Which of the usual reasons it is, for a program that says them in the person's language. */
    val reason: Reason,
    /** Why alone, in the system's words, without the file's name; null where there is no more than [message]. */
    val why: String?,
) : InputOutputProblem(message, cause) {
    constructor(message: String, cause: Throwable? = null) : this(message, cause, Reason.OTHER, null)

    enum class Reason {
        /** Nothing is there. */
        MISSING,

        /** The system does not let this person at it. */
        DENIED,
        OTHER,
    }
}

/** What fails reading or writing: java.io.IOException on the JVM, an exception of its own elsewhere. */
expect open class InputOutputProblem(message: String?, cause: Throwable?) : Exception
