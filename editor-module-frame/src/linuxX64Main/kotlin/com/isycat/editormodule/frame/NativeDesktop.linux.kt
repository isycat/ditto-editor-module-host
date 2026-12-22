@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import com.isycat.editormodule.host.HostDialogs
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.toKString
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import platform.posix.sysconf
import platform.posix._SC_CLK_TCK
import platform.posix.PATH_MAX
import platform.posix.getcwd
import toolkit.files.FilePath
import com.isycat.editormodule.frame.x11.toolkit_x11_capture
import com.isycat.editormodule.frame.x11.toolkit_x11_capture_free
import com.isycat.editormodule.frame.x11.toolkit_x11_capture_window

/** Linux: an X11 window drawn with OpenGL (compose-native's Window), the portal's dialogs, and /proc's record of the process. */
internal actual object NativeDesktop {
    // /proc/self/stat's 22nd field is when the process started, in clock ticks since the system booted; /proc/uptime
    // says how long ago that was.
    actual fun workingDirectory(): FilePath? = memScoped {
        val buffer = allocArray<ByteVar>(PATH_MAX)
        getcwd(buffer, PATH_MAX.convert())?.toKString()?.let(FilePath::of)
    }

    actual fun millisSinceStart(): Long {
        val stat = procText("/proc/self/stat") ?: return -1
        val started = stat.substringAfterLast(')').trim().split(' ').getOrNull(19)?.toLongOrNull() ?: return -1
        val uptime = procText("/proc/uptime")?.substringBefore(' ')?.toDoubleOrNull() ?: return -1
        val ticks = sysconf(_SC_CLK_TCK).takeIf { it > 0 } ?: return -1
        return (uptime * 1000).toLong() - started * 1000 / ticks
    }

    actual val dialogs: HostDialogs get() = SystemDialogs

    private val windows = ComposeNativeFrames()

    actual val frames: Pair<Long, Long>? get() = windows.frames

    /** The system keeps the window's own title bar here. */
    actual val controls: toolkit.ui.WindowControls? get() = null

    actual fun entitle(title: String) = windows.entitle(title)

    actual fun colourFrame(caption: androidx.compose.ui.graphics.Color, text: androidx.compose.ui.graphics.Color, border: androidx.compose.ui.graphics.Color) {}

    private var mainWindowId: ULong = 0uL

    actual fun focusWindow() {}

    actual fun captureWindow(): Bitmap = memScoped {
        val windowId = mainWindowId
        check(windowId != 0uL) { "the window is not open yet" }
        val captured = alloc<toolkit_x11_capture>()
        captured.bgra = null
        captured.width = 0
        captured.height = 0
        try {
            check(toolkit_x11_capture_window(windowId, captured.ptr) != 0 && captured.bgra != null) {
                "could not read the window's pixels from X11"
            }
            val width = captured.width
            val height = captured.height
            val pixels = captured.bgra!!.readBytes(width * height * 4)
            val bitmap = Bitmap()
            val imageInfo = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
            bitmap.allocPixels(imageInfo)
            bitmap.installPixels(imageInfo, pixels, width * 4)
            bitmap.setImmutable()
            bitmap
        } finally {
            toolkit_x11_capture_free(captured.ptr)
        }
    }

    /** [centred] or not, the window manager places a new window: X11 takes a program's place for it only as a hint. */
    actual fun window(title: String, size: DpSize, icon: Painter?, onCloseRequest: () -> Unit, ownCaption: Boolean, centred: Boolean, content: @Composable (quit: () -> Unit) -> Unit) =
        windows.window(title, size, icon, onCloseRequest, opened = {
            mainWindowId = it.id
            toolkit.ui.SystemFileDialogs.parent = "x11:" + it.id.toString(16)
        }, content)

    private fun procText(path: String): String? {
        val file = platform.posix.fopen(path, "r") ?: return null
        try {
            return memScoped {
                val buffer = allocArray<ByteVar>(1024)
                platform.posix.fgets(buffer, 1024, file)?.toKString()
            }
        } finally {
            platform.posix.fclose(file)
        }
    }
}
