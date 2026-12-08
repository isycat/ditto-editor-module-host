@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import platform.posix.S_IFDIR
import platform.posix.S_IFMT
import platform.posix.stat

/** Whether [path] is a directory. */
internal fun isDirectory(path: String): Boolean = memScoped {
    val info = alloc<stat>()
    platform.posix.stat(path, info.ptr) == 0 && info.st_mode.toInt() and S_IFMT.toInt() == S_IFDIR.toInt()
}
