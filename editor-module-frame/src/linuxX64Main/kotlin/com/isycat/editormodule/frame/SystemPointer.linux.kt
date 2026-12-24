@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import com.isycat.editormodule.frame.x11.toolkit_x11_pointer
import com.isycat.editormodule.frame.x11.toolkit_x11_pointer_end
import com.isycat.editormodule.frame.x11.toolkit_x11_pointer_hold
import com.isycat.editormodule.frame.x11.toolkit_x11_pointer_let_go
import com.isycat.editormodule.frame.x11.toolkit_x11_pointer_wait
import com.isycat.editormodule.frame.x11.toolkit_x11_standing
import com.isycat.editormodule.frame.x11.toolkit_x11_stands
import kotlinx.cinterop.DoubleVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch

internal actual val systemPointer: SystemPointer get() = X11Pointer

/**
 * X11's: the pointer hidden and kept in by barriers (XFixes 5), and the mouse's raw motion (XInput 2), on a connection
 * of its own that a thread waits on (x11Pointer.def), as toolkit.ui.host.X11Pointer does for the JVM. Under XWayland the
 * compositor decides whether a program may move the pointer.
 */
private object X11Pointer : SystemPointer {
    override fun contentOnScreen(window: Long): IntRect? = memScoped {
        val read = alloc<toolkit_x11_standing>()
        if (toolkit_x11_stands(window.toULong(), read.ptr) == 0) return null
        IntRect(read.x, read.y, read.x + read.width, read.y + read.height)
    }

    override fun pointer(): IntOffset? = memScoped {
        val x = alloc<IntVar>()
        val y = alloc<IntVar>()
        if (toolkit_x11_pointer(x.ptr, y.ptr) == 0) null else IntOffset(x.value, y.value)
    }

    override fun pixels(window: Long): Double = 1.0

    override fun hold(window: Long, at: Offset?, hold: SystemHold): (() -> Unit)? {
        val held = memScoped {
            // Its place in the content; the rest is the hold's own to find.
            val place = at?.let { allocArrayOf(it.x, it.y) }
            toolkit_x11_pointer_hold(window.toULong(), place)
        } ?: return null
        CoroutineScope(Dispatchers.IO).launch {
            memScoped {
                val dx = alloc<DoubleVar>()
                val dy = alloc<DoubleVar>()
                do {
                    val more = toolkit_x11_pointer_wait(held, dx.ptr, dy.ptr) != 0
                    hold.moved(dx.value, dy.value)
                } while (more)
            }
            // Ended on the main thread, which alone lets go of it besides.
            CoroutineScope(NativeDesktop.mainThread).launch {
                hold.lost()
                toolkit_x11_pointer_end(held)
            }
        }
        return { toolkit_x11_pointer_let_go(held) }
    }
}
