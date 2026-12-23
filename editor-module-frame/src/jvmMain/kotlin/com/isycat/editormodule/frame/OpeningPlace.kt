package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import java.awt.EventQueue
import java.awt.Window
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent

/**
 * Whether the main window's own content is laid out yet, for what its program composes before it ([HostWindows]'s
 * main): false while a window opening maximised has not yet opened, so what waits for the interface's first frame, as
 * an opening card closing, waits for this first.
 */
val LocalWindowLaidOut = staticCompositionLocalOf { true }

/**
 * Whether [window]'s interface may be laid out: at once where [state] opens it restored; where it opens maximised, once
 * the window has opened and the events queued by then, its maximised resize among them, are handled. Until then the
 * window draws nothing and stays hidden ([toolkit.ui.host.SceneWindow.awaitsContent]), never showing the interface at its
 * size before it is maximised, nor an empty window. [given] says whether the system has given it its size by then: macOS
 * zooms a window over a time of its own, and X11's window manager may resize it later, which is waited for, for
 * [givenMostMs] at most.
 */
@Composable
internal fun rememberAtOpeningPlace(window: Window, state: WindowState, given: () -> Boolean = { true }): Boolean = rememberAtOpeningPlace(state, window.isShowing, given) { opened ->
    val opening = object : WindowAdapter() {
        override fun windowOpened(event: WindowEvent) = opened()
    }
    window.addWindowListener(opening)
    AutoCloseable { window.removeWindowListener(opening) }
}

/** How long a window opening maximised waits for its size: macOS's zoom; or an X11 window manager, which may give it none. */
private val givenMostMs = if (System.getProperty("os.name").orEmpty().startsWith("Mac")) 1000 else 250
private const val LOOK_EVERY_MS = 8

/** As the window's own, for a window [showing] already or one whose opening [listen] hears until what it gives is closed. */
@Composable
internal fun rememberAtOpeningPlace(state: WindowState, showing: Boolean, given: () -> Boolean = { true }, listen: (opened: () -> Unit) -> AutoCloseable): Boolean {
    var placed by remember { mutableStateOf(state.placement != WindowPlacement.Maximized) }
    if (!placed) {
        DisposableEffect(Unit) {
            var waited: javax.swing.Timer? = null
            val settle = {
                EventQueue.invokeLater {
                    val until = System.nanoTime() + givenMostMs * 1_000_000L
                    if (given()) placed = true
                    else waited = javax.swing.Timer(LOOK_EVERY_MS) {
                        if (given() || System.nanoTime() > until) {
                            waited?.stop()
                            placed = true
                        }
                    }.apply { start() }
                }
            }
            val listening = if (showing) null.also { settle() } else listen(settle)
            onDispose {
                waited?.stop()
                listening?.close()
            }
        }
    }
    return placed
}
