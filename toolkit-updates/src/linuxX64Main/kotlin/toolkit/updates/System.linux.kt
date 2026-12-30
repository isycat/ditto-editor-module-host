@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.updates

import kotlinx.cinterop.convert
import platform.posix.chmod
import platform.posix.link
import toolkit.files.FilePath
import toolkit.files.programFile

internal actual fun updatedProgram(): FilePath? = programOf(programFile())

internal actual val updateSystemName: String = "linux-x64"

internal actual fun linkFile(file: FilePath, other: FilePath): Boolean = link(file.text, other.text) == 0

internal actual fun makeRunnable(file: FilePath) {
    chmod(file.text, 0x1EDu.convert()) // rwxr-xr-x
}
