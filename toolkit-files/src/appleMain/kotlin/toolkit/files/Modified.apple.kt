@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.files

import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import platform.posix.timeval
import platform.posix.S_IFDIR
import platform.posix.S_IFMT
import platform.posix.mkdir
import platform.posix.stat

internal actual fun modifiedMillis(info: stat): Long = info.st_mtimespec.tv_sec * 1000 + info.st_mtimespec.tv_nsec / 1_000_000

internal actual fun modifiedNanos(info: stat): Long = info.st_mtimespec.tv_sec * 1_000_000_000 + info.st_mtimespec.tv_nsec

internal actual fun typeOf(info: stat): Int = info.st_mode.toInt() and S_IFMT

internal actual fun isDirectory(info: stat): Boolean = info.st_mode.toInt() and S_IFMT == S_IFDIR

internal actual fun permissionsOf(info: stat): Int = info.st_mode.toInt() and 4095

internal actual fun setPermissions(path: String, bits: Int) {
    platform.posix.chmod(path, bits.convert())
}

internal actual fun sizeOf(info: stat): Long = info.st_size

/** rwxr-xr-x, less what the person's umask takes. */
internal actual fun makeDirectory(path: String): Int = mkdir(path, 0b111_101_101u)

// fsync alone leaves it in the disk's own memory on macOS; a file system that knows no full flush (a network's) gets that.
internal actual fun flushToDisk(descriptor: Int): Int =
    if (platform.posix.fcntl(descriptor, platform.posix.F_FULLFSYNC) != -1) 0 else platform.posix.fsync(descriptor)

internal actual fun setTimes(path: String, millis: Long): Int = memScoped {
    val times = allocArray<timeval>(2)
    for (k in 0..1) {
        times[k].tv_sec = millis / 1000
        times[k].tv_usec = (millis % 1000 * 1000).convert()
    }
    platform.posix.utimes(path, times)
}
