@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.libraries

import toolkit.files.FilePath

internal actual val SYSTEM_FUNCTION: String = "getpid"

/**
 * The system's C library. macOS keeps its own libraries in the loader's shared cache, not as files, so a program's
 * library, which is a file, is what NativeLibrary.load checks for; this opens the cache's through the same loader.
 */
internal actual fun openSystemLibrary(): NativeLibrary = "/usr/lib/libSystem.B.dylib".let { NativeLibrary(FilePath.of(it), openLibrary(it)!!) }

internal actual fun processId(): Int = platform.posix.getpid()

internal actual fun notALibrary(): FilePath = FilePath.of("/etc/hosts")
