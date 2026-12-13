@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlin.concurrent.AtomicInt
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.interpretCPointer
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.refTo
import platform.posix.EINTR
import platform.posix.FD_CLOEXEC
import platform.posix.F_SETFD
import platform.posix.SIGPIPE
import platform.posix.SIG_IGN
import platform.posix.X_OK
import platform.posix.access
import platform.posix.errno
import platform.posix.fcntl
import platform.posix.pipe
import platform.posix.signal
import toolkit.files.FilePath

/** Linux and macOS: posix_spawn with three pipes ([spawnPiped], each system's own). */
actual class ChildProcess private constructor(private val process: Spawned, private var input: Int, private var output: Int, private var errors: Int) {
    actual val id: Long get() = process.id

    actual fun write(bytes: ByteArray, length: Int): Boolean {
        if (input < 0) return false
        var done = 0
        while (done < length) {
            val wrote = platform.posix.write(input, bytes.refTo(done), (length - done).convert()).toInt()
            if (wrote < 0) {
                if (errno == EINTR) continue
                return false
            }
            done += wrote
        }
        return true
    }

    actual fun closeInput() {
        if (input >= 0) platform.posix.close(input)
        input = -1
    }

    actual fun read(buffer: ByteArray): Int = readFrom(output, buffer)

    actual fun readErrors(buffer: ByteArray): Int = readFrom(errors, buffer)

    private fun readFrom(fd: Int, buffer: ByteArray): Int {
        if (fd < 0 || buffer.isEmpty()) return -1
        while (true) {
            val read = platform.posix.read(fd, buffer.refTo(0), buffer.size.convert()).toInt()
            if (read < 0 && errno == EINTR) continue
            return if (read <= 0) -1 else read
        }
    }

    actual fun waitFor(): Int = process.waitFor()

    actual val exitCode: Int? get() = process.exitCode

    actual fun end() {
        process.end()
    }

    actual fun close() {
        closeInput()
        if (output >= 0) platform.posix.close(output)
        if (errors >= 0) platform.posix.close(errors)
        output = -1
        errors = -1
    }

    actual companion object {
        private val pipeSignalIgnored = AtomicInt(0)

        actual fun start(command: List<String>, directory: FilePath?, environment: Map<String, String>): ChildProcess? {
            if (command.isEmpty()) return null
            // A write to a child that has ended raises SIGPIPE, whose default ends this program: a write answers false instead.
            if (pipeSignalIgnored.compareAndSet(0, 1)) signal(SIGPIPE, SIG_IGN)
            val words = if (directory == null) command
                // The oldest Linux this runs on has no posix_spawn_file_actions_addchdir_np: the shell changes directory and
                // then becomes the program, its arguments passed as the shell's own, never parsed by it.
                else listOf("/bin/sh", "-c", "cd \"\$0\" && exec \"\$@\"", directory.text) + command
            val variables = mergedEnvironment(environment)
            // Found before anything starts: macOS starts it through env, and a directory through the shell, which would
            // start and then answer 127 for a program that is not there.
            if (!runnable(command[0], variables, directory)) return null
            return memScoped {
                val fds = allocArray<IntVar>(6)
                for (i in 0 until 3) {
                    if (pipe(interpretCPointer<IntVar>(fds.rawValue + i * 2L * sizeOf<IntVar>())) != 0) {
                        for (j in 0 until i * 2) platform.posix.close(fds[j])
                        return null
                    }
                }
                // This program's ends stay out of every child it starts; the child's ends become its 0, 1 and 2.
                for (i in 0 until 6) fcntl(fds[i], F_SETFD, FD_CLOEXEC)
                val process = spawnPiped(words, variables, fds[0], fds[3], fds[5])
                platform.posix.close(fds[0])
                platform.posix.close(fds[3])
                platform.posix.close(fds[5])
                if (process == null) {
                    platform.posix.close(fds[1]); platform.posix.close(fds[2]); platform.posix.close(fds[4])
                    null
                } else ChildProcess(process, fds[1], fds[2], fds[4])
            }
        }
    }
}

/** Whether [program] is a file that may run: as named where it has a `/`, else in a directory of [environment]'s PATH. */
private fun runnable(program: String, environment: List<String>, directory: FilePath?): Boolean {
    if ('/' in program) return access(if (program.startsWith("/") || directory == null) program else "${directory.text}/$program", X_OK) == 0
    val path = environment.lastOrNull { it.startsWith("PATH=") }?.substringAfter('=') ?: "/usr/bin:/bin"
    return path.split(':').any { dir -> access("${dir.ifEmpty { "." }}/$program", X_OK) == 0 }
}

/** This program's environment, `NAME=value` each, with [over] set over it. */
private fun mergedEnvironment(over: Map<String, String>): List<String> {
    val own = ownEnvironment().filter { line -> line.substringBefore('=') !in over }
    return own + over.map { (name, value) -> "$name=$value" }
}

/** This program's environment, `NAME=value` each. */
internal expect fun ownEnvironment(): List<String>

/** A started process: its id, its end, and ending it. */
internal interface Spawned {
    val id: Long

    /** Waits for it to end: its exit code (128 and the signal's number where a signal ended it). */
    fun waitFor(): Int

    /** Its exit code once it has ended; null while it runs. */
    val exitCode: Int?

    fun end()
}

/**
 * Starts [command] (its program found on the PATH) with [environment], [input], [output] and [errors] as its 0, 1 and
 * 2; null where it could not start.
 */
internal expect fun spawnPiped(command: List<String>, environment: List<String>, input: Int, output: Int, errors: Int): Spawned?
