package toolkit.ui

import platform.windows.GetDoubleClickTime

internal actual fun systemDoubleClickMillis(): Long = GetDoubleClickTime().toLong().coerceAtLeast(1L)
