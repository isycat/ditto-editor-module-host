@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

internal actual fun endAtOnce(said: String): Nothing {
    platform.posix.fputs(said, platform.posix.stderr)
    platform.posix._exit(1)
    error("the process has ended")
}
