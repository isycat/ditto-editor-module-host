package toolkit.ui

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput

/**
 * What Back and Forward step through in one place: a document's selection as it was chosen, a file or asset browser's
 * directories as they were visited. Each step moves within what is there, never opening what is not; false where there
 * is no step to take, so Back and Forward go on to the next in line (the window's tabs as they were turned to).
 */
interface BackForward {
    /** One step back; whether there was one. */
    fun back(): Boolean

    /** One step forward again; whether there was one. */
    fun forward(): Boolean

    /** [back] or [forward]. */
    fun step(back: Boolean): Boolean = if (back) back() else forward()
}

/**
 * The panel the person last pressed in or gave the keyboard to that steps Back and Forward of its own ([backForward]),
 * as a file browser: Back and Forward step there while the document in front does not have the keys. A press anywhere
 * else in the window lets it go ([letGo]).
 */
object BackForwardFocus {
    /** The panel, or null for none. */
    var panel: BackForward? = null
        private set

    /** A press in the window, before any panel hears it: no panel steps Back and Forward until one is pressed in. */
    fun letGo() {
        panel = null
    }

    /** [steps]'s panel worked in now, as [backForward] marks one pressed in or given the keyboard. */
    fun take(steps: BackForward) {
        panel = steps
    }

    /** [steps]'s panel gone from the window: it steps no more. */
    fun left(steps: BackForward) {
        if (panel === steps) panel = null
    }
}

/**
 * A panel that steps Back and Forward of its own ([steps]) while the person works in it: pressed in, or given the
 * keyboard, it is the window's [BackForwardFocus.panel] until a press elsewhere or its leaving the window.
 */
fun Modifier.backForward(steps: BackForward): Modifier = composed {
    val now by rememberUpdatedState(steps)
    // The latest steps, one object for the panel's whole life.
    val panel = androidx.compose.runtime.remember {
        object : BackForward {
            override fun back() = now.back()
            override fun forward() = now.forward()
        }
    }
    DisposableEffect(panel) { onDispose { BackForwardFocus.left(panel) } }
    onFocusChanged { if (it.hasFocus) BackForwardFocus.take(panel) }
        .pointerInput(panel) {
            awaitPointerEventScope {
                while (true) {
                    if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) BackForwardFocus.take(panel)
                }
            }
        }
}

/**
 * A document's selection as it was chosen, for Back and Forward ([BackForward]): each selection [chosen] is kept after
 * the one now, those ahead forgotten; Back chooses the one before again through [select], passing over any that no
 * longer [exists] (what was deleted since), and Forward the one after. At most [limit] are kept. Choosing through
 * Back and Forward is no new selection kept.
 */
class SelectionHistory<T>(
    private val exists: (T) -> Boolean = { true },
    private val limit: Int = 100,
    private val select: (T) -> Unit,
) : BackForward {
    private val chosen = ArrayList<T>()
    private var at = -1
    private var stepping = false

    /** [selection] chosen now; the same as now, or chosen by Back or Forward, is none new. */
    fun chosen(selection: T) {
        if (stepping || (at >= 0 && chosen[at] == selection)) return
        while (chosen.size > at + 1) chosen.removeAt(chosen.size - 1)
        chosen += selection
        if (chosen.size > limit) chosen.removeAt(0)
        at = chosen.size - 1
    }

    override fun back(): Boolean = stepTo((at - 1 downTo 0).firstOrNull { exists(chosen[it]) })

    override fun forward(): Boolean = stepTo((at + 1 until chosen.size).firstOrNull { exists(chosen[it]) })

    private fun stepTo(index: Int?): Boolean {
        if (index == null) return false
        at = index
        stepping = true
        try {
            select(chosen[index])
        } finally {
            stepping = false
        }
        return true
    }
}
