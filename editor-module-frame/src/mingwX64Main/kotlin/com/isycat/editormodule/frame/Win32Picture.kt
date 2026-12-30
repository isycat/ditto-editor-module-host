@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.window.NativeWindow
import kotlin.math.abs
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.value
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import platform.windows.BI_RGB
import platform.windows.BITMAPINFO
import platform.windows.CreateCompatibleDC
import platform.windows.CreateDIBSection
import platform.windows.DIB_RGB_COLORS
import platform.windows.DeleteDC
import platform.windows.DeleteObject
import platform.windows.DwmFlush
import platform.windows.GW_CHILD
import platform.windows.GW_HWNDNEXT
import platform.windows.GetClientRect
import platform.windows.GetDC
import platform.windows.GetWindow
import platform.windows.GetWindowRect
import platform.windows.HWND
import platform.windows.HWND__
import platform.windows.IsWindowVisible
import platform.windows.MapWindowPoints
import platform.windows.POINT
import platform.windows.PrintWindow
import platform.windows.RECT
import platform.windows.ReleaseDC
import platform.windows.SelectObject

/**
 * A native window's picture: what it draws itself, read back from its own drawing ([NativeWindow.capture]), with what other
 * runtimes draw in child windows of it (an editor of the JVM's) laid over that.
 *
 * Only Windows has the children's pixels, and its picture of a window ([printed]) is what the compositor keeps of it. That
 * is not always the window: on a private desktop with an NVIDIA card it once was what lay behind it, the whole of it. So
 * the children are taken from it only where the rest of it is what the window drew; else their places show what the window
 * has under them.
 */
internal object Win32Picture {
    /** On the main thread. */
    fun of(window: NativeWindow): Bitmap {
        check(window.isOpen) { "the window is closed" }
        val hwnd: HWND = checkNotNull(window.id.toLong().toCPointer<HWND__>())
        // While a window draws its frame there is none of its own.
        val drawn = window.capture() ?: return bitmap(printed(hwnd))
        val own = try {
            WindowPicture(drawn.width, drawn.height, checkNotNull(drawn.readPixels()) { "the window's picture could not be read" })
        } finally {
            drawn.close()
        }
        val children = children(hwnd)
        if (children.isNotEmpty()) {
            // The frame drawn just now is in Windows' picture once the compositor has taken it.
            DwmFlush()
            runCatching { printed(hwnd) }.getOrNull()?.let { own.takes(it, children) }
        }
        return bitmap(own)
    }

    /** Where [hwnd]'s child windows that show stand in it, in device pixels. */
    private fun children(hwnd: HWND): List<IntRect> = memScoped {
        val at = alloc<RECT>()
        generateSequence(GetWindow(hwnd, GW_CHILD.toUInt())) { GetWindow(it, GW_HWNDNEXT.toUInt()) }
            .filter { IsWindowVisible(it) != 0 && GetWindowRect(it, at.ptr) != 0 }
            .map {
                MapWindowPoints(null, hwnd, at.ptr.reinterpret<POINT>(), 2u)
                IntRect(at.left, at.top, at.right, at.bottom)
            }
            .toList()
    }

    private fun bitmap(picture: WindowPicture): Bitmap {
        // What a window leaves see-through is opaque in its picture.
        for (i in 3 until picture.pixels.size step 4) picture.pixels[i] = 0xFF.toByte()
        val bitmap = Bitmap()
        bitmap.installPixels(ImageInfo(picture.width, picture.height, ColorType.BGRA_8888, ColorAlphaType.PREMUL), picture.pixels, picture.width * 4)
        return bitmap.setImmutable()
    }

    /** What Windows' compositor has of the window's client area, its child windows in it. */
    internal fun printed(hwnd: HWND): WindowPicture = memScoped {
        val rect = alloc<RECT>()
        check(GetClientRect(hwnd, rect.ptr) != 0) { "could not read window size" }
        val width = rect.right - rect.left
        val height = rect.bottom - rect.top
        check(width > 0 && height > 0) { "the window is ${width}x$height" }

        val screenDc = GetDC(null) ?: error("GetDC failed")
        val memDc = CreateCompatibleDC(screenDc)
        try {
            check(memDc != null) { "CreateCompatibleDC failed" }
            val info = alloc<BITMAPINFO>()
            info.bmiHeader.biSize = sizeOf<platform.windows.BITMAPINFOHEADER>().convert()
            info.bmiHeader.biWidth = width
            info.bmiHeader.biHeight = -height // top-down DIB
            info.bmiHeader.biPlanes = 1u
            info.bmiHeader.biBitCount = 32u
            info.bmiHeader.biCompression = BI_RGB.convert()
            val bitsPtr = alloc<COpaquePointerVar>()
            val dib = CreateDIBSection(screenDc, info.ptr, DIB_RGB_COLORS.convert(), bitsPtr.ptr, null, 0u)
            check(dib != null && bitsPtr.value != null) { "CreateDIBSection failed for ${width}x$height" }
            val previous = SelectObject(memDc, dib)
            try {
                // PW_CLIENTONLY (1) | PW_RENDERFULLCONTENT (2): with what OpenGL drew, in the child windows too.
                check(PrintWindow(hwnd, memDc, 3u) != 0) { "PrintWindow failed" }
                WindowPicture(width, height, bitsPtr.value!!.readBytes(width * height * 4))
            } finally {
                SelectObject(memDc, previous)
                DeleteObject(dib)
            }
        } finally {
            if (memDc != null) DeleteDC(memDc)
            ReleaseDC(null, screenDc)
        }
    }
}

/** [width] by [height] pixels of a window's, blue, green, red and alpha, the top row first. */
internal class WindowPicture(val width: Int, val height: Int, val pixels: ByteArray) {
    /** Takes [areas], those of windows inside this one, from [other], where that is a picture of the same window; whether it is. */
    fun takes(other: WindowPicture, areas: List<IntRect>): Boolean {
        if (!isOf(other, areas)) return false
        for (area in areas) {
            val left = area.left.coerceIn(0, width)
            val right = area.right.coerceIn(left, width)
            for (y in area.top.coerceIn(0, height) until area.bottom.coerceIn(0, height)) {
                other.pixels.copyInto(pixels, (y * width + left) * 4, (y * width + left) * 4, (y * width + right) * 4)
            }
        }
        return true
    }

    /** Whether [other] shows what this one does, but for [areas]: nearly all of it, looked at every few pixels. False where nothing is left to tell by. */
    private fun isOf(other: WindowPicture, areas: List<IntRect>): Boolean {
        if (other.width != width || other.height != height) return false
        var same = 0
        var looked = 0
        for (y in 0 until height step APART) for (x in 0 until width step APART) {
            if (areas.any { x >= it.left && x < it.right && y >= it.top && y < it.bottom }) continue
            looked++
            val at = (y * width + x) * 4
            if ((0..2).all { abs((pixels[at + it].toInt() and 255) - (other.pixels[at + it].toInt() and 255)) <= NEAR }) same++
        }
        return looked > 0 && same >= looked * MOST
    }

    private companion object {
        const val APART = 4
        const val NEAR = 8
        const val MOST = 0.95
    }
}
