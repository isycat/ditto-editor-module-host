package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.isycat.editormodule.host.DockPanel
import com.isycat.editormodule.host.Docks
import toolkit.text.loc
import toolkit.ui.EditorTheme
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.OffScreen
import toolkit.ui.PanelHeader
import toolkit.ui.Theme
import toolkit.ui.TitleBar
import toolkit.ui.host.AppWindow
import toolkit.ui.scaled

internal actual fun pointerOnScreen(): DpOffset? =
    runCatching { java.awt.MouseInfo.getPointerInfo()?.location }.getOrNull()?.let { DpOffset(it.x.dp, it.y.dp) }

/** A panel in a window of its own; closing the window docks it back where it came from. */
@Composable
fun <P : DockPanel> DetachedPanel(panel: P, docks: Docks<P>, title: String, icon: Painter, content: @Composable () -> Unit) {
    // Where a tab dragged out of the main window was let go, its title bar under the pointer; else where the system puts it.
    val at = docks.floatingAt[panel]
    val state = rememberWindowState(
        position = OffScreen.position(at?.let { WindowPosition(it.x - 60.dp, it.y - 14.dp) } ?: WindowPosition.PlatformDefault),
        size = scaled(DpSize(720.dp, 480.dp)),
    )
    AppWindow(onCloseRequest = { docks.attach(panel) }, state = state, title = title, icon = icon) {
        EditorTheme {
            TitleBar(Theme.colors.header)
            Column(Modifier.fillMaxSize().background(Theme.colors.panel)) {
                PanelHeader(panel.title.loc, panel.icon) {
                    IconButton(Icons.Attach, "Dock this panel back into the main window".loc, size = 24.dp) { docks.attach(panel) }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) { content() }
            }
        }
    }
}
