package com.isycat.editormodule.frame

import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.WindowAreas
import toolkit.ui.TabWindow

/** The parts of a program's window the keyboard goes round by F6, in their order. */
internal enum class WindowArea { TITLE, LEFT, VIEW, RIGHT, BOTTOM, STATUS }

/** The window's parts, which each marks itself as one of ([windowArea]); null outside a window's screen. */
internal val LocalAreas = staticCompositionLocalOf<FrameAreas?> { null }

/**
 * The parts of one window as they stand in it now, and the one the keyboard is in. The view has it where no other does, as
 * a view of a document's own that the interface knows nothing of may.
 */
internal class FrameAreas(private val state: HostDocuments, private val torn: TabWindow<EditorDocument>?, private val focus: FocusManager, private val windowHasKeyboard: () -> Boolean) : WindowAreas {
    val requesters = HashMap<WindowArea, FocusRequester>()
    var within: WindowArea? = null

    override fun turn(step: Int): Boolean {
        // Pressed in another window of the program, as a panel's own.
        if (!windowHasKeyboard()) return false
        val from = (within ?: WindowArea.VIEW).ordinal
        val all = WindowArea.entries
        for (k in 1 until all.size) if (enter(all[(from + k * step).mod(all.size)])) return true
        return false
    }

    private fun enter(area: WindowArea): Boolean {
        val requester = requesters[area] ?: return false
        // Out of sight behind what covers the window.
        if (area in BESIDE && torn == null && state.front?.coversWindow == true) return false
        val entered = requester.requestFocus(FocusDirection.Enter)
        if (area == WindowArea.VIEW) {
            // With nothing in it that takes the keyboard, it goes from where it was, and the keys are the document's.
            if (!entered) focus.clearFocus(force = true)
            state.keysToFront = true
            state.frontOf(torn)?.takeKeyboard()
            return true
        }
        if (entered && area != WindowArea.TITLE) state.keysToFront = false
        return entered
    }

    private companion object {
        val BESIDE = setOf(WindowArea.LEFT, WindowArea.RIGHT, WindowArea.BOTTOM)
    }
}

/** The parts of the window [torn], the main one for null, told to [state] while it shows. */
@Composable
internal fun rememberAreas(state: HostDocuments, torn: TabWindow<EditorDocument>?): FrameAreas {
    val focus = LocalFocusManager.current
    val window = rememberUpdatedState(LocalWindowInfo.current)
    val areas = remember(state, torn, focus) { FrameAreas(state, torn, focus) { window.value.isWindowFocused } }
    DisposableEffect(areas) {
        state.windowAreas[torn] = areas
        onDispose { if (state.windowAreas[torn] === areas) state.windowAreas.remove(torn) }
    }
    return areas
}

/** Marks this as the window's [area] ([LocalAreas]): Tab goes through it as before, and F6 to the first in it that takes the keyboard. */
internal fun Modifier.windowArea(area: WindowArea): Modifier = composed {
    val areas = LocalAreas.current ?: return@composed Modifier
    val requester = remember { FocusRequester() }
    DisposableEffect(areas, area) {
        areas.requesters[area] = requester
        onDispose {
            if (areas.requesters[area] === requester) {
                areas.requesters.remove(area)
                if (areas.within == area) areas.within = null
            }
        }
    }
    Modifier.focusRequester(requester)
        .onFocusChanged { if (it.hasFocus) areas.within = area else if (areas.within == area) areas.within = null }
        .focusGroup()
}
