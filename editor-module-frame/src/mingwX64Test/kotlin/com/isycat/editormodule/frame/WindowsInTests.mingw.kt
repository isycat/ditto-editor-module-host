@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toKString
import platform.posix.getenv
import platform.windows.SWP_NOACTIVATE
import platform.windows.SWP_NOZORDER
import platform.windows.SetWindowPos

internal actual fun mayOpenWindows() = getenv("TOOLKIT_PRIVATE_DISPLAY")?.toKString() == "1"

internal actual fun endWindow(quit: () -> Unit) = quit()

internal actual fun maximises() = true

internal actual fun onScreen() = NativeDesktop.onScreen

internal actual fun drawsAhead() = true

internal actual fun uncover(window: Long) {
    SetWindowPos(window.toCPointer(), null, 120, 570, 600, 180, (SWP_NOZORDER or SWP_NOACTIVATE).toUInt())
}

internal actual fun takesKeyboard() = true
