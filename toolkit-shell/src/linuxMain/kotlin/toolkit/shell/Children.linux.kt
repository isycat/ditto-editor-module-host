@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.toKString
import platform.posix.closedir
import platform.posix.fclose
import platform.posix.fgets
import platform.posix.fopen
import platform.posix.opendir
import platform.posix.readdir

/** Linux: each process in /proc whose parent (its stat's 4th field) is [id]. */
internal actual fun childrenOf(id: Int): List<Int> {
    val found = ArrayList<Int>()
    val proc = opendir("/proc") ?: return found
    try {
        while (true) {
            val entry = readdir(proc) ?: break
            val pid = entry.pointed.d_name.toKString().toIntOrNull() ?: continue
            val file = fopen("/proc/$pid/stat", "r") ?: continue
            val line = try {
                memScoped {
                    val buffer = allocArray<ByteVar>(1024)
                    fgets(buffer, 1024, file)?.toKString()
                }
            } finally {
                fclose(file)
            }
            // After the command's name, in brackets that may hold spaces: the state, then the parent.
            val parent = line?.substringAfterLast(')')?.trim()?.split(' ')?.getOrNull(1)?.toIntOrNull()
            if (parent == id) found += pid
        }
    } finally {
        closedir(proc)
    }
    return found
}
