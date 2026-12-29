@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.updates

import platform.posix.link
import toolkit.files.FilePath
import toolkit.files.programFile

internal actual fun updatedProgram(): FilePath? = programOf(programFile())

internal actual val updateSystemName: String = "linux-x64"

internal actual fun linkFile(file: FilePath, other: FilePath): Boolean = link(file.text, other.text) == 0
