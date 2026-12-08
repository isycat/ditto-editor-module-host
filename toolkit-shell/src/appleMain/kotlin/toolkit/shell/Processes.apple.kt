@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import platform.posix.getpid
import platform.posix.size_tVar
import platform.posix.sysctl
import platform.posix.CTL_KERN
import platform.posix.KERN_PROC
import platform.posix.KERN_PROC_PID
import platform.posix.kinfo_proc

/** macOS: the kernel's process table (sysctl KERN_PROC_PID): a process's start, in seconds and microseconds. */
actual object Processes {
    actual val own: Long = getpid().toLong()

    actual fun started(id: Long): String? = memScoped {
        val name = kotlinx.cinterop.cValuesOf(CTL_KERN, KERN_PROC, KERN_PROC_PID, id.toInt())
        val info = alloc<kinfo_proc>()
        val size = alloc<size_tVar>().apply { value = sizeOf<kinfo_proc>().convert() }
        if (sysctl(name, 4u, info.ptr, size.ptr, null, 0u) != 0 || size.value.toLong() == 0L) return null
        val start = info.kp_proc.p_un.__p_starttime
        "${start.tv_sec}.${start.tv_usec}"
    }
}
