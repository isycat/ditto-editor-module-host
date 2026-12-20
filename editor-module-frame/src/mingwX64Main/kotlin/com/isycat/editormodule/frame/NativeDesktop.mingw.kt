@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import com.isycat.editormodule.host.HostDialogs
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toKString
import platform.windows.FILETIME
import platform.windows.GWL_STYLE
import platform.windows.GetCurrentProcess
import platform.windows.GetFocus
import platform.windows.GetProcessTimes
import platform.windows.GetSystemTimeAsFileTime
import platform.windows.GetWindowLongPtrW
import platform.windows.HWND
import platform.windows.SetFocus
import platform.windows.SetWindowLongPtrW
import platform.windows.WS_CLIPCHILDREN
import platform.windows.WCHARVar
import platform.windows.GetCurrentDirectoryW
import toolkit.files.FilePath

/** Windows: a Win32 window drawn with OpenGL (compose-native's Window), the Common Item Dialogs, and the process's own record. */
internal actual object NativeDesktop {
    actual fun workingDirectory(): FilePath? = memScoped {
        // Windows' longest path, past MAX_PATH where long paths are on.
        val buffer = allocArray<WCHARVar>(32768)
        val length = GetCurrentDirectoryW(32768u, buffer)
        if (length == 0u || length >= 32768u) null else FilePath.of(buffer.toKString())
    }

    actual fun millisSinceStart(): Long = memScoped {
        val created = alloc<FILETIME>()
        val exited = alloc<FILETIME>()
        val kernel = alloc<FILETIME>()
        val user = alloc<FILETIME>()
        if (GetProcessTimes(GetCurrentProcess(), created.ptr, exited.ptr, kernel.ptr, user.ptr) == 0) return -1
        val now = alloc<FILETIME>()
        GetSystemTimeAsFileTime(now.ptr)
        // Both in 100-nanosecond steps since 1601.
        (ticks(now) - ticks(created)) / 10_000
    }

    actual val dialogs: HostDialogs get() = SystemDialogs

    private val windows = ComposeNativeFrames()

    actual val frames: Pair<Long, Long>? get() = windows.frames

    private var mainHwnd: HWND? = null

    actual fun window(title: String, size: DpSize, icon: Painter?, onCloseRequest: () -> Unit, ownCaption: Boolean, centred: Boolean, content: @Composable (quit: () -> Unit) -> Unit) =
        windows.window(title, size, icon, onCloseRequest, opened = { window ->
            val hwnd = window.id.toLong().toCPointer<platform.windows.HWND__>()
            mainHwnd = hwnd
            // Clip child HWNDs (embedded JVM editors) so the parent's OpenGL swaps never paint over them and flicker.
            hwnd?.let { handle ->
                val style = GetWindowLongPtrW(handle, GWL_STYLE)
                if (style and WS_CLIPCHILDREN.toLong() == 0L) {
                    SetWindowLongPtrW(handle, GWL_STYLE, style or WS_CLIPCHILDREN.toLong())
                }
            }
            // Before it is shown: it stays hidden until its first frame.
            if (centred) hwnd?.let(::centre)
            toolkit.ui.SystemFileDialogs.owner = hwnd
            if (ownCaption && captionOff == null) hwnd?.let { captionOff = Win32TitleBar.install(it) }
        }, content)

    actual fun focusWindow() {
        mainHwnd?.let { if (GetFocus() != it) SetFocus(it) }
    }

    /** Moves [hwnd] to the middle of the main screen's work area, its taskbar left out, as AWT centres a window. */
    private fun centre(hwnd: platform.windows.HWND) = memScoped {
        val area = alloc<platform.windows.RECT>()
        val outer = alloc<platform.windows.RECT>()
        if (platform.windows.SystemParametersInfoW(platform.windows.SPI_GETWORKAREA.toUInt(), 0u, area.ptr, 0u) == 0 || platform.windows.GetWindowRect(hwnd, outer.ptr) == 0) return@memScoped
        val width = outer.right - outer.left
        val height = outer.bottom - outer.top
        platform.windows.SetWindowPos(
            hwnd, null, area.left + (area.right - area.left - width) / 2, area.top + (area.bottom - area.top - height) / 2, 0, 0,
            (platform.windows.SWP_NOSIZE or platform.windows.SWP_NOZORDER or platform.windows.SWP_NOACTIVATE).toUInt(),
        )
    }

    private var captionOff: toolkit.ui.WindowControls? = null

    actual val controls: toolkit.ui.WindowControls? get() = captionOff

    actual fun colourFrame(caption: androidx.compose.ui.graphics.Color, text: androidx.compose.ui.graphics.Color, border: androidx.compose.ui.graphics.Color) =
        Win32TitleBar.colour(caption, text, border)

    private fun ticks(time: FILETIME): Long = (time.dwHighDateTime.toLong() shl 32) or time.dwLowDateTime.toLong()
}
