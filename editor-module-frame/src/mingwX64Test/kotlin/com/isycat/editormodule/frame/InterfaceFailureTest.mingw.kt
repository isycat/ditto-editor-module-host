@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import platform.windows.GetCurrentProcessId
import platform.windows.PostMessageW
import platform.windows.VK_F5
import platform.windows.WM_KEYDOWN

internal actual val SENDS_KEYS = true

internal actual fun pressKey() {
    val window = checkNotNull(windowOf(GetCurrentProcessId())) { "the program has no window" }
    check(PostMessageW(window, WM_KEYDOWN.toUInt(), VK_F5.toULong(), 1L) != 0) { "the key was not sent" }
}
