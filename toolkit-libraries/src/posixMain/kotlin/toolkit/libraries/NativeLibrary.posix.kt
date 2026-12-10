@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.libraries

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import platform.posix.RTLD_LOCAL
import platform.posix.RTLD_NOW
import platform.posix.S_IFMT
import platform.posix.S_IFREG
import platform.posix.dlclose
import platform.posix.dlerror
import platform.posix.dlopen
import platform.posix.dlsym
import platform.posix.stat

// Linux and macOS: POSIX's dynamic loader. Every symbol bound at load (RTLD_NOW), so a library missing one fails as it
// loads, not at its first call; its symbols kept to itself (RTLD_LOCAL).
internal actual fun openLibrary(path: String): COpaquePointer? = dlopen(path, RTLD_NOW or RTLD_LOCAL)

internal actual fun librarySymbol(handle: COpaquePointer, name: String): COpaquePointer? = dlsym(handle, name)

internal actual fun closeLibrary(handle: COpaquePointer) {
    dlclose(handle)
}

internal actual fun loaderError(): String = dlerror()?.toKString() ?: "the loader gave no reason"

internal actual fun isFile(path: String): Boolean = memScoped {
    val status = alloc<stat>()
    stat(path, status.ptr) == 0 && (status.st_mode.toInt() and S_IFMT) == S_IFREG
}
