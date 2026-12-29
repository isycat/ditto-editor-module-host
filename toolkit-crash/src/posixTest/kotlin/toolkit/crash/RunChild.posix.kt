@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.crash

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import platform.posix.POLLIN
import platform.posix.SIGKILL
import platform.posix._IONBF
import platform.posix.fgets
import platform.posix.fileno
import platform.posix.kill
import platform.posix.pclose
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.popen
import platform.posix.setenv
import platform.posix.setvbuf
import platform.posix.unsetenv

/** This test program's own file. */
internal expect fun testProgram(): String

/**
 * Started by a shell, never by a fork here: the fork of a Kotlin program stands still for good at its next line where the
 * garbage collector had just asked its threads to wait, as the thread that would let it go on is not in the fork.
 */
internal actual fun runChild(mode: String, directory: String): Pair<Long, Int> = memScoped {
    setenv(CrashChild.CHILD, mode, 1)
    setenv(CrashChild.DIRECTORY, directory, 1)
    // The shell says the child's process id, then how it ended: its code, or 128 and its signal.
    val shell = popen("${quoted(testProgram())} '--ktest_filter=toolkit.crash.CrashChild.*' >&2 & echo $!; wait $!; echo $?", "r")
    unsetenv(CrashChild.CHILD)
    unsetenv(CrashChild.DIRECTORY)
    checkNotNull(shell) { "${testProgram()} did not start" }
    try {
        // Unbuffered: a second line read along with the first would leave nothing to wait for below.
        setvbuf(shell, null, _IONBF, 0u)
        val line = allocArray<ByteVar>(LINE)
        fun said() = checkNotNull(fgets(line, LINE, shell)) { "the child was lost" }.toKString().trim()
        val pid = said().toInt()
        // A child that hangs is killed and fails the test, naming its mode, rather than holding the run.
        val answer = alloc<pollfd>()
        answer.fd = fileno(shell)
        answer.events = POLLIN.toShort()
        if (poll(answer.ptr, 1u, CHILD_MILLIS) == 0) {
            describeHung(pid, directory)
            kill(pid, SIGKILL)
            said()
            error("the child running $mode did not end within ${CHILD_MILLIS / 1000} s")
        }
        pid.toLong() to said().toInt()
    } finally {
        pclose(shell)
    }
}

/** [text] as one word of a shell's command. */
private fun quoted(text: String) = "'" + text.replace("'", "'\\''") + "'"

private const val LINE = 64

/** The longest a crashing child may take to report and end, in milliseconds. */
private const val CHILD_MILLIS = 30_000

/** What a hung child was doing, for the failure's log: its threads' stacks where the system can sample them (macOS), and its report so far. */
private fun describeHung(pid: Int, directory: String) {
    val sampler = "/usr/bin/sample"
    if (platform.posix.access(sampler, platform.posix.X_OK) == 0) platform.posix.system("$sampler $pid 1")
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
