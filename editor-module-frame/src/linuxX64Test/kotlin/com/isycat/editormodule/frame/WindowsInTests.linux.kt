package com.isycat.editormodule.frame

internal actual fun mayOpenWindows() = true

internal actual fun endWindow(quit: () -> Unit) = quit()

internal actual fun maximises() = NativeDesktop.managed

internal actual fun onScreen() = NativeDesktop.onScreen

internal actual fun drawsAhead() = true

internal actual fun uncover(window: Long) {}

internal actual fun takesKeyboard() = true
