@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.appshell.update

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.chmod
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fwrite
import platform.posix.getenv
import platform.posix.getpid
import platform.posix.localtime_r
import platform.posix.time
import platform.posix.time_tVar
import platform.posix.tm
import toolkit.appshell.platformLauncherFile
import toolkit.files.FilePath

internal actual fun updatedProgram(): FilePath? = platformLauncherFile()?.parent?.parent?.parent

internal actual val updateSystemName: String = "macos-arm64"

/** A bundle is a directory, which has one name. */
internal actual fun linkFile(file: FilePath, other: FilePath): Boolean = false

internal actual fun environmentOf(name: String): String? = getenv(name)?.toKString()

internal actual fun dateToday(): String = memScoped {
    val now = alloc<time_tVar>()
    time(now.ptr)
    val day = alloc<tm>()
    localtime_r(now.ptr, day.ptr)
    fun two(number: Int) = number.toString().padStart(2, '0')
    "${day.tm_year + 1900}-${two(day.tm_mon + 1)}-${two(day.tm_mday)}"
}

internal actual fun millisNow(): Long = time(null) * 1000

internal actual fun processId(): Long = getpid().toLong()

internal actual fun appendTo(file: FilePath, bytes: ByteArray) {
    val to = fopen(file.text, "ab") ?: throw UpdateProblem("${file.text} cannot be written")
    val written = if (bytes.isEmpty()) 0uL else bytes.usePinned { fwrite(it.addressOf(0), 1u, bytes.size.convert(), to) }
    // What a full disk refuses is told only as the file closes.
    if (fclose(to) != 0 || written != bytes.size.toULong()) throw UpdateProblem("${file.text} cannot be written")
}

internal actual fun makeRunnable(file: FilePath) {
    chmod(file.text, 0x1EDu.convert()) // rwxr-xr-x
}
