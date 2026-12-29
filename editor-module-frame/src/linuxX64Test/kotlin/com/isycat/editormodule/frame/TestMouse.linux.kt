@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.unit.IntOffset
import com.isycat.editormodule.frame.x11mouse.test_keyboard_away
import com.isycat.editormodule.frame.x11mouse.test_mouse_button
import com.isycat.editormodule.frame.x11mouse.test_mouse_move
import com.isycat.editormodule.frame.x11mouse.test_pointer_at
import com.isycat.editormodule.frame.x11mouse.test_pointer_put
import com.isycat.editormodule.frame.x11mouse.test_pointer_sizes
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value

internal actual object TestMouse {
    actual fun move(dx: Int, dy: Int) = check(test_mouse_move(dx, dy) != 0) { "the display has no XTest" }

    actual fun right(down: Boolean) = test_mouse_button(3, if (down) 1 else 0)

    actual fun left(down: Boolean) = test_mouse_button(1, if (down) 1 else 0)

    actual fun drag(to: IntOffset) = put(to)

    actual fun put(at: IntOffset) = test_pointer_put(at.x, at.y)

    actual fun pointer(): IntOffset = memScoped {
        val x = alloc<IntVar>()
        val y = alloc<IntVar>()
        test_pointer_at(x.ptr, y.ptr)
        IntOffset(x.value, y.value)
    }

    actual fun overOthers(at: IntOffset): String? = null

    actual fun sizes(): PointerSizes? = when (test_pointer_sizes()) {
        -1 -> null
        1 -> PointerSizes.ACROSS
        2 -> PointerSizes.UP_DOWN
        else -> PointerSizes.OTHER
    }

    actual fun seen(): Boolean? = null

    actual fun keyboardAway(): Boolean = maximises().also { if (it) test_keyboard_away() }
}
