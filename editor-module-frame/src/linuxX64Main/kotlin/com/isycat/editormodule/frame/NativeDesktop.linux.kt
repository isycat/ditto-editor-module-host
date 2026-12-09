@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import com.isycat.editormodule.host.HostDialogs
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import platform.posix.readlink
import platform.posix.sysconf
import platform.posix._SC_CLK_TCK
import platform.posix.PATH_MAX
import platform.posix.getcwd
import toolkit.files.FilePath

/** Linux: an X11 window drawn with OpenGL (compose-native's Window), the portal's dialogs, and /proc's record of the process. */
internal actual object NativeDesktop {
    actual fun executableDirectory(): FilePath? = memScoped {
        val buffer = allocArray<ByteVar>(4096)
        val length = readlink("/proc/self/exe", buffer, 4095u)
        if (length <= 0) return null
        buffer[length.toInt()] = 0
        FilePath.of(buffer.toKString()).parent
    }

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

    actual val dialogs: HostDialogs get() = PortalDialogs

    private val windows = ComposeNativeFrames()

    actual val frames: Pair<Long, Long>? get() = windows.frames

    actual fun window(title: String, size: DpSize, onCloseRequest: () -> Unit, content: @Composable (quit: () -> Unit) -> Unit) =
        windows.window(title, size, onCloseRequest, opened = { PortalDialogs.parent = "x11:" + it.id.toString(16) }, content)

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
