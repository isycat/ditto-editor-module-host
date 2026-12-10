@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.libraries

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import platform.windows.FILE_ATTRIBUTE_DIRECTORY
import platform.windows.FORMAT_MESSAGE_FROM_SYSTEM
import platform.windows.FORMAT_MESSAGE_IGNORE_INSERTS
import platform.windows.FormatMessageW
import platform.windows.FreeLibrary
import platform.windows.GetFileAttributesW
import platform.windows.GetLastError
import platform.windows.GetProcAddress
import platform.windows.INVALID_FILE_ATTRIBUTES
import platform.windows.LOAD_LIBRARY_SEARCH_DEFAULT_DIRS
import platform.windows.LOAD_LIBRARY_SEARCH_DLL_LOAD_DIR
import platform.windows.LoadLibraryExW
import platform.windows.WCHARVar

// Windows: the system's loader. What the library needs is looked for in its own directory and the system's, never the
// working directory or PATH (LOAD_LIBRARY_SEARCH_DLL_LOAD_DIR | LOAD_LIBRARY_SEARCH_DEFAULT_DIRS, which take an
// absolute path with backslashes).
internal actual fun openLibrary(path: String): COpaquePointer? =
    LoadLibraryExW(path.replace('/', '\\'), null, (LOAD_LIBRARY_SEARCH_DLL_LOAD_DIR or LOAD_LIBRARY_SEARCH_DEFAULT_DIRS).toUInt())

internal actual fun librarySymbol(handle: COpaquePointer, name: String): COpaquePointer? =
    GetProcAddress(handle.reinterpret(), name)?.reinterpret()

internal actual fun closeLibrary(handle: COpaquePointer) {
    FreeLibrary(handle.reinterpret())
}

internal actual fun loaderError(): String = memScoped {
    val code = GetLastError()
    val text = allocArray<WCHARVar>(512)
    val length = FormatMessageW((FORMAT_MESSAGE_FROM_SYSTEM or FORMAT_MESSAGE_IGNORE_INSERTS).toUInt(), null, code, 0u, text, 512u, null)
    (if (length > 0u) text.toKString().trim() else "") + " (error $code)"
}

internal actual fun isFile(path: String): Boolean {
    val attributes = GetFileAttributesW(path.replace('/', '\\'))
    return attributes != INVALID_FILE_ATTRIBUTES && (attributes and FILE_ATTRIBUTE_DIRECTORY.toUInt()) == 0u
}
