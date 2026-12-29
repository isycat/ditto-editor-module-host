package com.isycat.editormodule.frame

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.WindowGraphics
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Surface
import org.jetbrains.skia.SurfaceOrigin

internal actual fun drawOffScreen(size: IntSize, draw: (Canvas) -> Unit): OffScreen {
    val context = WindowGraphics.context
    if (context == null && WindowGraphics.comes) return OffScreen.NOT_YET
    // As the window's own surface is (ComposeNativeWindow), so that the programs made for this one are that one's.
    val info = ImageInfo(size.width, size.height, ColorType.RGBA_8888, ColorAlphaType.PREMUL, ColorSpace.sRGB)
    val surface = runCatching {
        if (context != null) Surface.makeRenderTarget(context, false, info, 0, SurfaceOrigin.BOTTOM_LEFT, null)
        // The processor draws this window.
        else Surface.makeRaster(info)
    }.getOrNull() ?: return OffScreen.NONE
    try {
        surface.canvas.clear(0)
        draw(surface.canvas.asComposeCanvas())
        surface.flushAndSubmit()
    } finally {
        surface.close()
    }
    return OffScreen.DRAWN
}
