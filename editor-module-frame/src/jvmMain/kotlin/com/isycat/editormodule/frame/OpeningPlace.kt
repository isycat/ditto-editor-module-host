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
 * size before it is maximised, nor an empty window.
 */
@Composable
internal fun rememberAtOpeningPlace(window: Window, state: WindowState): Boolean = rememberAtOpeningPlace(state, window.isShowing) { opened ->
    val opening = object : WindowAdapter() {
        override fun windowOpened(event: WindowEvent) = opened()
    }
    window.addWindowListener(opening)
    AutoCloseable { window.removeWindowListener(opening) }
}

/** As the window's own, for a window [showing] already or one whose opening [listen] hears until what it gives is closed. */
@Composable
internal fun rememberAtOpeningPlace(state: WindowState, showing: Boolean, listen: (opened: () -> Unit) -> AutoCloseable): Boolean {
    var placed by remember { mutableStateOf(state.placement != WindowPlacement.Maximized) }
    if (!placed) {
        DisposableEffect(Unit) {
            val settle = { EventQueue.invokeLater { placed = true } }
            val listening = if (showing) null.also { settle() } else listen(settle)
            onDispose { listening?.close() }
        }
    }
    return placed
}
