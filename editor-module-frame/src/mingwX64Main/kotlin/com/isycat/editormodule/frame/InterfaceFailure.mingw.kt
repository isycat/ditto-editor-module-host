@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import platform.windows.GetCurrentProcess
import platform.windows.TerminateProcess

/** Ended outright: ExitProcess would run each library's end first, which may wait for what the hung thread holds. */
internal actual fun endAtOnce(said: String): Nothing {
    platform.posix.fputs(said, platform.posix.stderr)
    platform.posix.fflush(platform.posix.stderr)
    TerminateProcess(GetCurrentProcess(), 1u)
    error("the process has ended")
}
