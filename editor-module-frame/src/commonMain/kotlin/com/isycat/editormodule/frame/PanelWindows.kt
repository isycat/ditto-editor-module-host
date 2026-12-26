package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.host.DockPanel
import com.isycat.editormodule.host.Docks
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostPanel
import com.isycat.editormodule.host.InputRouter
import toolkit.text.loc
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.LocalPanelMenu
import toolkit.ui.PanelHeader
import toolkit.ui.TextFocus
import toolkit.ui.Theme

// What the JVM's and the native programs' windows beside the main one share: a panel's out of the docks, and those tabs
// were dragged out to.

/** How large a panel's window opens, and where on it the pointer lies that dragged its tab out, from its corner. */
internal val PANEL_WINDOW = DpSize(720.dp, 480.dp)
// Past macOS' three buttons at the left: the pointer resting on the green one opens its menu, which holds the program until it goes.
internal const val PANEL_GRIP_X = 110
internal const val PANEL_GRIP_Y = 14

/** As a panel's, a window's that a document's tab was dragged out to. */
internal const val TORN_GRIP_X = 140
internal const val TORN_GRIP_Y = 20
internal const val TORN_WIDTH = 1200
internal const val TORN_HEIGHT = 800

/** What [panel]'s window of its own holds: its name, a button that docks it back, and its [content]. */
@Composable
internal fun <P : DockPanel> DetachedPanelBody(panel: P, docks: Docks<P>, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().background(Theme.colors.panel)) {
        CompositionLocalProvider(LocalPanelMenu provides remember(panel, docks) { { panelMenu(panel, docks, windows = true) } }) {
            val back = @Composable { IconButton(Icons.Attach, "Dock this panel back into the main window".loc) { docks.attach(panel) } }
            // One that says what its heading holds has it as in its dock.
            if (saysHeading(docks, panel)) PanelHeadings(listOf(panel), panel, docks, geometry = null) { back() } else PanelHeader(panel.title.loc, panel.icon) { back() }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
    }
}

/** The keys of [panel]'s window, as every window's: the program's commands act from it, quick search ([search]) opening in the window in use. */
@Composable
internal fun rememberPanelKeys(state: HostDocuments, panel: HostPanel, search: () -> Unit): InputRouter = remember(state, panel) {
    InputRouter(state, TextFocus()) {
        state.windows.raiseActive()
        search()
    }
}

/** Told whether [panel]'s window is in use: while it is, the editing keys are the panel's; then whose they were before. */
@Composable
internal fun rememberPanelTurns(state: HostDocuments, panel: HostPanel): (inUse: Boolean) -> Unit = remember(state, panel) {
    var keysWere = true
    { inUse ->
        if (inUse) keysWere = state.keysToFront
        state.keysToFront = !inUse && keysWere
    }
}
