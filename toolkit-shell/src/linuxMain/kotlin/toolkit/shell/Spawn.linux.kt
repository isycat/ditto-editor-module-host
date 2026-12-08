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
import platform.linux.posix_spawnp
import platform.posix.usleep
import platform.posix.waitpid
import toolkit.files.FilePath

/**
 * Starts [command] (found on the PATH), its output to wherever this program's goes, and waits up to [WAIT_SECONDS] for it
 * to end: its exit code, or null where it could not start or is still running (it is then left to run). Called only by
 * [Outside.reveal]'s file manager, once it was allowed.
 */
internal fun waitFor(command: List<String>): Int? = memScoped {
    val argv = allocArray<CPointerVar<ByteVar>>(command.size + 1)
    command.forEachIndexed { i, word -> argv[i] = word.cstr.ptr }
    argv[command.size] = null
    val pid = alloc<pid_tVar>()
    if (posix_spawnp(pid.ptr, command[0], null, null, argv, environment()) != 0) return null
    val status = alloc<kotlinx.cinterop.IntVar>()
    repeat(WAIT_SECONDS * 20) {
        val ended = waitpid(pid.value, status.ptr, WNOHANG)
        if (ended == pid.value) return (status.value shr 8) and 0xff
        if (ended < 0) return null
        usleep(50_000u)
    }
    null
}

/** `Documents` in the person's home directory where they have one, else their home. */
actual fun documentsDirectory(): FilePath {
    val home = getenv("HOME")?.toKString() ?: "/"
    val documents = home.trimEnd('/') + "/Documents"
    return FilePath.of(if (isDirectory(documents)) documents else home)
}

/** This program's environment, which what it starts inherits. */
internal fun environment(): CPointer<CPointerVar<ByteVar>>? = platform.posix.__environ
