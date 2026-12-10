@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.crash

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.cstr
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.posix._exit
import platform.posix.execve
import platform.posix.fork
import platform.posix.setenv
import platform.posix.unsetenv
import platform.posix.waitpid

/** This test program's own file. */
internal expect fun testProgram(): String

/** The C library's environment, which a child is given. */
internal expect fun environ(): kotlinx.cinterop.CPointer<CPointerVar<ByteVar>>?

internal actual fun runChild(mode: String, directory: String): Pair<Long, Int> = memScoped {
    setenv(CrashChild.CHILD, mode, 1)
    setenv(CrashChild.DIRECTORY, directory, 1)
    try {
        val program = testProgram()
        val argv = allocArrayOf(program.cstr.ptr, "--ktest_filter=toolkit.crash.CrashChild.*".cstr.ptr, null)
        val environment = environ()
        val pid = fork()
        if (pid == 0) {
            // The child: nothing but the program run in its place.
            execve(program, argv, environment)
            _exit(127)
        }
        check(pid > 0) { "$program did not start" }
        val status = alloc<IntVar>()
        check(waitpid(pid, status.ptr, 0) == pid) { "the child was lost" }
        // The wait status as Linux and macOS both lay it out: an exit's code above a 0 signal, else the signal; never 0 for a signal.
        val signal = status.value and 0x7f
        val code = if (signal == 0) (status.value shr 8) and 0xff else 128 + signal
        pid.toLong() to code
    } finally {
        unsetenv(CrashChild.CHILD)
        unsetenv(CrashChild.DIRECTORY)
    }
}
