package com.isycat.editormodule.frame

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.Painter
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import toolkit.files.programDirectory
import toolkit.files.systemFiles

/**
 * A native program's window icon: the picture [file] beside the program (as its build draws it from the mark its
 * launcher wears), so the window wears what the executable wears on every system. It needs no composition, so the
 * window wears it before its first frame, drawn at whatever size the system asks, smoothed down from the picture's.
 * Null where there is no such file (the window then wears the system's).
 */
fun iconBeside(file: String): Painter? {
    val at = programDirectory()?.resolve(file) ?: return null
    val bytes = runCatching { runBlocking { systemFiles.read(at) } }.getOrNull() ?: return null
    return runCatching { PictureIcon(Image.makeFromEncoded(bytes)) }.getOrNull()
}

private class PictureIcon(private val picture: Image) : Painter() {
    override val intrinsicSize: Size = Size(picture.width.toFloat(), picture.height.toFloat())

    override fun DrawScope.onDraw() {
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawImageRect(
                picture, Rect.makeWH(picture.width.toFloat(), picture.height.toFloat()), Rect.makeWH(size.width, size.height),
                FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true,
            )
        }
    }
}
