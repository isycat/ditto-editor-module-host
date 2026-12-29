package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.LocalDocumentShown
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostPanel
import toolkit.ui.LocalNoticeClearance

/**
 * The main window's panels that keep themselves composed ([EditorPanel.keptComposed]). Where one shows it also stays
 * while it does not ([OneShown]), for as long as it is kept ([keeps]); docked elsewhere, it moves there as it is.
 */
internal class KeptPanels(private val state: HostDocuments, private val content: @Composable (HostPanel) -> Unit) {
    /** The content of those shown and not let go since. */
    private val kept = HashMap<HostPanel, @Composable () -> Unit>()

    /** [panel], shown or kept, told which. */
    @Composable
    fun Content(panel: HostPanel) {
        if (!panel.panel.keptComposed) return content(panel)
        val moved = kept.getOrPut(panel) {
            movableContentOf {
                val shown by remember { derivedStateOf { shows(panel) } }
                // Out of sight it leaves the keyboard, as one no longer composed does.
                val focus = LocalFocusManager.current
                val focused = remember { booleanArrayOf(false) }
                LaunchedEffect(shown) { if (!shown && focused[0]) focus.clearFocus(force = true) }
                DocumentShown(shown) {
                    Box(Modifier.fillMaxSize().onFocusChanged { focused[0] = it.hasFocus }) { content(panel) }
                }
            }
        }
        moved()
    }

    /**
     * Whether [panel], docked in the main window, stays composed though it does not show: shown before, not designing the
     * document in the middle, and with something open it shows beside. Let go, it is made anew as it next shows.
     */
    fun keeps(panel: HostPanel): Boolean {
        if (panel !in kept) return false
        val docks = state.docks
        val open = docks.visible(panel) || state.documents.any { docks.showsBeside(panel, it) } ||
            docks.panels.any { it.document && it !== panel && panel.panel.showsBesidePanel(it.panel) }
        val designs = state.worksOnIn(null)?.let(docks::designerOf) === panel
        if (!open || designs) kept.remove(panel)
        return open && !designs
    }

    /** Whether the main window shows [panel]: in front in its dock, its pane shown. */
    private fun shows(panel: HostPanel): Boolean {
        if (state.frontOf(null)?.coversWindow == true) return false
        if (panel.document) return state.splitOf(null).frontOf(false) == null && state.middle === panel
        val dock = state.docks.dockOf(panel) ?: return false
        return state.docks.paneShown(dock.pane) && !state.docks.folds(dock) && state.docks.shown(dock) === panel
    }
}

/**
 * [shown] among [all], filling its place, each of them composed by [content]: the others are neither laid out nor placed,
 * so they take no pointer and draw nothing, and they tell the semantics nothing. One of them, [behind], is placed under it
 * unseen: a drag that began in it goes on, as only what is placed hears the pointer.
 */
@Composable
internal fun <T : Any> OneShown(all: List<T>, shown: T?, modifier: Modifier = Modifier, behind: T? = null, content: @Composable (T) -> Unit) {
    Layout(
        content = {
            for (one in all) key(one) {
                Box(Modifier.fillMaxSize().then(if (one == shown) Modifier else Modifier.clearAndSetSemantics {})) { content(one) }
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val placeable = measurables.getOrNull(all.indexOf(shown))?.measure(constraints)
        val under = if (behind == shown) null else measurables.getOrNull(all.indexOf(behind))?.measure(constraints)
        layout(constraints.maxWidth, constraints.maxHeight) {
            under?.placeWithLayer(0, 0) { alpha = 0f }
            placeable?.place(0, 0)
        }
    }
}

/**
 * [content] in [modifier] where it is [shown]; else it stays composed out of sight, taking no room. An element of its own
 * rather than a modifier: only an element that does not measure what it holds keeps that from being laid out by itself.
 */
@Composable
internal fun InSight(shown: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, if (shown) modifier else Modifier.clearAndSetSemantics {}) { measurables, constraints ->
        if (!shown) return@Layout layout(0, 0) {}
        val placeables = measurables.map { it.measure(constraints) }
        layout(placeables.maxOfOrNull { it.width } ?: 0, placeables.maxOfOrNull { it.height } ?: 0) { placeables.forEach { it.place(0, 0) } }
    }
}

/** Tells [content] whether it is [shown] ([LocalDocumentShown]): out of sight, no notice makes room for it either. */
@Composable
internal fun DocumentShown(shown: Boolean, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalDocumentShown provides shown, LocalNoticeClearance provides LocalNoticeClearance.current.takeIf { shown }, content = content)
