// compose-native keeps a window's drawing, and its connection to the X server, to itself. Were they gone, this would not compile.
@file:Suppress("INVISIBLE_REFERENCE")
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.platform.x11.XSync
import androidx.compose.ui.window.NativeWindow
import androidx.compose.ui.window.X11

/** Draws the window's frame again at once, whole, and waits until the X server has it; nothing while a window draws its own. */
internal fun NativeWindow.drawAnew() {
    compose.exposed()
    compose.renderNow()
    XSync(X11.display, 0)
}
