@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.toKString
import platform.posix.realpath

internal actual fun ownProgram(): String = checkNotNull(realpath("/proc/self/exe", null)).toKString()
