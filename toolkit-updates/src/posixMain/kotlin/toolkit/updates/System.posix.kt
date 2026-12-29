@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.updates

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.EPERM
import platform.posix.chmod
import platform.posix.errno
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fwrite
import platform.posix.getenv
import platform.posix.getpid
import platform.posix.kill
import platform.posix.time
import toolkit.files.FilePath

internal actual fun environmentOf(name: String): String? = getenv(name)?.toKString()

internal actual fun millisNow(): Long = time(null) * 1000L

internal actual fun processId(): Long = getpid().toLong()

internal actual fun processRuns(id: Long): Boolean = kill(id.convert(), 0) == 0 || errno == EPERM

internal actual fun appendTo(file: FilePath, bytes: ByteArray) {
    val to = fopen(file.text, "ab") ?: throw UpdateFailure(UpdateProblem.NOT_IN_PLACE, "${file.text} cannot be written")
    val written = if (bytes.isEmpty()) 0uL else bytes.usePinned { fwrite(it.addressOf(0), 1u, bytes.size.convert(), to) }
    // What a full disk refuses is told only as the file closes.
    if (fclose(to) != 0 || written != bytes.size.toULong()) throw UpdateFailure(UpdateProblem.NOT_IN_PLACE, "${file.text} cannot be written")
}

internal actual fun makeRunnable(file: FilePath) {
    chmod(file.text, 0x1EDu.convert()) // rwxr-xr-x
}
