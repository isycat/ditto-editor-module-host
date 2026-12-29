package com.isycat.editormodule.host

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import com.isycat.editormodule.Carried
import com.isycat.editormodule.CarryTarget
import com.isycat.editormodule.DropEffect
import com.isycat.editormodule.LetGo
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.ui.DocumentTabs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import toolkit.ui.TabWindow

/**
 * What is carried over one of the program's windows from other programs, given to what shows in it: the document in
 * front, or the start, where it has a target of its own ([EditorDocument.carryTarget], [EditorProgram.startCarryTarget]);
 * otherwise files are let go as [HostDocuments.dropped] has it, and text not at all. A tab it rests on ([tabAt]) comes to
 * the front, also for what a document of the window carries itself ([tabsFor]). The window tells it of each move, on the
 * interface's thread.
 */
class WindowCarry(
    private val state: HostDocuments,
    private val program: EditorProgram,
    private val scope: CoroutineScope,
    /** The window, one of tabs dragged out; null for the main one. */
    private val window: TabWindow<EditorDocument>? = null,
) : CarryTarget {
    /** What tab lies at a place in the window: its document or panel, or [Start]; null where none does. */
    var tabAt: (Offset) -> Any? = { null }

    /** Which side lies at a place in the window where it shows two documents side by side, the second by true; null where none does. */
    var sideAt: (Offset) -> Boolean? = { null }

    /** Whether what shows takes what is carried now by a target of its own, and so shows that itself. */
    var targeted: Boolean by mutableStateOf(false)
        private set

    /** Where what is carried in is over the window, in its pixels; null while nothing is. */
    var place: Offset? by mutableStateOf(null)
        private set

    /** The document that carries something of its own over the window ([tabsFor]); null while none does. */
    var carrier: EditorDocument? by mutableStateOf(null)
        private set

    /** The document whose tab lies under that and that takes it. */
    var lit: EditorDocument? by mutableStateOf(null)
        private set

    private var carried: Carried? = null
    private var at = Offset.Zero

    /** What shows under it, a document or [Start], and its target. */
    private var under: Any? = null
    private var target: CarryTarget? = null
    private var restsOn: Any? = null
    private var rest: Job? = null

    override fun over(what: Carried, at: Offset): DropEffect {
        if (!state.takesInput) return DropEffect.NONE.also { left() }
        carried = what
        this.at = at
        place = at
        restOn(tabAt(at))
        sideAt(at)?.let { if (state.splitOf(window).inSecond != it) state.turnTo(window, it) }
        return ask()
    }

    override fun left() {
        val told = target
        end()
        told?.left()
    }

    override fun dropped(what: LetGo, at: Offset): Boolean {
        val front = state.frontOf(window)
        val known = Carried(what.files, what.directories, text = what.text != null && what.files.isEmpty() && what.directories.isEmpty())
        if (over(known, at) == DropEffect.NONE) return false.also { left() }
        val told = letGo()
        return told?.dropped(what, at) ?: state.dropped(what.files + what.directories, front)
    }

    /**
     * Ends the carry as what is carried is let go where [over] answered more than [DropEffect.NONE], for a window that
     * has what was let go only later, as a page: the target to give it to, which takes nothing once its document has
     * closed; null where nothing that shows has one.
     */
    fun letGo(): CarryTarget? {
        val told = target
        val on = under as? EditorDocument
        end()
        if (told == null) return null
        return object : CarryTarget by told {
            override fun dropped(what: LetGo, at: Offset): Boolean = (on == null || on in state.documents) && told.dropped(what, at)
        }
    }

    /** The window's tabs, as [document] tells them of what it carries itself. */
    fun tabsFor(document: EditorDocument): DocumentTabs = object : DocumentTabs {
        override fun over(at: Offset, takes: (EditorDocument) -> Boolean): EditorDocument? {
            if (!state.takesInput) return null.also { left() }
            carrier = document
            val tab = tabAt(at) as? EditorDocument
            lit = tab?.takeIf { it !== document && takes(it) }
            restOn(tab?.takeIf { it === lit || it === document })
            return lit
        }

        override fun left() {
            if (carrier !== document) return
            restOn(null)
            lit = null
            carrier = null
        }
    }

    private fun end() {
        restOn(null)
        place = null
        carried = null
        under = null
        target = null
        targeted = false
    }

    /** Asks what shows now, which may have changed since the last move. */
    private fun ask(): DropEffect {
        val what = carried ?: return DropEffect.NONE
        val front = state.frontOf(window)
        val shows: Any? = front ?: Start.takeIf { window != null || state.middle == null }
        if (shows !== under) {
            target?.left()
            under = shows
            target = if (front != null) front.carryTarget else if (shows == Start) program.startCarryTarget?.invoke(state) else null
            targeted = target != null
        }
        return target?.over(what, at) ?: if (what.text) DropEffect.NONE else DropEffect.COPY
    }

    private fun restOn(tab: Any?) {
        if (tab == restsOn) return
        restsOn = tab
        rest?.cancel()
        rest = if (tab == null) null else scope.launch {
            delay(REST)
            when (tab) {
                is EditorDocument -> if (tab in state.documents) state.show(tab)
                is HostPanel -> state.showPanel(tab)
                Start -> {
                    state.active = window
                    state.showStart()
                }
            }
            // What came to show hears of it at once, not with the next move.
            ask()
        }
    }

    /** The start, as what [tabAt] finds. */
    object Start

    private companion object {
        /** How long it rests on a tab before that shows, in ms. */
        const val REST = 600L
    }
}
