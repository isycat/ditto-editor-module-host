@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.updates

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import platform.posix._wgetenv
import platform.posix.time
import platform.windows.CloseHandle
import platform.windows.CreateFileW
import platform.windows.DWORDVar
import platform.windows.FILE_APPEND_DATA
import platform.windows.FILE_ATTRIBUTE_NORMAL
import platform.windows.GetCurrentProcessId
import platform.windows.GetModuleFileNameW
import platform.windows.INVALID_HANDLE_VALUE
import platform.windows.OPEN_ALWAYS
import platform.windows.OpenProcess
import platform.windows.SYNCHRONIZE
import platform.windows.WAIT_TIMEOUT
import platform.windows.WCHARVar
import platform.windows.WaitForSingleObject
import platform.windows.WriteFile
import toolkit.files.FilePath

internal actual fun updatedProgram(): FilePath? = memScoped {
    val buffer = allocArray<WCHARVar>(32768)
    if (GetModuleFileNameW(null, buffer, 32768u) == 0u) null else programOf(FilePath.of(buffer.toKString()))
}

internal actual val updateSystemName: String = "windows-x64"

internal actual fun environmentOf(name: String): String? = memScoped { _wgetenv(name.wcstr.ptr)?.toKString() }

internal actual fun millisNow(): Long = time(null) * 1000

internal actual fun processId(): Long = GetCurrentProcessId().toLong()

internal actual fun processRuns(id: Long): Boolean {
    val process = OpenProcess(SYNCHRONIZE.convert(), 0, id.convert()) ?: return false
    return (WaitForSingleObject(process, 0u) == WAIT_TIMEOUT.toUInt()).also { CloseHandle(process) }
}

internal actual fun appendTo(file: FilePath, bytes: ByteArray) = memScoped {
    val to = CreateFileW(file.text, FILE_APPEND_DATA.convert(), 0u, null, OPEN_ALWAYS.convert(), FILE_ATTRIBUTE_NORMAL.convert(), null)
    if (to == INVALID_HANDLE_VALUE) throw UpdateFailure(UpdateProblem.NOT_IN_PLACE, "${file.text} cannot be written")
    try {
        val written = alloc<DWORDVar>()
        val ok = bytes.isEmpty() || bytes.usePinned { WriteFile(to, it.addressOf(0), bytes.size.convert(), written.ptr, null) } != 0 && written.value == bytes.size.toUInt()
        if (!ok) throw UpdateFailure(UpdateProblem.NOT_IN_PLACE, "${file.text} cannot be written")
    } finally {
        CloseHandle(to)
    }
}

internal actual fun makeRunnable(file: FilePath) = Unit

/** Windows gives a running program's file another name, but nothing in its place while it has two. */
internal actual fun linkFile(file: FilePath, other: FilePath): Boolean = false
