package toolkit.ui

import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import java.awt.event.MouseWheelEvent

/** A desktop's scroll deltas are its wheel's notches already, a trackpad's fractions of one. */
actual fun PointerEvent.wheelNotches(): Offset {
    var sum = Offset.Zero
    for (change in changes) sum += change.scrollDelta
    return sum
}

// As AWT read the system's setting with the turn: its lines a notch, or a page where the system scrolls by pages.
actual fun PointerEvent.wheelLines(notches: Float, page: Float): Float {
    val wheel = awtEventOrNull as? MouseWheelEvent ?: return notches * 3f
    return if (wheel.scrollType == MouseWheelEvent.WHEEL_BLOCK_SCROLL) notches * page else notches * wheel.scrollAmount.coerceAtLeast(0)
}
