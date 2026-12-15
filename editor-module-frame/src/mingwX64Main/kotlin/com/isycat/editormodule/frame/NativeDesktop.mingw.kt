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
import platform.windows.GetCurrentProcess
import platform.windows.GetProcessTimes
import platform.windows.GetSystemTimeAsFileTime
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

    actual fun window(title: String, size: DpSize, icon: Painter?, onCloseRequest: () -> Unit, ownCaption: Boolean, content: @Composable (quit: () -> Unit) -> Unit) =
        windows.window(title, size, icon, onCloseRequest, opened = { window ->
            val hwnd = window.id.toLong().toCPointer<platform.windows.HWND__>()
            toolkit.ui.SystemFileDialogs.owner = hwnd
            if (ownCaption && captionOff == null) hwnd?.let { captionOff = Win32TitleBar.install(it) }
        }, content)

    private var captionOff: toolkit.ui.WindowControls? = null

    actual val controls: toolkit.ui.WindowControls? get() = captionOff

    actual fun colourFrame(caption: androidx.compose.ui.graphics.Color, text: androidx.compose.ui.graphics.Color, border: androidx.compose.ui.graphics.Color) =
        Win32TitleBar.colour(caption, text, border)

    private fun ticks(time: FILETIME): Long = (time.dwHighDateTime.toLong() shl 32) or time.dwLowDateTime.toLong()
}
