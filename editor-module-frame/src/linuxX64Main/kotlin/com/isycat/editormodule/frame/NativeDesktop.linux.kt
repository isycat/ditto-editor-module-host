@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import com.isycat.editormodule.host.HostDialogs
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.toKString
import platform.posix.sysconf
import platform.posix._SC_CLK_TCK
import platform.posix.PATH_MAX
import platform.posix.getcwd
import toolkit.files.FilePath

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

    actual fun colourFrame(caption: androidx.compose.ui.graphics.Color, text: androidx.compose.ui.graphics.Color, border: androidx.compose.ui.graphics.Color) {}

    /** [centred] or not, the window manager places a new window: X11 takes a program's place for it only as a hint. */
    actual fun window(title: String, size: DpSize, icon: Painter?, onCloseRequest: () -> Unit, ownCaption: Boolean, centred: Boolean, content: @Composable (quit: () -> Unit) -> Unit) {
        androidx.compose.ui.window.windowsAppId = androidx.compose.ui.window.windowsAppId ?: appId()
        windows.window(title, size, icon, onCloseRequest, opened = { toolkit.ui.SystemFileDialogs.parent = "x11:" + it.id.toString(16) }, content)
    }

    /**
     * The app's id, which its windows' X11 class is and its desktop entry's StartupWMClass names: the product's company
     * and the program people start it by, its single file where one started it (`TOOLKIT_SINGLE_FILE`), else this
     * program, lower case, as the JVM's windows take it (toolkit.shell.AppUserModel.forLauncher), so both group as one.
     */
    private fun appId(): String? {
        val program = platform.posix.getenv("TOOLKIT_SINGLE_FILE")?.toKString()?.let(FilePath::of) ?: memScoped {
            val buffer = allocArray<ByteVar>(PATH_MAX)
            val length = platform.posix.readlink("/proc/self/exe", buffer, (PATH_MAX - 1).convert())
            if (length <= 0) null else FilePath.of(buffer.readBytes(length.toInt()).decodeToString())
        } ?: return null
        return "${toolkit.files.Product.company}.${program.name.lowercase()}"
    }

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
