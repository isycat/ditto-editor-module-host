package toolkit.ui

import platform.AppKit.NSEvent

internal actual fun systemDoubleClickMillis(): Long = (NSEvent.doubleClickInterval * 1000).toLong().coerceAtLeast(1L)
