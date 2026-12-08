@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import platform.posix.fclose
import platform.posix.fgets
import platform.posix.fopen
import platform.posix.getpid

/** Linux: /proc/<id>/stat's 22nd field, when the process started, in clock ticks since the system booted. */
actual object Processes {
    actual val own: Long = getpid().toLong()

    actual fun started(id: Long): String? {
        val file = fopen("/proc/$id/stat", "r") ?: return null
        val line = try {
            memScoped {
                val buffer = allocArray<ByteVar>(1024)
                fgets(buffer, 1024, file)?.toKString()
            }
        } finally {
            fclose(file)
        }
        // After the command's name, in brackets that may hold spaces: the state is field 3, the start time field 22.
        return line?.substringAfterLast(')')?.trim()?.split(' ')?.getOrNull(19)
    }
}
