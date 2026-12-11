@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.crash

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.toKString
import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.cstr
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.posix._exit
import platform.posix.execv
import platform.posix.fork
import platform.posix.setenv
import platform.posix.unsetenv
import platform.posix.SIGKILL
import platform.posix.WNOHANG
import platform.posix.kill
import platform.posix.usleep
import platform.posix.waitpid

/** This test program's own file. */
internal expect fun testProgram(): String

internal actual fun runChild(mode: String, directory: String): Pair<Long, Int> = memScoped {
    setenv(CrashChild.CHILD, mode, 1)
    setenv(CrashChild.DIRECTORY, directory, 1)
    try {
        val program = testProgram()
        val argv = allocArrayOf(program.cstr.ptr, "--ktest_filter=toolkit.crash.CrashChild.*".cstr.ptr, null)
        val pid = fork()
        if (pid == 0) {
            // The child: nothing but the program run in its place, with this process's environment.
            execv(program, argv)
            _exit(127)
        }
        check(pid > 0) { "$program did not start" }
        val status = alloc<IntVar>()
        // A child that hangs is killed and fails the test, naming its mode, rather than holding the run.
        var waited = 0
        while (true) {
            val ended = waitpid(pid, status.ptr, WNOHANG)
            check(ended >= 0) { "the child was lost" }
            if (ended == pid) break
            if (waited >= CHILD_MILLIS) {
                describeHung(pid, directory)
                kill(pid, SIGKILL)
                waitpid(pid, status.ptr, 0)
                error("the child running $mode did not end within ${CHILD_MILLIS / 1000} s")
            }
            usleep(10_000u)
            waited += 10
        }
        // The wait status as Linux and macOS both lay it out: an exit's code above a 0 signal, else the signal; never 0 for a signal.
        val signal = status.value and 0x7f
        val code = if (signal == 0) (status.value shr 8) and 0xff else 128 + signal
        pid.toLong() to code
    } finally {
        unsetenv(CrashChild.CHILD)
        unsetenv(CrashChild.DIRECTORY)
    }
}

/** The longest a crashing child may take to report and end, in milliseconds. */
private const val CHILD_MILLIS = 30_000

/** What a hung child was doing, for the failure's log: its threads' stacks where the system can sample them (macOS), and its report so far. */
private fun describeHung(pid: Int, directory: String) {
    val sampler = "/usr/bin/sample"
    if (platform.posix.access(sampler, platform.posix.X_OK) == 0) memScoped {
        val argv = allocArrayOf(sampler.cstr.ptr, pid.toString().cstr.ptr, "1".cstr.ptr, null)
        val child = fork()
        if (child == 0) {
            execv(sampler, argv)
            _exit(127)
        }
        if (child > 0) waitpid(child, null, 0)
    }
    val report = "$directory/running/$pid/report.txt"
    val file = platform.posix.fopen(report, "r") ?: return println("no $report")
    try {
        memScoped {
            val buffer = allocArray<ByteVar>(4096)
            println("$report so far:")
            while (platform.posix.fgets(buffer, 4096, file) != null) print(buffer.toKString())
        }
    } finally {
        platform.posix.fclose(file)
    }
}
