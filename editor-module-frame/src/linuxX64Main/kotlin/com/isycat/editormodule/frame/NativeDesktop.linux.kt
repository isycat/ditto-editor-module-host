@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.window.Window
import androidx.compose.ui.util.DesktopNativeMainThread
import androidx.compose.ui.window.atNextRefresh
import androidx.compose.ui.window.renderWindows
import androidx.compose.ui.window.runWindows
import androidx.compose.ui.window.windowFrames
import androidx.compose.ui.window.windowsWantFrames
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import toolkit.frames.FrameEnd
import toolkit.frames.FrameScheduler
import toolkit.frames.RefreshClock
import toolkit.frames.TimedRefreshes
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
import toolkit.files.FilePath

/** Linux: an X11 window drawn with OpenGL (Compose's Window for Linux), the portal's dialogs, and /proc's record of the process. */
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
    actual fun millisSinceStart(): Long {
        val stat = procText("/proc/self/stat") ?: return -1
        val started = stat.substringAfterLast(')').trim().split(' ').getOrNull(19)?.toLongOrNull() ?: return -1
        val uptime = procText("/proc/uptime")?.substringBefore(' ')?.toDoubleOrNull() ?: return -1
        val ticks = sysconf(_SC_CLK_TCK).takeIf { it > 0 } ?: return -1
        return (uptime * 1000).toLong() - started * 1000 / ticks
    }

    actual val dialogs: HostDialogs get() = PortalDialogs

    private var scheduler: FrameScheduler? = null

    actual val frames: Pair<Long, Long>? get() = scheduler?.let { it.frames to it.drawn }

    actual fun window(title: String, size: DpSize, onCloseRequest: () -> Unit, content: @Composable (quit: () -> Unit) -> Unit) {
        // Each frame at a refresh of the screen, as the JVM host's are, whatever it drew ([FrameScheduler]).
        val ui = CoroutineScope(DesktopNativeMainThread.dispatcher + SupervisorJob())
        val clock = TimeSource.Monotonic.markNow()
        val nanoTime = { clock.elapsedNow().inWholeNanoseconds }
        val scheduler = FrameScheduler(ui, X11Refreshes(TimedRefreshes(ui, nanoTime)), nanoTime) {
            FrameEnd(drew = renderWindows(), again = windowsWantFrames)
        }
        windowFrames = scheduler::request
        this.scheduler = scheduler
        Window(title, size, onCloseRequest = { onCloseRequest() }) {
            PortalDialogs.parent = "x11:" + window.id.toString(16)
            content { window.close() }
        }
        scheduler.request()
        runWindows()
        windowFrames = null
        ui.cancel()
    }

    /** The screen's refreshes as the X server's Present extension tells them; by time ([timed]) where it has none. */
    private class X11Refreshes(private val timed: RefreshClock) : RefreshClock {
        override fun tickOnce(onTick: () -> Unit) {
            if (!atNextRefresh(onTick)) timed.tickOnce(onTick)
        }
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
