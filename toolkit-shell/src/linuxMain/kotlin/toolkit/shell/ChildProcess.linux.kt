@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlin.concurrent.AtomicInt
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.linux.posix_spawn_file_actions_adddup2
import platform.linux.posix_spawn_file_actions_destroy
import platform.linux.posix_spawn_file_actions_init
import platform.linux.posix_spawn_file_actions_t
import platform.linux.posix_spawnp
import platform.posix.EINTR
import platform.posix.SIGKILL
import platform.posix.WNOHANG
import platform.posix.errno
import platform.posix.kill
import platform.posix.pid_tVar
import platform.posix.waitpid

internal actual fun ownEnvironment(): List<String> {
    val all = platform.posix.__environ ?: return emptyList()
    return generateSequence(0) { it + 1 }.map { all[it] }.takeWhile { it != null }.map { it!!.toKString() }.toList()
}

internal actual fun spawnPiped(command: List<String>, environment: List<String>, input: Int, output: Int, errors: Int): Spawned? = memScoped {
    val argv = allocArray<CPointerVar<ByteVar>>(command.size + 1)
    command.forEachIndexed { i, word -> argv[i] = word.cstr.ptr }
    argv[command.size] = null
    val envp = allocArray<CPointerVar<ByteVar>>(environment.size + 1)
    environment.forEachIndexed { i, line -> envp[i] = line.cstr.ptr }
    envp[environment.size] = null
    val actions = alloc<posix_spawn_file_actions_t>()
    if (posix_spawn_file_actions_init(actions.ptr) != 0) return null
    try {
        if (posix_spawn_file_actions_adddup2(actions.ptr, input, 0) != 0 ||
            posix_spawn_file_actions_adddup2(actions.ptr, output, 1) != 0 ||
            posix_spawn_file_actions_adddup2(actions.ptr, errors, 2) != 0) return null
        val pid = alloc<pid_tVar>()
        if (posix_spawnp(pid.ptr, command[0], actions.ptr, null, argv, envp) != 0) null else WaitedProcess(pid.value)
    } finally {
        posix_spawn_file_actions_destroy(actions.ptr)
    }
}

/** A process this program waits for with waitpid; its exit code kept once read. */
private class WaitedProcess(private val pid: Int) : Spawned {
    private val ended = AtomicInt(NOT_ENDED)

    override val id: Long get() = pid.toLong()

    override fun waitFor(): Int {
        ended.value.takeIf { it != NOT_ENDED }?.let { return it }
        return memScoped {
            val status = alloc<IntVar>()
            var got: Int
            do got = waitpid(pid, status.ptr, 0) while (got < 0 && errno == EINTR)
            // Not ours to wait for any more: a concurrent waitFor or exitCode reaped it.
            if (got == pid) settle(status.value) else ended.value.takeIf { it != NOT_ENDED } ?: -1
        }
    }

    override val exitCode: Int?
        get() {
            ended.value.takeIf { it != NOT_ENDED }?.let { return it }
            return memScoped {
                val status = alloc<IntVar>()
                if (waitpid(pid, status.ptr, WNOHANG) == pid) settle(status.value) else ended.value.takeIf { it != NOT_ENDED }
            }
        }

    private fun settle(status: Int): Int {
        val signalled = status and 0x7f
        ended.compareAndSet(NOT_ENDED, if (signalled == 0) (status shr 8) and 0xff else 128 + signalled)
        return ended.value
    }

    override fun end() {
        if (ended.value == NOT_ENDED) kill(pid, SIGKILL)
    }

    private companion object {
        const val NOT_ENDED = Int.MIN_VALUE
    }
}
