package toolkit.ui

import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.input.pointer.PointerEvent
import java.awt.event.MouseWheelEvent

/**
 * Lines of text [notches] of this wheel event scroll a view that scrolls by its lines (a code editor), as the system
 * the player set it on has it, as AWT read it with the turn: its lines a notch (Windows' mouse setting there), or a
 * [page] of lines where the system turns a notch into one. Three lines a notch where the event came from no window
 * (a test's). The same reading as moonshine's input takes for every interface ([moonshine.input.wheelStepOf]).
 */
fun PointerEvent.wheelLines(notches: Float, page: Float): Float {
    val wheel = awtEventOrNull as? MouseWheelEvent ?: return notches * 3f
    return if (wheel.scrollType == MouseWheelEvent.WHEEL_BLOCK_SCROLL) notches * page else notches * wheel.scrollAmount.coerceAtLeast(0)
}
