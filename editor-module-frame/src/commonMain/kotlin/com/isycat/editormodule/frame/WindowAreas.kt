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
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import com.isycat.compose.ditto.Edge
import com.isycat.compose.ditto.ViewPanels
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
internal class FrameAreas(private val state: HostDocuments, private val torn: TabWindow<EditorDocument>?, private val focus: FocusManager, private val mode: InputModeManager, private val windowHasKeyboard: () -> Boolean) : WindowAreas {
    val requesters = HashMap<WindowArea, FocusRequester>()

    /** The marked part the keyboard is in. */
    var marked: WindowArea? = null

    /** Whether anything in the window has the keyboard, in a marked part or not, as a notice's button. */
    var somewhere = false

    /** The panels that float over the documents, of the side in use where two show, and those over one that covers the window ([EditorDocument.coversWindow]). */
    var floating = ViewPanels()
    val floatingOverCover = ViewPanels()
    private val panels: ViewPanels get() = if (covered) floatingOverCover else floating
    private val covered: Boolean get() = torn == null && state.front?.coversWindow == true

    /** The part the keyboard is in: the panels floating at a side of the view are that side's. */
    private val within: WindowArea?
        get() = if (marked != WindowArea.VIEW) marked else when (panels.within) {
            Edge.Left -> WindowArea.LEFT
            Edge.Right -> WindowArea.RIGHT
            else -> marked
        }

    override fun hidePanels(): Boolean = windowHasKeyboard() && !somewhere && panels.hideOrShow()

    override fun turn(step: Int): Boolean {
        // Pressed in another window of the program, as a panel's own.
        if (!windowHasKeyboard()) return false
        // As by Tab: after a press of the pointer nothing would show where the keyboard went.
        mode.requestInputMode(InputMode.Keyboard)
        val from = (within ?: WindowArea.VIEW).ordinal
        val all = WindowArea.entries
        for (k in 1 until all.size) if (enter(all[(from + k * step).mod(all.size)])) return true
        return false
    }

    /** The view has the keyboard again, as what had it went out of the window with nothing in its place. */
    fun backToView() {
        if (!somewhere) enter(WindowArea.VIEW)
    }

    /** A press on a document's tab took it: its keys are the view's, whatever had them. A view that has the keyboard keeps it where it is. */
    fun tabTaken() {
        if (within == WindowArea.VIEW) state.keysToFront = true else enter(WindowArea.VIEW)
    }

    private fun enter(area: WindowArea): Boolean {
        val requester = requesters[area]
        // Docked ones are out of sight behind what covers the window.
        if (area in BESIDE) {
            val entered = !covered && requester?.requestFocus(FocusDirection.Enter) == true ||
                (if (area == WindowArea.LEFT) panels.enter(Edge.Left) else area == WindowArea.RIGHT && panels.enter(Edge.Right))
            if (entered) state.keysToFront = false
            return entered
        }
        if (requester == null) return false
        // The view, not a panel over it, which a view that takes no keyboard of its own would leave it to.
        var entered = requester.requestFocus(FocusDirection.Enter)
        if (area == WindowArea.VIEW && entered) {
            // The panels come after the view they lie over.
            var tries = MOST_IN_PANELS
            while (panels.within != null && tries-- > 0 && focus.moveFocus(FocusDirection.Previous)) Unit
            entered = panels.within == null && marked == WindowArea.VIEW
        }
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
        /** How many places for the keyboard are passed in the panels over a view, to come to the view. */
        const val MOST_IN_PANELS = 200
        val BESIDE = setOf(WindowArea.LEFT, WindowArea.RIGHT, WindowArea.BOTTOM)
    }
}

/** The parts of the window [torn], the main one for null, told to [state] while it shows. */
@Composable
internal fun rememberAreas(state: HostDocuments, torn: TabWindow<EditorDocument>?): FrameAreas {
    val focus = LocalFocusManager.current
    val mode = LocalInputModeManager.current
    val window = rememberUpdatedState(LocalWindowInfo.current)
    val areas = remember(state, torn, focus, mode) { FrameAreas(state, torn, focus, mode) { window.value.isWindowFocused } }
    DisposableEffect(areas) {
        state.windowAreas[torn] = areas
        onDispose { if (state.windowAreas[torn] === areas) state.windowAreas.remove(torn) }
    }
    return areas
}

/**
 * Marks this as the window's [area] ([LocalAreas]): Tab goes through it as before, and F6 to the first in it that takes the
 * keyboard. Only while it is [inUse], for a side of the view.
 */
internal fun Modifier.windowArea(area: WindowArea, inUse: Boolean = true): Modifier = composed {
    val areas = LocalAreas.current ?: return@composed Modifier
    val requester = remember { FocusRequester() }
    val focused = remember { booleanArrayOf(false) }
    DisposableEffect(areas, area, inUse) {
        if (inUse) {
            areas.requesters[area] = requester
            if (focused[0]) areas.marked = area
        }
        onDispose {
            if (areas.requesters[area] === requester) {
                areas.requesters.remove(area)
                if (areas.marked == area) areas.marked = null
            }
        }
    }
    Modifier.focusRequester(requester)
        .onFocusChanged {
            focused[0] = it.hasFocus
            if (areas.requesters[area] !== requester) return@onFocusChanged
            if (it.hasFocus) areas.marked = area else if (areas.marked == area) areas.marked = null
        }
        .focusGroup()
}
