package toolkit.shell

import kotlin.concurrent.AtomicInt

/**
 * How a native program ends its process in order, once its work is saved and its windows are closed: [now], in place of
 * `exitProcess`.
 *
 * On Linux and macOS a process that exits first has its libraries clean up, a graphics driver among them, while its other
 * threads run on. A thread that draws meanwhile crashes the program at its very end. The program's own drawing has
 * stopped by then; that of a JVM inside it (the module bridge's: a plugin's Java editor) has not, and nothing stops all
 * of a JVM's threads in a time that is known. So where such threads run ([threadsRunOn]) the process ends without that
 * clean-up, which the system does as well: at once, whatever those threads do.
 */
object ProgramEnd {
    private val runOn = AtomicInt(0)

    /** Says that threads the program can't stop run in it until it ends, and may draw: a JVM inside it. The module bridge says so of the one it starts. */
    fun threadsRunOn() {
        runOn.value = 1
    }

    /**
     * Ends the process with [status]: the processes it started stopped ([OwnProcesses]) and its output written. Where
     * threads run on ([threadsRunOn]), what was registered with `atexit` is left out on Linux and macOS.
     */
    fun now(status: Int = 0): Nothing = if (runOn.value == 0) kotlin.system.exitProcess(status) else endAmongThreads(status)
}

/** Ends the process while threads that can't be stopped run in it, and may draw. */
internal expect fun endAmongThreads(status: Int): Nothing
