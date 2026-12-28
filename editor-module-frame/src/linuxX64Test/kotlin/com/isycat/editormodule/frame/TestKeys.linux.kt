@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import com.isycat.editormodule.frame.x11mouse.test_key
import com.isycat.editormodule.frame.x11mouse.test_keyboard_away
import com.isycat.editormodule.frame.x11mouse.test_keyboard_grab

internal actual object TestKeys {
    private fun press(name: String, down: Boolean) = test_key(name, if (down) 1 else 0) != 0

    actual fun alt(down: Boolean) = check(press("Alt_L", down)) { "the display has no XTest" }

    actual fun shift(down: Boolean) = check(press("Shift_L", down)) { "the display has no XTest" }

    actual fun q(down: Boolean) = check(press("q", down)) { "the display has no XTest" }

    actual fun escape(down: Boolean) = check(press("Escape", down)) { "the display has no XTest" }

    actual fun altGraph(down: Boolean): Boolean = press("ISO_Level3_Shift", down)

    actual fun wheel() {
        // X11's button 5 is the wheel turned down.
        com.isycat.editormodule.frame.x11mouse.test_mouse_button(5, 1)
        com.isycat.editormodule.frame.x11mouse.test_mouse_button(5, 0)
    }

    actual val wheelWithAlt: Boolean get() = !NativeDesktop.managed

    actual fun grab(on: Boolean): Boolean = test_keyboard_grab(if (on) 1 else 0) != 0

    actual fun away(): Boolean {
        test_keyboard_away()
        return true
    }
}
