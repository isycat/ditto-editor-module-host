package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.util.DesktopNativeMainThread
import androidx.compose.ui.window.NativeWindow
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.atNextRefresh
import androidx.compose.ui.window.renderWindows
import androidx.compose.ui.window.runWindows
import androidx.compose.ui.window.windowFrames
import androidx.compose.ui.window.windowPrefetch
import androidx.compose.ui.window.windowsWantFrames
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import toolkit.frames.FrameEnd
import toolkit.frames.FrameScheduler
import toolkit.frames.RefreshClock
import toolkit.frames.TimedRefreshes
import toolkit.ui.host.IdlePrefetch

/**
 * The program's window on Compose's native window (Linux's X11, Windows' Win32): each frame at a refresh of the screen,
 * as the JVM host's are, whatever it drew ([FrameScheduler]), the refreshes as the system tells them. Its lazy lists'
 * prefetch runs in the scheduler's time between frames ([IdlePrefetch]), as the JVM host's does.
 */
@OptIn(InternalComposeUiApi::class)
internal class ComposeNativeFrames {
    private var scheduler: FrameScheduler? = null

    /** As [NativeDesktop.frames]. */
    val frames: Pair<Long, Long>? get() = scheduler?.let { it.frames to it.drawn }

    private var shown: NativeWindow? = null

    /** Closes the window, on the main thread whatever thread calls it; nothing before it opens. */
    var quit: () -> Unit = {}
        private set

    /** As [NativeDesktop.entitle]. */
    fun entitle(title: String) {
        shown?.let { if (it.isOpen && it.title != title) it.title = title }
    }

    /** As [NativeDesktop.window]; [opened] is told of the system's window, which the system's dialogs belong to. */
    fun window(
        title: String,
        size: DpSize,
        icon: Painter?,
        onCloseRequest: () -> Unit,
        opened: (NativeWindow) -> Unit,
        content: @Composable (quit: () -> Unit) -> Unit,
    ) {
        // An error as a frame is laid out or drawn leaves no more frames.
        val ui = CoroutineScope(DesktopNativeMainThread.dispatcher + SupervisorJob() + CoroutineExceptionHandler { _, failure -> InterfaceFailure.ended(failure) })
        val clock = TimeSource.Monotonic.markNow()
        val nanoTime = { clock.elapsedNow().inWholeNanoseconds }
        val scheduler = FrameScheduler(ui, SystemRefreshes(TimedRefreshes(ui, nanoTime)), nanoTime) {
            FrameEnd(drew = renderWindows(), again = windowsWantFrames)
        }
        windowFrames = scheduler::request
        windowPrefetch = { window -> IdlePrefetch(scheduler::idle) { window.isOpen } }
        this.scheduler = scheduler
        Window(title, size, onCloseRequest = { onCloseRequest() }, icon = icon) {
            shown = window
            // Closed on the main thread whatever thread quits: a system destroys a window only on the thread that made
            // it, and one closed from another stayed on the screen with no thread taking its events.
            val quit = androidx.compose.runtime.remember(window) {
                {
                    ui.launch {
                        NativeDialogs.end()
                        window.close()
                    }
                    Unit
                }
            }
            androidx.compose.runtime.remember(window) {
                this@ComposeNativeFrames.quit = quit
                opened(window)
            }
            // The launcher's splash, the opening card drawn at the build, stands until the window's first frame.
            androidx.compose.runtime.LaunchedEffect(Unit) {
                androidx.compose.runtime.withFrameNanos {}
                toolkit.shell.LauncherSplash.handOver(window.id.toLong())
            }
            val parent = androidx.compose.runtime.remember(window) { { if (window.isOpen) window.id.toLong() else 0L } }
            OfWindow(parent) { content(quit) }
        }
        scheduler.request()
        runWindows()
        windowFrames = null
        windowPrefetch = null
        ui.cancel()
    }

    /**
     * Opens another window beside the program's, its frames paced with that one's, until it is closed; [opened] is told
     * of the system's window before it shows. On the main thread, outside a frame, as it draws its first as it opens.
     */
    fun beside(title: String, size: DpSize, icon: Painter?, onCloseRequest: () -> Unit, opened: (NativeWindow) -> Unit, content: @Composable () -> Unit): NativeWindow {
        var made: NativeWindow? = null
        Window(title, size, onCloseRequest = { onCloseRequest() }, icon = icon) {
            // Once: given the locals of the window it opens from, its scene composes all of this anew ([OpenWindow]), by when it shows.
            androidx.compose.runtime.remember(window) {
                if (made == null) {
                    made = window
                    opened(window)
                }
            }
            content()
        }
        return checkNotNull(made) { "the window's content was not composed as it opened" }
    }

    /** The screen's refreshes as the system tells them ([atNextRefresh]); by time ([timed]) where it tells none. */
    private class SystemRefreshes(private val timed: RefreshClock) : RefreshClock {
        override fun tickOnce(onTick: () -> Unit) {
            if (!atNextRefresh(onTick)) timed.tickOnce(onTick)
        }
    }
}
