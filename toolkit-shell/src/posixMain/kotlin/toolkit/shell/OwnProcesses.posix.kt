@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlin.concurrent.AtomicInt
import kotlin.concurrent.AtomicReference
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.refTo
import kotlinx.cinterop.staticCFunction
import platform.posix.FD_CLOEXEC
import platform.posix.F_SETFD
import platform.posix.SIGKILL
import platform.posix.X_OK
import platform.posix.access
import platform.posix.atexit
import platform.posix.close
import platform.posix.fcntl
import platform.posix.getpid
import platform.posix.kill
import platform.posix.pipe
import platform.posix.write
import toolkit.files.programDirectory

/**
 * Linux and macOS: toolkit-keeper beside the program (toolkit-single-native's keeper_posix.c) ends what the program
 * started once it has ended, a kill included; as it exits, the program stops them itself too, the latest first. What it
 * started for the person ([apart]) runs on.
 */
actual object OwnProcesses {
    private val contained = AtomicInt(0)
    private val persons = AtomicReference<Set<Int>>(emptySet())
    // The keeper's id and the pipe it hears on: 0 and -1 where it did not start.
    private val keeper = AtomicInt(0)
    private val toKeeper = AtomicInt(-1)

    actual fun contain() {
        if (!contained.compareAndSet(0, 1)) return
        startKeeper()
        atexit(staticCFunction(::stopAll))
    }

    /** [pid], started for the person ([Outside]), and what it starts, are theirs: they outlive the program. */
    internal fun apart(pid: Int) {
        while (true) {
            val now = persons.value
            if (persons.compareAndSet(now, now + pid)) break
        }
        val pipe = toKeeper.value
        // A line this short is written whole; the keeper reads until the program ends, so the pipe is open.
        if (pipe >= 0 && kill(keeper.value, 0) == 0) {
            val line = "apart $pid\n".encodeToByteArray()
            write(pipe, line.refTo(0), line.size.toULong())
        }
    }

    /** What [stopAll] leaves running: the processes started for the person, and the keeper. */
    internal fun spared(): Set<Int> = persons.value + keeper.value

    private fun startKeeper() {
        val program = programDirectory()?.resolve("toolkit-keeper")?.text ?: return
        if (access(program, X_OK) != 0) return
        memScoped {
            val ends = allocArray<IntVar>(2)
            if (pipe(ends) != 0) return
            // Neither end is inherited by what the program starts: the keeper hears the pipe close as the program ends.
            fcntl(ends[0], F_SETFD, FD_CLOEXEC)
            fcntl(ends[1], F_SETFD, FD_CLOEXEC)
            val started = spawnWithInput(listOf(program, getpid().toString()), ends[0])
            close(ends[0])
            if (started <= 0) {
                close(ends[1])
                return
            }
            keeper.value = started
            toKeeper.value = ends[1]
        }
    }
}

/** Stops every process the program started, and what they started, deepest first: not the person's, nor the keeper. */
private fun stopAll() {
    val spared = OwnProcesses.spared()
    val own = ArrayList<Int>()
    fun gather(id: Int) {
        for (child in childrenOf(id)) {
            if (child in spared) continue
            own += child
            gather(child)
        }
    }
    gather(getpid())
    for (id in own.asReversed()) kill(id, SIGKILL)
}

/** The processes [id] started that still run (its children), as the system lists them. */
internal expect fun childrenOf(id: Int): List<Int>

/** Starts [command] with [input] as its standard input, its output to wherever this program's goes: its id, or 0. */
internal expect fun spawnWithInput(command: List<String>, input: Int): Int
