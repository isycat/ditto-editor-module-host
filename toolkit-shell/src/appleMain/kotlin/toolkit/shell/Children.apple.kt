@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.IntVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.sizeOf
import platform.osx.PROC_PPID_ONLY
import platform.osx.proc_listpids

/** macOS: the processes whose parent is [id], as libproc lists them (PROC_PPID_ONLY). */
internal actual fun childrenOf(id: Int): List<Int> = memScoped {
    val most = 4096
    val ids = allocArray<IntVar>(most)
    val bytes = proc_listpids(PROC_PPID_ONLY.toUInt(), id.toUInt(), ids, most * sizeOf<IntVar>().toInt())
    (0 until (bytes / sizeOf<IntVar>().toInt()).coerceAtMost(most)).map { ids[it] }.filter { it > 0 }
}
