@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.files

import platform.posix.stat

internal actual fun modifiedMillis(info: stat): Long = info.st_mtim.tv_sec * 1000 + info.st_mtim.tv_nsec / 1_000_000
