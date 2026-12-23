@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui.host

import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toLong
import platform.windows.wglGetCurrentContext
import platform.windows.wglGetCurrentDC
import platform.windows.wglMakeCurrent

internal actual fun currentGl() = GlCurrent(null, wglGetCurrentDC().toLong().toULong(), wglGetCurrentContext())

internal actual fun makeCurrent(to: GlCurrent): Boolean = wglMakeCurrent(to.surface.toLong().toCPointer(), to.context?.reinterpret()) != 0
