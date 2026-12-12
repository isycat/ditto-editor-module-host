@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.IntVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.sizeOf
import platform.osx.PROC_PPID_ONLY
import platform.Foundation.NSFileHandle
import platform.Foundation.NSTask
import platform.Foundation.NSURL
import platform.osx.proc_listpids

/** macOS: the processes whose parent is [id], as libproc lists them (PROC_PPID_ONLY). */
internal actual fun childrenOf(id: Int): List<Int> = memScoped {
    val most = 4096
    val ids = allocArray<IntVar>(most)
    val bytes = proc_listpids(PROC_PPID_ONLY.toUInt(), id.toUInt(), ids, most * sizeOf<IntVar>().toInt())
    (0 until (bytes / sizeOf<IntVar>().toInt()).coerceAtMost(most)).map { ids[it] }.filter { it > 0 }
}

/** macOS: [command] started with [input] as its standard input (OwnProcesses' keeper), by Foundation's NSTask. */
internal actual fun spawnWithInput(command: List<String>, input: Int): Int {
    val task = NSTask()
    task.executableURL = NSURL.fileURLWithPath(command[0])
    task.arguments = command.drop(1)
    task.standardInput = NSFileHandle(fileDescriptor = input, closeOnDealloc = false)
    return if (task.launchAndReturnError(null)) task.processIdentifier else 0
}
