package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.isycat.editormodule.host.DockPanel
import com.isycat.editormodule.host.Docks
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.host.hostKeys
import toolkit.text.loc
import toolkit.ui.EditorTheme
import toolkit.ui.IconButton
import toolkit.ui.LocalTextFocus
import toolkit.ui.Icons
import toolkit.ui.OffScreen
import toolkit.ui.PanelHeader
import toolkit.ui.Theme
import toolkit.ui.TitleBar
import toolkit.ui.host.AppWindow
import toolkit.ui.scaled

internal actual fun pointerOnScreen(): DpOffset? =
    runCatching { java.awt.MouseInfo.getPointerInfo()?.location }.getOrNull()?.let { DpOffset(it.x.dp, it.y.dp) }

/**
 * A panel in a window of its own; closing the window docks it back where it came from. Its keys reach the program
 * through [keys], as those of the program's other windows do. [turnedTo] hears whether it is the window in use, as the
 * person turns to it and from it: the editing keys are then the panel's, never the document's in front of another window.
 */
@Composable
fun <P : DockPanel> DetachedPanel(
    panel: P, docks: Docks<P>, title: String, icon: Painter, keys: InputRouter, turnedTo: (Boolean) -> Unit, content: @Composable () -> Unit,
) {
    // Where a tab dragged out of the main window was let go, its title bar under the pointer; else where the system puts it.
    val at = docks.floatingAt[panel]
    val state = rememberWindowState(
        position = OffScreen.position(at?.let { WindowPosition(it.x - 60.dp, it.y - 14.dp) } ?: WindowPosition.PlatformDefault),
        size = scaled(DpSize(720.dp, 480.dp)),
    )
    AppWindow(
        onCloseRequest = { docks.attach(panel) }, state = state, title = title, icon = icon,
        // Off the screen, it never takes the keyboard from what the person is using.
        focusable = !OffScreen.running, onKeyEvent = hostKeys(keys), ownsKey = keys::binds,
    ) {
        KeysReach(keys)
        val told = rememberUpdatedState(turnedTo)
        DisposableEffect(window) {
            val window = window
            val turned = object : java.awt.event.WindowAdapter() {
                private var inUse = false

                fun turned(to: Boolean) {
                    if (to == inUse) return
                    inUse = to
                    told.value(to)
                }

                override fun windowActivated(event: java.awt.event.WindowEvent) = turned(true)
                override fun windowDeactivated(event: java.awt.event.WindowEvent) = turned(false)
            }
            window.addWindowListener(turned)
            onDispose {
                window.removeWindowListener(turned)
                turned.turned(false)
            }
        }
        CompositionLocalProvider(LocalTextFocus provides keys.text) { EditorTheme {
            TitleBar(Theme.colors.header)
            Column(Modifier.fillMaxSize().background(Theme.colors.panel)) {
                PanelHeader(panel.title.loc, panel.icon) {
                    IconButton(Icons.Attach, "Dock this panel back into the main window".loc, size = 24.dp) { docks.attach(panel) }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) { content() }
            }
        } }
    }
}
