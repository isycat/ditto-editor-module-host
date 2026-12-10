@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.libraries

import toolkit.files.FilePath

internal actual val SYSTEM_FUNCTION: String = "getpid"

// The C library, where each Linux distribution keeps it.
internal actual fun openSystemLibrary(): NativeLibrary {
    val file = listOf("/lib/x86_64-linux-gnu/libc.so.6", "/usr/lib/x86_64-linux-gnu/libc.so.6", "/lib64/libc.so.6", "/usr/lib64/libc.so.6", "/usr/lib/libc.so.6")
        .first(::isFile)
    return NativeLibrary.load(FilePath.of(file))
}

internal actual fun processId(): Int = platform.posix.getpid()

internal actual fun notALibrary(): FilePath = FilePath.of("/etc/passwd")
