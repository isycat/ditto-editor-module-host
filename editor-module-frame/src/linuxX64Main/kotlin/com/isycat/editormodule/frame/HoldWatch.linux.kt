@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import com.isycat.editormodule.frame.x11.toolkit_x11_held_close
import com.isycat.editormodule.frame.x11.toolkit_x11_held_open
import com.isycat.editormodule.frame.x11.toolkit_x11_held_wait
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import toolkit.appshell.keys.HoldWatch
import kotlin.concurrent.Volatile

/**
 * A click that a window manager takes for itself, as with Alt to move the window, is no event of the window's: the server
 * is asked of every press, on a connection of its own (x11Held.def), as toolkit.ui.host.InputGrabs does for the JVM.
 */
internal actual val holdWatch: HoldWatch? = HoldWatch(::HeldKey)

private class HeldKey(mousePressed: () -> Unit, keyboardTaken: () -> Unit) : AutoCloseable {
    @Volatile
    private var over = false

    init {
        CoroutineScope(Dispatchers.IO).launch {
            val held = toolkit_x11_held_open() ?: return@launch
            while (!over) {
                val seen = toolkit_x11_held_wait(held)
                if (seen != 0) CoroutineScope(NativeDesktop.mainThread).launch { if (seen == MOUSE) mousePressed() else keyboardTaken() }
            }
            toolkit_x11_held_close(held)
        }
    }

    override fun close() {
        over = true
    }

    private companion object {
        /** What toolkit_x11_held_wait says of a press; 2 is the keyboard. */
        const val MOUSE = 1
    }
}
