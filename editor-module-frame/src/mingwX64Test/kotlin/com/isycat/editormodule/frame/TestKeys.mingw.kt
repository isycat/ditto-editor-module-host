@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import kotlinx.cinterop.convert
import platform.windows.CreateWindowExW
import platform.windows.GetForegroundWindow
import platform.windows.KEYEVENTF_KEYUP
import platform.windows.MOUSEEVENTF_WHEEL
import platform.windows.SetForegroundWindow
import platform.windows.VK_ESCAPE
import platform.windows.VK_MENU
import platform.windows.VK_SHIFT
import platform.windows.WS_POPUP
import platform.windows.WS_VISIBLE
import platform.windows.keybd_event
import platform.windows.mouse_event

internal actual object TestKeys {
    private fun press(key: Int, down: Boolean) = keybd_event(key.toUByte(), 0u, if (down) 0u else KEYEVENTF_KEYUP.convert(), 0u)

    actual fun alt(down: Boolean) = press(VK_MENU, down)

    actual fun shift(down: Boolean) = press(VK_SHIFT, down)

    actual fun q(down: Boolean) = press('Q'.code, down)

    actual fun escape(down: Boolean) = press(VK_ESCAPE, down)

    /** The build machine's layout is the American one, whose right Alt is another Alt. */
    actual fun altGraph(down: Boolean): Boolean = false

    actual fun wheel() = mouse_event(MOUSEEVENTF_WHEEL.convert(), 0u, 0u, (-120).toUInt(), 0u)

    actual val wheelWithAlt: Boolean get() = true

    actual fun grab(on: Boolean): Boolean = false

    actual fun away(): Boolean {
        val other = CreateWindowExW(0u, "STATIC", "Other", (WS_POPUP.toLong() or WS_VISIBLE.toLong()).convert(), 0, 0, 20, 20, null, null, null, null) ?: return false
        SetForegroundWindow(other)
        return GetForegroundWindow() == other
    }
}
