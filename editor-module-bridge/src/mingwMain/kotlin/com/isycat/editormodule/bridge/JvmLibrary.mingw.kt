@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServiceFailure
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import platform.posix.getenv
import platform.windows.GetFileAttributesW
import platform.windows.GetLastError
import platform.windows.GetProcAddress
import platform.windows.INVALID_FILE_ATTRIBUTES
import platform.windows.LoadLibraryW

// Windows: jvm.dll in the home's bin\server. A java.exe on the path may be an installer's stub with no JVM beside it
// (Oracle's javapath): the first whose home has one is taken.
internal actual object JvmLibrary {
    actual val PATH_SEPARATOR = ";"

    actual fun homeAsTerminal(): String? = getenv("JAVA_HOME")?.toKString()?.takeIf { it.isNotEmpty() }?.trimEnd('\\')
        ?: getenv("PATH")?.toKString().orEmpty().split(';').filter { it.isNotEmpty() }.firstNotNullOfOrNull { directory ->
            directory.trimEnd('\\').takeIf { exists("$it\\java.exe") }?.removeSuffix("\\bin")?.takeIf { exists(libraryIn(it)) }
        }

    actual fun libraryIn(home: String) = "$home\\bin\\server\\jvm.dll"

    actual fun load(library: String, symbol: String): COpaquePointer {
        val handle = LoadLibraryW(library) ?: throw ServiceFailure("Could not load $library", "Windows error ${GetLastError()}")
        return GetProcAddress(handle, symbol)?.reinterpret() ?: throw ServiceFailure("$library has no $symbol", "Windows error ${GetLastError()}")
    }

    private fun exists(path: String) = GetFileAttributesW(path) != INVALID_FILE_ATTRIBUTES
}
