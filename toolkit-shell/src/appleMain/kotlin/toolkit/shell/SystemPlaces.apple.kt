@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import platform.osx.statfs
import toolkit.files.FilePath

internal actual fun thisSystemsPlaces(): SystemPlaces = MacPlaces

/** By statfs, as Java's file stores read it on macOS. */
internal actual fun fileSystemType(path: FilePath): String = memScoped {
    val info = alloc<statfs>()
    if (statfs(path.text, info.ptr) != 0) "" else info.f_fstypename.toKString()
}
