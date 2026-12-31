@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlin.concurrent.AtomicInt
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
import platform.posix.getpgrp
import platform.posix.getpid
import platform.posix.isatty
import platform.posix.kill
import platform.posix.pipe
import platform.posix.setenv
import platform.posix.setpgid
import platform.posix.tcgetpgrp
import platform.posix.write
import toolkit.files.programDirectory

/**
 * Linux and macOS: the program leads a process group of its own (not where a terminal runs it in its foreground), which
 * what it starts is in, and toolkit-keeper beside the program (toolkit-single-native's keeper_posix.c) ends that group,
 * and what it saw the program start, once the program has ended, a kill included. As it exits, the program stops them
 * itself too, the latest first. What it starts for the person, the keeper starts ([startForPerson]): for a JVM inside the
 * program too, which finds the keeper by [KEEPER].
 */
actual object OwnProcesses {
    private val contained = AtomicInt(0)
    // The keeper's id and the pipe it hears on: 0 and -1 where it did not start.
    private val keeper = AtomicInt(0)
    private val toKeeper = AtomicInt(-1)

    actual fun contain() {
        if (!contained.compareAndSet(0, 1)) return
        val foreground = isatty(0) == 1 && tcgetpgrp(0) == getpgrp()
        if (getpgrp() != getpid() && !foreground) setpgid(0, 0)
        startKeeper()
        atexit(staticCFunction(::stopAll))
    }

    /**
     * Has the keeper start [command] for the person, in [directory] (the keeper's, which is the program's as it started,
     * where null) with this program's environment as it started, in a session of its own, so it outlives the program:
     * false where no keeper runs.
     */
    internal fun startForPerson(command: List<String>, directory: String? = null): Boolean {
        val pipe = toKeeper.value
        if (pipe < 0 || kill(keeper.value, 0) != 0) return false
        val fields = listOf(directory.orEmpty(), "-1") + command
        val record = StringBuilder("start ${fields.size}\n")
        val bytes = ArrayList<ByteArray>()
        bytes += record.toString().encodeToByteArray()
        for (field in fields) {
            val value = field.encodeToByteArray()
            bytes += "${value.size}:".encodeToByteArray()
            bytes += value
            bytes += ",".encodeToByteArray()
        }
        val all = bytes.fold(ByteArray(0)) { whole, part -> whole + part }
        var at = 0
        while (at < all.size) {
            val wrote = write(pipe, all.refTo(at), (all.size - at).toULong())
            if (wrote <= 0) return false
            at += wrote.toInt()
        }
        return true
    }

    /** Stops what the program started now, as its exit does, for an end that runs nothing registered for the exit ([ProgramEnd]). */
    internal fun stop() {
        if (contained.value != 0) stopAll()
    }

    /** The keeper's id, which [stopAll] leaves running. */
    internal fun keeperId(): Int = keeper.value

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
            setenv(KEEPER, "${getpid()} $started ${ends[1]}", 1)
        }
    }
}

/**
 * What tells a JVM inside this process of the program's keeper: this process's id, the keeper's, and the pipe it hears on.
 * What the program starts inherits it, and sees by the first that it is not meant.
 */
private const val KEEPER = "TOOLKIT_KEEPER"

/** Stops every process the program started, and what they started, deepest first, but the keeper. */
private fun stopAll() {
    val keeper = OwnProcesses.keeperId()
    val own = ArrayList<Int>()
    fun gather(id: Int) {
        for (child in childrenOf(id)) {
            if (child == keeper) continue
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
