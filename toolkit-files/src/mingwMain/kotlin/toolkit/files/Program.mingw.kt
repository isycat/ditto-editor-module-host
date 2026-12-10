package toolkit.files

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import platform.windows.GetModuleFileNameW
import platform.windows.WCHARVar

// Windows: the module file of the process's executable.
@OptIn(ExperimentalForeignApi::class)
actual fun programDirectory(): FilePath? = memScoped {
    // Windows' longest path, past MAX_PATH where long paths are on.
    val buffer = allocArray<WCHARVar>(32768)
    val length = GetModuleFileNameW(null, buffer, 32768u)
    if (length == 0u || length >= 32768u) return null
    FilePath.of(buffer.toKString()).parent
}
