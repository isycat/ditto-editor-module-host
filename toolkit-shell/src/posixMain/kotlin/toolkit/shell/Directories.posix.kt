@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import platform.posix.closedir
import platform.posix.opendir

/** Whether [path] is a directory: one that can be listed. */
internal fun isDirectory(path: String): Boolean {
    val listing = opendir(path) ?: return false
    closedir(listing)
    return true
}
