@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.toKString
import platform.posix.getenv

internal actual fun environmentVariable(name: String): String? = getenv(name)?.toKString()
