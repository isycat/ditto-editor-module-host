@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import platform.osx.PROC_PIDTBSDINFO
import platform.osx.proc_bsdinfo
import platform.osx.proc_pidinfo
import platform.posix.getpid

/** macOS: the kernel's record of a process (libproc's PROC_PIDTBSDINFO): its start, in seconds and microseconds. */
actual object Processes {
    actual val own: Long = getpid().toLong()

    actual fun started(id: Long): String? = memScoped {
        val info = alloc<proc_bsdinfo>()
        val size = sizeOf<proc_bsdinfo>().toInt()
        if (proc_pidinfo(id.toInt(), PROC_PIDTBSDINFO, 0u, info.ptr, size) != size) return null
        "${info.pbi_start_tvsec}.${info.pbi_start_tvusec}"
    }
}
