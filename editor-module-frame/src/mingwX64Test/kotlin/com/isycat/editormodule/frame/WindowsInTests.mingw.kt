@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import kotlinx.cinterop.toKString
import platform.posix.getenv

internal actual fun mayOpenWindows() = getenv("TOOLKIT_PRIVATE_DISPLAY")?.toKString() == "1"

internal actual fun endWindow(quit: () -> Unit) = quit()

internal actual fun maximises() = true

internal actual fun onScreen() = NativeDesktop.onScreen

internal actual fun drawsAhead() = true

internal actual fun uncover(window: Long) {}
