@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.appshell.update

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
import platform.windows.GetLocalTime
import platform.windows.GetModuleFileNameW
import platform.windows.INVALID_HANDLE_VALUE
import platform.windows.OPEN_ALWAYS
import platform.windows.SYSTEMTIME
import platform.windows.WCHARVar
import platform.windows.WriteFile
import toolkit.files.FilePath

/** The single file, where it names this very program, as one started from another inherits what that was told. */
internal actual fun updatedProgram(): FilePath? {
    val single = environmentOf("TOOLKIT_SINGLE_FILE")?.takeIf { it.isNotBlank() }?.let(FilePath::of) ?: return null
    val running = memScoped {
        val buffer = allocArray<WCHARVar>(32768)
        if (GetModuleFileNameW(null, buffer, 32768u) == 0u) return null
        FilePath.of(buffer.toKString())
    }
    return single.takeIf { it.name.equals(running.name, ignoreCase = true) }
}

internal actual val updateSystemName: String = "windows-x64"

internal actual fun environmentOf(name: String): String? = memScoped { _wgetenv(name.wcstr.ptr)?.toKString() }

internal actual fun dateToday(): String = memScoped {
    val now = alloc<SYSTEMTIME>()
    GetLocalTime(now.ptr)
    fun two(number: UShort) = number.toString().padStart(2, '0')
    "${now.wYear}-${two(now.wMonth)}-${two(now.wDay)}"
}

internal actual fun millisNow(): Long = time(null) * 1000

internal actual fun processId(): Long = GetCurrentProcessId().toLong()

internal actual fun appendTo(file: FilePath, bytes: ByteArray) = memScoped {
    val to = CreateFileW(file.text, FILE_APPEND_DATA.convert(), 0u, null, OPEN_ALWAYS.convert(), FILE_ATTRIBUTE_NORMAL.convert(), null)
    if (to == INVALID_HANDLE_VALUE) throw UpdateProblem("${file.text} cannot be written")
    try {
        val written = alloc<DWORDVar>()
        val ok = bytes.isEmpty() || bytes.usePinned { WriteFile(to, it.addressOf(0), bytes.size.convert(), written.ptr, null) } != 0 && written.value == bytes.size.toUInt()
        if (!ok) throw UpdateProblem("${file.text} cannot be written")
    } finally {
        CloseHandle(to)
    }
}

internal actual fun makeRunnable(file: FilePath) = Unit

/** Windows gives a running program's file another name, but nothing in its place while it has two. */
internal actual fun linkFile(file: FilePath, other: FilePath): Boolean = false
