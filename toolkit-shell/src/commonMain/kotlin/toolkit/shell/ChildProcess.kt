package toolkit.shell

import toolkit.files.FilePath

/**
 * A program this one starts and talks to through its standard input, output and errors, as bytes: a language server, a
 * build tool. Its reads and writes block, so each runs on a thread of its own (an IO dispatcher's). It ends with this
 * program however this one ends ([OwnProcesses]). One implementation per system: the JVM's Process, posix_spawn on
 * Linux, NSTask on macOS, CreateProcessW on Windows.
 */
expect class ChildProcess {
    /** Its process id. */
    val id: Long

    /** Writes [length] bytes of [bytes] to its input; false where it no longer reads it. */
    fun write(bytes: ByteArray, length: Int = bytes.size): Boolean

    /** Closes its input: it reads its end. */
    fun closeInput()

    /** Reads what it wrote to its output into [buffer]: how many bytes, or -1 at its end. */
    fun read(buffer: ByteArray): Int

    /** Reads what it wrote to its errors into [buffer]: how many bytes, or -1 at its end. */
    fun readErrors(buffer: ByteArray): Int

    /** Waits for it to end: its exit code (128 and the signal's number where a signal ended it). */
    fun waitFor(): Int

    /** Its exit code once it has ended; null while it runs. */
    val exitCode: Int?

    /** Ends it at once. */
    fun end()

    /** Lets go of what this program holds of it, once it has ended and its output and errors are read. */
    fun close()

    companion object {
        /**
         * Starts [command], its program found on the PATH, in [directory] (this program's where null), with this
         * program's environment and [environment] over it; null where it could not start.
         */
        fun start(command: List<String>, directory: FilePath? = null, environment: Map<String, String> = emptyMap()): ChildProcess?
    }
}
