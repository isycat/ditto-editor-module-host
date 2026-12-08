@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.windows.CloseHandle
import platform.windows.DWORDVar
import platform.windows.FILETIME
import platform.windows.GetCurrentProcessId
import platform.windows.GetExitCodeProcess
import platform.windows.GetProcessTimes
import platform.windows.OpenProcess

/** Windows: the process's creation time (GetProcessTimes), in 100 ns since 1601, while it has not exited. */
actual object Processes {
    actual val own: Long = GetCurrentProcessId().toLong()

    actual fun started(id: Long): String? = memScoped {
        val process = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, 0, id.convert()) ?: return null
        try {
            val exit = alloc<DWORDVar>()
            if (GetExitCodeProcess(process, exit.ptr) == 0 || exit.value != STILL_ACTIVE) return null
            val created = alloc<FILETIME>()
            val ended = alloc<FILETIME>()
            val kernel = alloc<FILETIME>()
            val user = alloc<FILETIME>()
            if (GetProcessTimes(process, created.ptr, ended.ptr, kernel.ptr, user.ptr) == 0) return null
            ((created.dwHighDateTime.toLong() shl 32) or created.dwLowDateTime.toLong()).toString()
        } finally {
            CloseHandle(process)
        }
    }

    private const val PROCESS_QUERY_LIMITED_INFORMATION = 0x1000u
    private const val STILL_ACTIVE = 259u
}
