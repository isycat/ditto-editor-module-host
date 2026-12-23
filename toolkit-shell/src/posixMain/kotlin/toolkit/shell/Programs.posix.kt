package toolkit.shell

import platform.posix.X_OK
import platform.posix.access

internal actual val WINDOWS = false

internal actual fun isProgram(path: String): Boolean = access(path, X_OK) == 0 && toolkit.files.Disk.kind(toolkit.files.FilePath.of(path)) == toolkit.files.FileKind.FILE
