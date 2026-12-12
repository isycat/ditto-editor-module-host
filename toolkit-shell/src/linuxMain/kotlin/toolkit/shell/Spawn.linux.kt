@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.cstr
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.posix.WNOHANG
import platform.posix.getenv
import platform.posix.pid_tVar
import platform.linux.posix_spawn
import platform.linux.posix_spawn_file_actions_adddup2
import platform.linux.posix_spawn_file_actions_destroy
import platform.linux.posix_spawn_file_actions_init
import platform.linux.posix_spawn_file_actions_t
import platform.linux.posix_spawnp
import platform.posix.usleep
import platform.posix.waitpid
import toolkit.files.FilePath

/**
 * Starts [command] (found on the PATH), its output to wherever this program's goes, and waits up to [WAIT_SECONDS] for it
 * to end: its exit code, or null where it could not start or is still running (it is then left to run). [theirs]: what
 * it opens is the person's, which outlives the program (OwnProcesses.apart).
 */
internal fun waitFor(command: List<String>, theirs: Boolean = false): Int? = memScoped {
    val argv = allocArray<CPointerVar<ByteVar>>(command.size + 1)
    command.forEachIndexed { i, word -> argv[i] = word.cstr.ptr }
    argv[command.size] = null
    val pid = alloc<pid_tVar>()
    if (posix_spawnp(pid.ptr, command[0], null, null, argv, environment()) != 0) return null
    if (theirs) OwnProcesses.apart(pid.value)
    val status = alloc<kotlinx.cinterop.IntVar>()
    repeat(WAIT_SECONDS * 20) {
        val ended = waitpid(pid.value, status.ptr, WNOHANG)
        if (ended == pid.value) return (status.value shr 8) and 0xff
        if (ended < 0) return null
        usleep(50_000u)
    }
    null
}

/** Linux: [command] started with [input] as its standard input (OwnProcesses' keeper). */
internal actual fun spawnWithInput(command: List<String>, input: Int): Int = memScoped {
    val argv = allocArray<CPointerVar<ByteVar>>(command.size + 1)
    command.forEachIndexed { i, word -> argv[i] = word.cstr.ptr }
    argv[command.size] = null
    val actions = alloc<posix_spawn_file_actions_t>()
    if (posix_spawn_file_actions_init(actions.ptr) != 0) return 0
    try {
        if (posix_spawn_file_actions_adddup2(actions.ptr, input, 0) != 0) return 0
        val pid = alloc<pid_tVar>()
        if (posix_spawn(pid.ptr, command[0], actions.ptr, null, argv, environment()) != 0) 0 else pid.value
    } finally {
        posix_spawn_file_actions_destroy(actions.ptr)
    }
}

/** `Documents` in the person's home directory where they have one, else their home. */
actual fun documentsDirectory(): FilePath {
    val home = getenv("HOME")?.toKString() ?: "/"
    val documents = home.trimEnd('/') + "/Documents"
    return FilePath.of(if (isDirectory(documents)) documents else home)
}

/** This program's environment, which what it starts inherits. */
internal fun environment(): CPointer<CPointerVar<ByteVar>>? = platform.posix.__environ
