@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.libraries

import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import platform.windows.GetSystemDirectoryW
import platform.windows.WCHARVar
import toolkit.files.FilePath

internal actual val SYSTEM_FUNCTION: String = "GetCurrentProcessId"

private fun systemDirectory(): String = memScoped {
    val buffer = allocArray<WCHARVar>(1024)
    GetSystemDirectoryW(buffer, 1024u)
    buffer.toKString()
}

// Windows' kernel32, in the system's directory.
internal actual fun openSystemLibrary(): NativeLibrary = NativeLibrary.load(FilePath.of(systemDirectory() + "\\kernel32.dll"))

internal actual fun processId(): Int = platform.windows.GetCurrentProcessId().toInt()

internal actual fun notALibrary(): FilePath = FilePath.of(systemDirectory() + "\\drivers\\etc\\hosts")
